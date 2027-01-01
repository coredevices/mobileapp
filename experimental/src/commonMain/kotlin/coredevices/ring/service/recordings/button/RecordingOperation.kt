package coredevices.ring.service.recordings.button

import co.touchlab.kermit.Logger
import com.mmk.kmpnotifier.notification.NotifierManager
import coredevices.indexai.agent.Agent
import coredevices.indexai.data.entity.RecordingEntryEntity
import coredevices.indexai.data.entity.RecordingEntryErrorType
import coredevices.indexai.data.entity.RecordingEntryStatus
import coredevices.indexai.database.dao.RecordingEntryDao
import coredevices.mcp.SessionContext
import coredevices.mcp.data.ToolCallResult
import coredevices.ring.agent.IntentAgentRouter
import coredevices.ring.agent.McpSessionFactory
import coredevices.ring.data.entity.room.TraceEventData
import coredevices.libindex.database.repository.RingTransferRepository
import coredevices.ring.database.Preferences
import coredevices.ring.service.RecordingBackgroundScope
import coredevices.ring.service.recordings.RecordingProcessingQueue
import coredevices.ring.service.recordings.RecordingProcessingStage
import coredevices.ring.service.recordings.RecordingProcessor
import coredevices.ring.storage.RecordingStorage
import coredevices.ring.util.trace.RingTraceSession
import coredevices.util.WatchNotifier
import coredevices.util.queue.RecoverableTaskException
import coredevices.util.transcription.TranscriptionException
import coredevices.util.transcription.TranscriptionSessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

interface RecordingOperation {
    suspend fun run(handle: RecordingProcessingQueue.TaskHandle? = null)
}

/** An operation whose transcription is available before agent processing finishes. */
interface TranscribingRecordingOperation : RecordingOperation {
    /** Invoked with the persisted transcript, before agent processing starts. */
    var onTranscriptionPersisted: (suspend (transcription: String) -> Unit)?
}

/**
 * Creates the recording entry, transcribes the audio and persists the transcript, then hands the
 * text to [processTranscription].
 */
