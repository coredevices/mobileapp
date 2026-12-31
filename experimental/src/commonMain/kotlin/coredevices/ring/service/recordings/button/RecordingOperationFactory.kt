package coredevices.ring.service.recordings.button

import co.touchlab.kermit.Logger
import coredevices.mcp.SessionContext
import coredevices.mcp.data.ToolCallResult
import coredevices.ring.agent.AgentFactory
import coredevices.ring.agent.ChatMode
import coredevices.ring.agent.IntentAgentRouter
import coredevices.ring.agent.McpSessionFactory
import coredevices.ring.agent.integrations.providers.IntegrationProviderRepository
import coredevices.libindex.database.repository.RingTransferRepository
import coredevices.ring.database.room.repository.ItemRepository
import coredevices.ring.database.room.repository.RecordingProcessingTaskRepository
import coredevices.ring.external.indexwebhook.IndexWebhookDeliveryQueue
import coredevices.ring.external.indexwebhook.IndexWebhookPayloadMode
import coredevices.ring.external.indexwebhook.IndexWebhookPreferences
import coredevices.ring.external.indexwebhook.sendsFor
import coredevices.ring.service.ButtonPress
import coredevices.ring.service.parseAsButtonSequence
import coredevices.ring.service.button.GestureDestination
import coredevices.ring.service.button.GestureRoutingPreferences
import coredevices.ring.service.button.RingGesture
import coredevices.ring.service.indexfeed.ItemFactory
import coredevices.ring.service.recordings.RecordingProcessingQueue
import coredevices.ring.util.trace.RingTraceSession
import coredevices.util.SystemClipboard

