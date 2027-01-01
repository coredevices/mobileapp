package coredevices.ring.service.recordings.button

import co.touchlab.kermit.Logger
import coredevices.indexai.agent.Agent
import coredevices.indexai.data.entity.RecordingEntryEntity
import coredevices.indexai.data.entity.RecordingEntryStatus
import coredevices.indexai.database.dao.RecordingEntryDao
import coredevices.mcp.SessionContext
import coredevices.mcp.data.ToolCallResult
import coredevices.ring.agent.IntentAgentRouter
import coredevices.ring.agent.McpSessionFactory
import coredevices.ring.database.room.repository.RecordingRepository
import coredevices.ring.service.recordings.RecordingProcessingQueue
import coredevices.ring.service.recordings.RecordingProcessingStage
import coredevices.ring.service.recordings.RecordingProcessor
import coredevices.ring.service.recordings.RecordingProcessor.RecordingStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Creates the recording entry for typed [text], then hands it to [processText]. */
abstract class TextRecordingOperation(
    protected val recordingId: Long,
    protected val text: String,
) : TranscribingRecordingOperation, KoinComponent {
    override var onTranscriptionPersisted: (suspend (transcription: String) -> Unit)? = null

    protected val recordingProcessor: RecordingProcessor by inject()
    protected val recordingEntryDao: RecordingEntryDao by inject()

    override suspend fun run(handle: RecordingProcessingQueue.TaskHandle?) {
        val entryId = withContext(Dispatchers.IO) {
            if (handle?.stage is RecordingProcessingStage.RecordingEntryCreated) {
                (handle.stage as RecordingProcessingStage.RecordingEntryCreated).recordingEntryId
            } else {
                val newId = recordingEntryDao.insertRecordingEntry(
                    RecordingEntryEntity(
                        recordingId = recordingId,
                        status = RecordingEntryStatus.agent_processing,
                        transcription = text,
                    )
                )
                handle?.updateStage(RecordingProcessingStage.RecordingEntryCreated(
                    recordingEntryId = newId,
                    previous = handle.stage!! as RecordingProcessingStage.RecordingEntityCreated)
                )
                newId
            }
        }
        onTranscriptionPersisted?.invoke(text)
        coroutineScope { processText(this, entryId) }
    }

    /** Runs once the entry holds the text; [scope] lives for the rest of the operation. */
    protected abstract suspend fun processText(scope: CoroutineScope, entryId: Long)
}

open class TextOnlyRecordingOperation(
    recordingId: Long,
    private val chatAgent: Agent,
    text: String,
    private val mcpSessionFactory: McpSessionFactory,
    private val forcedTool: (suspend (sessionContext: SessionContext) -> ToolCallResult)?,
    private val agentRouter: IntentAgentRouter? = null,
    private val allowExplicitText: Boolean = false,
) : TextRecordingOperation(recordingId, text) {
    companion object {
        private val logger = Logger.withTag("TextOnlyRecordingOperation")
    }

    override suspend fun processText(scope: CoroutineScope, entryId: Long) {
        val mcpSession = mcpSessionFactory.create(scope, lazyToolLoading = chatAgent.isCloud)
        try {
            if (!allowExplicitText || !recordingProcessor.processExplicitText(recordingId, entryId, text, mcpSession)) {
                recordingProcessor.processText(
                    recordingId = recordingId,
                    mcpSession = mcpSession,
                    recordingEntryId = entryId,
                    agent = agentRouter?.route(chatAgent, text, mcpSession, canCapture = forcedTool != null) ?: chatAgent,
                    forcedTool = forcedTool?.let { { _, sessionContext -> it(sessionContext) } },
                    text = text
                )
            }
            recordingEntryDao.updateRecordingEntryStatus(
                entryId,
                status = RecordingEntryStatus.completed,
            )
        } catch (e: Exception) {
            recordingEntryDao.updateRecordingEntryStatus(
                entryId,
                status = RecordingEntryStatus.agent_error,
                error = e.message,
            )
            throw e
        }
    }
}