abstract class TranscribedRecordingOperation(
    protected val recordingId: Long,
    protected val transferId: Long?,
    protected val fileId: String,
    protected val trace: RingTraceSession,
) : TranscribingRecordingOperation, KoinComponent {
    companion object {
        private val logger = Logger.withTag("TranscribedRecordingOperation")
    }

    override var onTranscriptionPersisted: (suspend (transcription: String) -> Unit)? = null

    private val recordingStorage: RecordingStorage by inject()
    private val watchNotifier: WatchNotifier by inject()
    protected val recordingEntryDao: RecordingEntryDao by inject()
    protected val recordingProcessor: RecordingProcessor by inject()
    private val ringTransferRepository: RingTransferRepository by inject()
    private val recordingBackgroundScope: RecordingBackgroundScope by inject()
    private val prefs: Preferences by inject()
    private var lastNotEnoughMemoryNotif: Instant? = null

    fun sendNotEnoughMemoryNotification() {
        val now = Clock.System.now()
        if (lastNotEnoughMemoryNotif == null || now - lastNotEnoughMemoryNotif!! > 5.minutes) {
            val title = "Low Memory Warning"
            val body = "Offline speech recognition failed due to low memory. Please consider closing other apps or using online speech recognition only."
            NotifierManager.getLocalNotifier().notify {
                this.title = title
                this.body = body
            }
            watchNotifier.send("stt-low-memory", title, body)
            lastNotEnoughMemoryNotif = now
        }
    }

    private suspend fun buildDictionaryContext(): List<String> = buildList {
        val approvedContacts = prefs.approvedBeeperContacts.value
        approvedContacts.forEach {
            add(it.name)
            it.nickname?.let { nick -> add(nick) }
        }
    }

    /** Creates this recording's feed entry, or reuses the one an earlier attempt created. */
    protected suspend fun createRecordingEntry(handle: RecordingProcessingQueue.TaskHandle?): Long {
        val entryId = withContext(Dispatchers.IO) {
            if (handle?.stage is RecordingProcessingStage.RecordingEntryCreated) {
                val id = (handle.stage as RecordingProcessingStage.RecordingEntryCreated).recordingEntryId
                // Reused entries from the auth-failure path may predate fileName
                // being captured there — backfill so playback/export work.
                recordingEntryDao.backfillRecordingEntryFileName(id, fileId)
                trace.markEvent(
                    "recording_entry_reused",
                    TraceEventData.RecordingEntryInfo(id, recordingId, transferId ?: -1)
                )
                id
            } else {
                val newId = recordingEntryDao.insertRecordingEntry(
                    RecordingEntryEntity(
                        recordingId = recordingId,
                        fileName = fileId
                    )
                )
                trace.markEvent(
                    "recording_entry_created",
                    TraceEventData.RecordingEntryInfo(newId, recordingId, transferId ?: -1)
                )
                handle?.updateStage(RecordingProcessingStage.RecordingEntryCreated(
                    recordingEntryId = newId,
                    previous = handle.stage!! as RecordingProcessingStage.RecordingEntityCreated)
                )
                newId
            }
        }
        transferId?.let {
            ringTransferRepository.linkRecordingEntryToTransfer(
                transferId,
                entryId
            )
        }
        return entryId
    }

    override suspend fun run(handle: RecordingProcessingQueue.TaskHandle?) {
        val entryId = createRecordingEntry(handle)
        val (source, meta) = recordingStorage.openRecordingSource(fileId)
        // Stage the upload for the sync queue on the long-lived background scope. The local
        // cache file is already fully written by the time we get here, so the rest of the
        // operation (transcription / agent) doesn't depend on this completing, and a
        // failure should not block — or be cancelled by — the processing queue slot.
        recordingBackgroundScope.launch(Dispatchers.IO) {
            try {
                trace.markEvent("persist_recording_start", TraceEventData.PersistRecordingStart(
                    recordingId = recordingId,
                    transferId = transferId,
                    fileId = fileId
                ))
                recordingStorage.persistRecording(fileId)
                trace.markEvent("persist_recording_end", TraceEventData.PersistRecordingStart(
                    recordingId = recordingId,
                    transferId = transferId,
                    fileId = fileId
                ))
            } catch (e: Exception) {
                logger.e(e) { "Error persisting recording $fileId" }
                trace.markEvent("persist_recording_fail", TraceEventData.PersistRecordingStart(
                    recordingId = recordingId,
                    transferId = transferId,
                    fileId = fileId
                ))
            }
        }
        coroutineScope {
            val transcription = try {
                trace.markEvent("transcription_start", TraceEventData.TranscriptionStart(
                    recordingId = recordingId,
                    recordingEntryId = entryId,
                    transferId = transferId ?: -1
                ))
                val dictionaryContext = buildDictionaryContext()
                // Bound the actual collection (the blocking transcription), converting a timeout
                // into a clean non-cancellation exception so it classifies as a normal failure and
                // never propagates a CancellationException into the queue scheduler. The native
                // call can't be interrupted, but timing out frees this processing slot promptly.
                val txt = withTimeoutOrNull(RecordingProcessor.TRANSCRIPTION_TIMEOUT) {
                    recordingProcessor.transcribe(
                        audioSource = source,
                        sampleRate = meta.cachedMetadata.sampleRate,
                        dictionaryContext = dictionaryContext,
                    ).flowOn(Dispatchers.IO)
                        .first { it is TranscriptionSessionStatus.Transcription } as TranscriptionSessionStatus.Transcription
                } ?: throw TranscriptionException.TranscriptionServiceError(
                    "Transcription timed out after ${RecordingProcessor.TRANSCRIPTION_TIMEOUT}"
                )
                trace.markEvent("transcription_end", TraceEventData.TranscriptionEnd(
                    recordingId = recordingId,
                    recordingEntryId = entryId,
                    transferId = transferId ?: -1,
                    transcriptLength = txt.text.length,
                    modelUsed = txt.modelUsed,
                ))
                txt
            } catch (e: TranscriptionException.TranscriptionNetworkError) {
                trace.markEvent("transcription_fail", TraceEventData.TranscriptionFail(
                    recordingId = recordingId,
                    recordingEntryId = entryId,
                    transferId = transferId ?: -1,
                    modelUsed = e.modelUsed,
                    reason = "Network error: ${e.message}"
                ))
                recordingEntryDao.updateRecordingEntryStatus(
                    entryId,
                    status = RecordingEntryStatus.transcription_error,
                    error = "Network error during transcription: ${e.message}",
                    errorType = e.errorType
                )
                recordingEntryDao.updateRecordingEntryTranscription(
                    entryId,
                    transcription = null,
                    modelUsed = e.modelUsed
                )
                throw RecoverableTaskException("Network error during transcription", e)
            } catch (e: TranscriptionException.TranscriptionInProgress) {
                // The single native model handle is busy with another (possibly cancelled-but-
                // still-running) transcription. Don't fail the recording or write
                // transcription_error — defer and let the queue retry once the model is free.
                trace.markEvent("transcription_fail", TraceEventData.TranscriptionFail(
                    recordingId = recordingId,
                    recordingEntryId = entryId,
                    transferId = transferId ?: -1,
                    modelUsed = e.modelUsed,
                    reason = "Transcription model busy, deferring: ${e.message}"
                ))
                throw RecoverableTaskException("Transcription model busy", e)
            } catch (e: Exception) {
                if (e is TranscriptionException.NotEnoughMemory) {
                    sendNotEnoughMemoryNotification()
                }
                trace.markEvent("transcription_fail", TraceEventData.TranscriptionFail(
                    recordingId = recordingId,
                    recordingEntryId = entryId,
                    transferId = transferId ?: -1,
                    modelUsed = (e as? TranscriptionException)?.modelUsed,
                    reason = e.message ?: "Unknown"
                ))
                recordingEntryDao.updateRecordingEntryStatus(
                    entryId,
                    status = RecordingEntryStatus.transcription_error,
                    error = e.message,
                    errorType = (e as? TranscriptionException)?.errorType
                        ?: RecordingEntryErrorType.transcription_failed
                )
                if (e is TranscriptionException) {
                    recordingEntryDao.updateRecordingEntryTranscription(
                        entryId,
                        transcription = null,
                        modelUsed = e.modelUsed
                    )
                }
                throw e
            } finally {
                source.close()
            }
            recordingEntryDao.updateRecordingEntryTranscription(
                entryId,
                transcription.text,
                transcription.modelUsed,
                transcription.localFallback,
            )
            onTranscriptionPersisted?.invoke(transcription.text)
            processTranscription(this, entryId, transcription.text)
        }
    }

    /** Runs after the transcript is persisted; [scope] lives for the rest of the operation. */
    protected abstract suspend fun processTranscription(scope: CoroutineScope, entryId: Long, text: String)
}