class RecordingOperationFactory(
    private val agentFactory: AgentFactory,
    private val mcpSessionFactory: McpSessionFactory,
    private val gestureRouting: GestureRoutingPreferences,
    private val indexWebhookQueue: IndexWebhookDeliveryQueue,
    private val indexWebhookPreferences: IndexWebhookPreferences,
    private val trace: RingTraceSession,
    private val itemFactory: ItemFactory,
    private val itemRepository: ItemRepository,
    private val ringTransferRepository: RingTransferRepository,
    private val queueTaskRepository: RecordingProcessingTaskRepository,
    private val providers: IntegrationProviderRepository,
    private val agentRouter: IntentAgentRouter,
    private val clipboard: SystemClipboard,
) {
    companion object {
        private val logger = Logger.withTag("RecordingOperationFactory")
    }

    suspend fun createForButtonSequence(
        recordingId: Long,
        fileId: String,
        transferId: Long?,
        forcedNoteTool: (suspend (messageText: String, sessionContext: SessionContext) -> ToolCallResult),
        sequence: List<ButtonPress>?
    ): RecordingOperation {
        // A ring recording's agent and webhook routes must come from the same gesture.
        val gesture = sequence?.let { RingGesture.forRecordingSequence(it) }
            ?: RingGesture.Hold.takeIf { transferId != null }
        val destination = gestureRouting.recordingDestinationFor(gesture)
        // The phone's own hold-to-record has no gesture and borrows Hold & Talk's webhook, so the
        // send is gated on Hold & Talk's route too — not the agent route resolved above.
        val webhookGesture = gesture ?: RingGesture.Hold
        val inner = createForDestination(
            destination = destination,
            recordingId = recordingId,
            fileId = fileId,
            transferId = transferId,
            webhookGesture = webhookGesture,
            forcedTool = forcedNoteTool
        )
        return maybeWrapWithWebhook(
            recordingId = recordingId,
            fileId = fileId,
            gesture = webhookGesture,
            destination = gestureRouting.recordingDestinationFor(webhookGesture),
            inner = inner,
        )
    }

    private fun maybeWrapWithWebhook(
        recordingId: Long,
        fileId: String?,
        gesture: RingGesture,
        destination: GestureDestination.Recording,
        inner: RecordingOperation,
    ): RecordingOperation {
        val config = indexWebhookPreferences.configFor(gesture)
        if (!config.sendsFor(destination)) return inner
        val decorated = if (webhookNeedsOwnTranscription(config.payloadMode, inner, fileId)) {
            TranscribeOnlyRecordingOperation(fileId!!)
        } else {
            inner
        }
        return IndexWebhookUploadRecordingOperation(
            enqueue = indexWebhookQueue::enqueue,
            webhookPreferences = indexWebhookPreferences,
            fileId = fileId,
            recordingId = recordingId,
            gesture = gesture,
            decorated = decorated,
        )
    }

    suspend fun createTextOnlyOperation(
        recordingId: Long,
        text: String,
        forcedTool: (suspend (sessionContext: SessionContext) -> ToolCallResult)?,
        gesture: RingGesture? = null,
    ): RecordingOperation {
        // A click's agent command always runs the Index agent. Typed text follows the recording
        // gesture it was sent as, defaulting to Hold & Talk.
        val isGestureCommand = gesture?.isClick == true
        val recordingGesture = gesture?.takeUnless { it.isClick } ?: RingGesture.Hold
        val destination = if (isGestureCommand) {
            GestureDestination.IndexAgent
        } else {
            gestureRouting.recordingDestinationFor(recordingGesture)
        }
        val delivery = (destination as? GestureDestination.AgentPlugin)?.let { agentDelivery(it) }
        val inner = if (delivery != null) {
            SendToAgentTextOperation(delivery = delivery, recordingId = recordingId, text = text)
        } else {
            val chatMode = textChatModeFor(destination)
            TextOnlyRecordingOperation(
                mcpSessionFactory = mcpSessionFactory,
                recordingId = recordingId,
                chatAgent = agentFactory.createForChatMode(chatMode),
                text = text,
                forcedTool = forcedTool.takeUnless { destination == GestureDestination.WebSearch },
                agentRouter = agentRouter.takeIf { chatMode == ChatMode.Normal },
            )
        }
        if (isGestureCommand) return inner
        return maybeWrapWithWebhook(
            recordingId = recordingId,
            fileId = null,
            gesture = recordingGesture,
            destination = destination,
            inner = inner,
        )
    }

    /**
     * Resumes a recording's conversation after the user answered a confirmation, on the route
     * the recording took: its ring gesture, the Index agent for a click's agent command, or
     * Hold & Talk's for typed and phone-mic input.
     */
    suspend fun createConversationResumeOperation(
        recordingId: Long,
        toolCallId: String,
        approved: Boolean,
    ): RecordingOperation {
        val transfer = ringTransferRepository.getTransfersByRecordingId(recordingId).firstOrNull()
        val gesture = if (transfer == null) {
            queueTaskRepository.getTextButtonSequence(recordingId)
                ?.parseAsButtonSequence()
                ?.let { RingGesture.forSequence(it) }
                ?: RingGesture.Hold
        } else {
            queueTaskRepository.getLatestButtonSequenceForTransfer(transfer.id)
                ?.parseAsButtonSequence()
                ?.let { RingGesture.forRecordingSequence(it) }
                ?: RingGesture.Hold
        }
        val destination = if (gesture?.isClick == true) {
            GestureDestination.IndexAgent
        } else {
            gestureRouting.recordingDestinationFor(gesture)
        }
        return ConversationResumeOperation(
            recordingId = recordingId,
            toolCallId = toolCallId,
            approved = approved,
            chatMode = textChatModeFor(destination),
            agentFactory = agentFactory,
            mcpSessionFactory = mcpSessionFactory,
        )
    }

    private fun createForDestination(
        destination: GestureDestination.Recording,
        recordingId: Long,
        transferId: Long?,
        fileId: String,
        webhookGesture: RingGesture,
        forcedTool: (suspend (messageText: String, sessionContext: SessionContext) -> ToolCallResult)
    ): RecordingOperation {
        return when (destination) {
            GestureDestination.IndexAgent,
            GestureDestination.LocalAgent -> {
                DefaultRecordingOperation(
                    mcpSessionFactory = mcpSessionFactory,
                    chatAgent = agentFactory.createForChatMode(textChatModeFor(destination)),
                    recordingId = recordingId,
                    transferId = transferId,
                    fileId = fileId,
                    trace = trace,
                    forcedTool = { text, _, sessionContext -> forcedTool(text, sessionContext) },
                    agentRouter = agentRouter.takeIf { destination == GestureDestination.IndexAgent },
                )
            }
            GestureDestination.WebSearch -> {
                DefaultRecordingOperation(
                    mcpSessionFactory = mcpSessionFactory,
                    chatAgent = agentFactory.createForChatMode(ChatMode.Search),
                    fileId = fileId,
                    recordingId = recordingId,
                    transferId = transferId,
                    trace = trace,
                    forcedTool = null
                )
            }
            is GestureDestination.AgentPlugin -> {
                val delivery = agentDelivery(destination)
                if (delivery == null) {
                    createForDestination(GestureDestination.IndexAgent, recordingId, transferId, fileId, webhookGesture, forcedTool)
                } else {
                    SendToAgentRecordingOperation(
                        delivery = delivery,
                        recordingId = recordingId,
                        transferId = transferId,
                        fileId = fileId,
                        trace = trace,
                    )
                }
            }
            // maybeWrapWithWebhook layers the webhook send on top of this.
            GestureDestination.WebhookOnly -> WebhookOnlyRecordingOperation(
                deliveryQueue = indexWebhookQueue,
                webhookConfigured = indexWebhookPreferences.configFor(webhookGesture).isActive,
                recordingId = recordingId,
                transferId = transferId,
                fileId = fileId,
                trace = trace,
            )
            GestureDestination.CopyToClipboard -> CopyToClipboardRecordingOperation(
                transcribing = TranscribeOnlyRecordingOperation(fileId),
                clipboard = clipboard,
            )
            GestureDestination.Nothing -> NoAgentRecordingOperation
        }
    }

    /** Null when the plugin was uninstalled; the Index agent is what the gesture did before. */
    private fun agentDelivery(destination: GestureDestination.AgentPlugin): AgentPluginDelivery? {
        val provider = providers.agentProvider(destination.providerId)
        if (provider == null) logger.w { "Agent plugin ${destination.providerId} is gone, running the Index agent" }
        return provider?.let { AgentPluginDelivery(it, providers) }
    }
}

private object NoAgentRecordingOperation : RecordingOperation {
    override suspend fun run(handle: RecordingProcessingQueue.TaskHandle?) = Unit
}

/** The payload wants a transcript that no other part of the operation will produce. */
internal fun webhookNeedsOwnTranscription(
    payloadMode: IndexWebhookPayloadMode,
    inner: RecordingOperation,
    fileId: String?,
): Boolean = fileId != null &&
    payloadMode != IndexWebhookPayloadMode.RecordingOnly &&
    inner !is TranscribingRecordingOperation

/** Text has no audio to deliver, so webhook-only, clipboard and disabled routes still run the
 *  agent. An agent-plugin route only lands here when its plugin is gone. */
internal fun textChatModeFor(destination: GestureDestination.Recording): ChatMode = when (destination) {
    GestureDestination.WebSearch -> ChatMode.Search
    GestureDestination.LocalAgent -> ChatMode.Local
    GestureDestination.IndexAgent,
    GestureDestination.WebhookOnly,
    is GestureDestination.AgentPlugin,
    GestureDestination.CopyToClipboard,
    GestureDestination.Nothing -> ChatMode.Normal
}