open class DefaultRecordingOperation(
    private val mcpSessionFactory: McpSessionFactory,
    private val chatAgent: Agent,
    recordingId: Long,
    transferId: Long?,
    fileId: String,
    trace: RingTraceSession,
    private val forcedTool: (suspend (messageText: String, assistantMessage: String?, sessionContext: SessionContext) -> ToolCallResult)?,
    private val agentRouter: IntentAgentRouter? = null,
    private val allowExplicitText: Boolean = false,
) : TranscribedRecordingOperation(recordingId, transferId, fileId, trace) {
    companion object {
        private val logger = Logger.withTag("DefaultRecordingOperation")
    }

    override suspend fun processTranscription(scope: CoroutineScope, entryId: Long, text: String) {
        val mcpSession = mcpSessionFactory.create(scope, lazyToolLoading = chatAgent.isCloud)
        try {
            trace.markEvent("mcp_session_open_start", TraceEventData.RecordingEntryInfo(
                entryId,
                recordingId,
                transferId ?: -1
            ))
            mcpSession.openSession()
            trace.markEvent("mcp_session_open_end", TraceEventData.RecordingEntryInfo(
                entryId,
                recordingId,
                transferId ?: -1
            ))
            logger.d { "Agent running..." }
            recordingEntryDao.updateRecordingEntryStatus(
                entryId,
                status = RecordingEntryStatus.agent_processing
            )
            if (!allowExplicitText || !recordingProcessor.processExplicitText(recordingId, entryId, text, mcpSession)) {
                recordingProcessor.processText(
                    recordingId = recordingId,
                    recordingEntryId = entryId,
                    mcpSession = mcpSession,
                    agent = agentRouter?.route(chatAgent, text, mcpSession, canCapture = forcedTool != null) ?: chatAgent,
                    forcedTool = forcedTool?.let { { assistantMessage, sessionContext -> it(text, assistantMessage, sessionContext) } },
                    text = text
                )
            }
            logger.d { "Processing complete." }
            recordingEntryDao.updateRecordingEntryStatus(
                entryId,
                status = RecordingEntryStatus.completed
            )
        } catch (e: Exception) {
            recordingEntryDao.updateRecordingEntryStatus(
                entryId,
                status = RecordingEntryStatus.agent_error,
                error = e.message,
                errorType = RecordingEntryErrorType.agent_failed
            )
            throw e
        } finally {
            withTimeout(3.seconds) {
                mcpSession.closeSession()
            }
        }
    }
}
