package coredevices.ring.service.recordings

import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import coredevices.indexai.data.entity.ConversationMessageEntity
import coredevices.indexai.data.entity.RecordingDocument
import coredevices.indexai.data.entity.RecordingEntry
import coredevices.indexai.data.entity.RecordingEntryEntity
import coredevices.indexai.data.entity.RecordingEntryErrorType
import coredevices.indexai.data.entity.RecordingEntryStatus
import coredevices.indexai.database.dao.ConversationMessageDao
import coredevices.indexai.database.dao.RecordingEntryDao
import coredevices.ring.database.Preferences
import coredevices.ring.encryption.DocumentEncryptor
import coredevices.mcp.BuiltInMcpTool
import coredevices.mcp.SessionContext
import coredevices.mcp.data.ToolCallResult
import coredevices.ring.database.firestore.dao.FirestoreRecordingsDao
import coredevices.ring.database.firestore.dao.FirestoreTracesDao
import coredevices.ring.util.trace.TraceSessionExporter
import coredevices.ring.agent.builtin_servlets.notes.CreateNoteTool
import coredevices.ring.agent.builtin_servlets.reminders.ReminderTool
import coredevices.ring.agent.fallbackToolCall
import coredevices.ring.data.ProcessingTask
import coredevices.ring.data.RecordingProcessingTask
import coredevices.ring.data.entity.room.TraceEventData
import coredevices.ring.database.room.repository.RecordingProcessingTaskRepository
import coredevices.ring.database.room.repository.RecordingRepository
import coredevices.libindex.database.repository.RingTransferRepository
import coredevices.ring.agent.AgentAuthenticationException
import coredevices.ring.service.RecordingBackgroundScope
import coredevices.ring.service.button.RingGesture
import coredevices.ring.service.parseAsButtonSequence
import coredevices.ring.service.recordings.button.RecordingOperationFactory
import coredevices.ring.storage.RecordingStorage
import coredevices.ring.util.trace.RingTraceSession
import coredevices.util.Platform
import coredevices.util.queue.PersistentQueueScheduler
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.QuerySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class RecordingProcessingQueue(
    private val recordingStorage: RecordingStorage,
    private val transferRepository: RingTransferRepository,
    private val recordingRepository: RecordingRepository,
    private val queueTaskRepository: RecordingProcessingTaskRepository,
    private val recordingOperationFactory: RecordingOperationFactory,
    private val scope: RecordingBackgroundScope,
    private val recordingPreprocessor: RecordingPreprocessor,
    private val trace: RingTraceSession,
    settings: Settings,
    platform: Platform,
    rescheduleDelay: Duration = 1.minutes,
    maxConcurrency: Int = 20,
): KoinComponent, PersistentQueueScheduler<RecordingProcessingTask>(
    repository = queueTaskRepository,
    scope = scope,
    settings = settings,
    platform = platform,
    label = "RecordingProcessing",
    rescheduleDelay = rescheduleDelay,
    maxConcurrency = maxConcurrency,
) {
    companion object {
        private val logger = Logger.withTag("RecordingProcessingQueue")
    }

    // Best-effort guard against two concurrent emissions uploading the same
    // recording. Correctness no longer depends on it (the live re-read below is
    // idempotent); the lock just keeps the set from corrupting under concurrency.
    private val uploadingIds = mutableSetOf<Long>()
    private val uploadingIdsLock = Mutex()

    private suspend fun inFlightSnapshot(): Set<Long> =
        uploadingIdsLock.withLock { uploadingIds.toSet() }

    /** Atomically claims [id]; returns false if an upload is already in flight. */
    private suspend fun tryBeginUpload(id: Long): Boolean =
        uploadingIdsLock.withLock { uploadingIds.add(id) }

    /** Releases [id]. NonCancellable so scope teardown can't skip the release. */
    private suspend fun finishUpload(id: Long) = withContext(NonCancellable) {
        uploadingIdsLock.withLock { uploadingIds.remove(id) }
    }

    init {
        // Observe local recordings and sync to Firestore. Mirrors the old RingService
        // logic: on every emission, for each LocalRecording either (a) upload if it has
        // no firestoreId, or (b) fetch the remote doc and compare `updated` timestamps,
        // re-uploading when the local copy is newer. This catches incremental updates
        // (entries/messages added after the initial row was created), which the
        // firestoreId-only filter silently dropped.
        val preferences: Preferences = get()
        recordingRepository.getAllRecordings().drop(1).debounce(2000).onEach { recordings ->
            if (!preferences.backupEnabled.value) return@onEach
            val firestoreRecordingsDao: FirestoreRecordingsDao = get()
            val recordingEntryDao: RecordingEntryDao = get()
            val conversationMessageDao: ConversationMessageDao = get()

            // Skip pure placeholders. A row with zero entries hasn't
            // produced any user-visible content
            val recordingsWithEntries = recordingEntryDao
                .getRecordingIdsWithEntries()
                .toHashSet()

            val inFlight = inFlightSnapshot()
            // Pure-local dirty check — no per-row Firestore read (that didn't
            // scale to thousands of rows). Push when the row changed since our
            // last successful push. The cloud→local listener pins both
            // `updated` and `lastPushedUpdated` to remote on ingest, so rows
            // merely behind remote aren't seen as dirty.
            val needsPush = recordings.filter { localRecording ->
                if (localRecording.id in inFlight) return@filter false
                if (localRecording.id !in recordingsWithEntries) return@filter false
                val watermark = localRecording.lastPushedUpdated
                watermark == null || localRecording.updated.toEpochMilliseconds() > watermark
            }
            if (needsPush.isEmpty()) return@onEach
            logger.i { "Found ${needsPush.size} local recordings to push" }

            for (localRecording in needsPush) {
                if (!tryBeginUpload(localRecording.id)) continue // already in-flight
                scope.launch(Dispatchers.IO) {
                    try {
                        val entries = recordingEntryDao.getEntriesForRecording(localRecording.id).first()
                        val messages = conversationMessageDao.getMessagesForRecording(localRecording.id).first()
                        var doc = localRecording.toDocument(
                            entries = entries.map {
                                RecordingEntry(
                                    timestamp = it.timestamp,
                                    fileName = it.fileName,
                                    status = it.status,
                                    transcription = it.transcription,
                                    transcribedUsingModel = it.transcribedUsingModel,
                                    transcribedViaLocalFallback = it.transcribedViaLocalFallback,
                                    error = it.error,
                                    errorType = it.errorType,
                                    ringTransferInfo = it.ringTransferInfo,
                                    userMessageId = it.userMessageId
                                )
                            },
                            messages = messages.map { it.document },
                        )
                        if (preferences.useEncryption.value) {
                            val encryptor: DocumentEncryptor = get()
                            val key = encryptor.getKey()
                            if (key != null) {
                                doc = encryptor.encryptDocument(doc, key)
                                logger.i { "Encrypted recording ${localRecording.id} before upload" }
                            } else {
                                logger.w { "Encryption enabled but no key available — uploading unencrypted" }
                            }
                        }
                        // firestoreId is pre-allocated at createRecording
                        // time, so we always have a stable id and can use
                        // idempotent set() instead of addRecording().
                        // Legacy rows with null firestoreId fall back to
                        // the old create-doc path.
                        val existingFirestoreId = localRecording.firestoreId
                        val firestoreRecordingId = if (existingFirestoreId == null) {
                            val newId = firestoreRecordingsDao.newDocumentId()
                            recordingRepository.updateRecordingFirestoreId(localRecording.id, newId)
                            firestoreRecordingsDao.setRecording(newId, doc)
                            logger.i { "Uploaded recording ${localRecording.id} → $newId" }
                            newId
                        } else {
                            firestoreRecordingsDao.setRecording(existingFirestoreId, doc)
                            logger.i { "Pushed recording ${localRecording.id} → $existingFirestoreId" }
                            existingFirestoreId
                        }
                        // Watermark the version we just pushed so this row
                        // isn't rescanned as dirty until it changes again.
                        recordingRepository.setLastPushedUpdated(
                            localRecording.id,
                            localRecording.updated.toEpochMilliseconds(),
                        )
                        val isFinal = entries.isNotEmpty() && entries.all {
                            it.status == RecordingEntryStatus.completed || it.status.isError()
                        }
                        if (isFinal) {
                            try {
                                val exporter: TraceSessionExporter = get()
                                val sessions = exporter.exportForRecording(localRecording.id)
                                if (sessions.isNotEmpty()) {
                                    val firestoreTracesDao: FirestoreTracesDao = get()
                                    firestoreTracesDao.setTrace(firestoreRecordingId, sessions)
                                    logger.i { "Uploaded trace (${sessions.size} sessions) for recording ${localRecording.id} → $firestoreRecordingId" }
                                }
                            } catch (e: Exception) {
                                logger.e(e) { "Error uploading trace for recording ${localRecording.id}" }
                            }
                        }
                    } catch (e: Exception) {
                        logger.e(e) { "Error uploading recording ${localRecording.id} to Firestore" }
                    } finally {
                        finishUpload(localRecording.id)
                    }
                }
            }
        }.flowOn(Dispatchers.IO).catch {
            logger.e(it) { "Error in local recording upload observer" }
        }.launchIn(scope)

        // Cloud → Local recording auto-pull. Symmetric to the upload
        // observer above and to IndexFeedSyncService for items+lists:
        // a fresh device that signs in (or any device that comes back
        // online) sees every Firestore recording mirrored into Room
        // without the user having to tap Sync now. Auth-gated through
        // [authStateChanged] because FirestoreRecordingsDao throws if
        // accessed unauthenticated, and this singleton is constructed
        // eagerly at app start. flatMapLatest cancels the inner snapshot
        // listener on sign-out and resubscribes on sign-in.
        @OptIn(ExperimentalCoroutinesApi::class)
        flow {
            emit(Firebase.auth.currentUser)
            Firebase.auth.authStateChanged.collect { emit(it) }
        }.flatMapLatest { user ->
            val firestoreRecordingsDao: FirestoreRecordingsDao = get()
            if (user == null) flow<QuerySnapshot> {} else firestoreRecordingsDao.changesFlow()
        }.onEach { snap ->
            if (!preferences.backupEnabled.value) return@onEach
            // Walk every doc in the snapshot. ingestRemoteRecording
            // internally compares remote.updated vs local.updated and
            // no-ops when local is at-or-newer, so this path is
            // idempotent. Includes both new docs (no local row) and
            // remote-newer updates from other devices.
            var ingested = 0
            for (doc in snap.documents) {
                try {
                    val before = recordingRepository.getByFirestoreId(doc.id)
                    ingestRemoteRecording(doc.id, doc.data<RecordingDocument>())
                    val after = recordingRepository.getByFirestoreId(doc.id)
                    if (before == null || (after != null && after.updated != before.updated)) {
                        ingested++
                    }
                } catch (e: Exception) {
                    logger.w(e) { "auto-pull: skip ${doc.id}: ${e.message}" }
                }
            }
            // Process REMOVED events so hard deletes from Firestore
            // (dedup cleanup, Firebase Console, another client) propagate
            // to local Room. Without this branch, the local row stays
            // and the upload observer re-creates the deleted Firestore
            // doc via `setRecording(deletedId, doc)` on its next emit
            // — undoing the cleanup. Mirrors what IndexFeedSyncService
            // already does for items / lists.
            var removed = 0
            for (change in snap.documentChanges) {
                if (change.type != dev.gitlive.firebase.firestore.ChangeType.REMOVED) continue
                val id = change.document.id
                val local = recordingRepository.getByFirestoreId(id) ?: continue
                try {
                    recordingRepository.deleteRecording(local.id)
                    removed++
                } catch (e: Exception) {
                    logger.w(e) { "auto-pull: failed to delete local ${local.id} for removed firestoreId $id: ${e.message}" }
                }
            }
            if (ingested > 0 || removed > 0) {
                logger.i { "auto-pull: ingested=$ingested removed=$removed" }
            }
        }.flowOn(Dispatchers.IO).catch {
            logger.e(it) { "Error in remote recording pull observer" }
        }.launchIn(scope)
    }

    /** Mirror a single remote [RecordingDocument] into Room. Handles
     *  three cases:
     *
     *    1. Recording isn't local yet → create + populate children.
     *    2. Local copy is older than remote → wipe-and-replace children,
     *       overwrite mutable LocalRecording fields, pin `updated` to
     *       remote.
     *    3. Local copy is at-or-newer than remote → no-op.
     *
     *  Decrypts the document first if it carries an encrypted envelope. */
    suspend fun ingestRemoteRecording(firestoreId: String, document: RecordingDocument) {
        val recordingEntryDao: RecordingEntryDao = get()
        val conversationMessageDao: ConversationMessageDao = get()
        val encryptor: DocumentEncryptor = get()

        var recording = document
        if (recording.encrypted != null) {
            val key = encryptor.getKey()
            if (key != null) {
                recording = encryptor.decryptDocument(recording, key)
            } else {
                logger.w { "Encrypted recording $firestoreId but no key — storing encrypted" }
            }
        }

        val existing = recordingRepository.getByFirestoreId(firestoreId)
        if (existing != null && recording.updated <= existing.updated.toEpochMilliseconds()) {
            // Local is up-to-date or newer; the upload observer will
            // push our copy back if needed.
            return
        }

        val localId = if (existing != null) {
            // Update existing row's mutable fields and wipe children
            // before reinsert. Wrapped in their own DAO transactions; the
            // outer call here doesn't need to be transactional because
            // any partial failure would re-trigger the same path on the
            // next snapshot fire (idempotent on (firestoreId, updated)).
            recordingRepository.updateRecording(
                existing.copy(
                    localTimestamp = recording.timestamp,
                    assistantTitle = recording.assistantSession?.title,
                    updated = Instant.fromEpochMilliseconds(recording.updated),
                )
            )
            recordingEntryDao.deleteAllForRecording(existing.id)
            conversationMessageDao.deleteAllForRecording(existing.id)
            existing.id
        } else {
            recordingRepository.createRecording(
                firestoreId = firestoreId,
                localTimestamp = recording.timestamp,
                assistantTitle = recording.assistantSession?.title,
                updated = recording.updated,
            )
        }
        if (recording.entries.isNotEmpty()) {
            recordingEntryDao.insertRecordingEntries(
                recording.entries.map { entry ->
                    RecordingEntryEntity(
                        recordingId = localId,
                        timestamp = entry.timestamp,
                        fileName = entry.fileName,
                        status = entry.status,
                        transcription = entry.transcription,
                        transcribedUsingModel = entry.transcribedUsingModel,
                        transcribedViaLocalFallback = entry.transcribedViaLocalFallback,
                        error = entry.error,
                        errorType = entry.errorType,
                        ringTransferInfo = entry.ringTransferInfo,
                        userMessageId = entry.userMessageId,
                    )
                }
            )
        }
        recording.assistantSession?.messages?.takeIf { it.isNotEmpty() }?.let { messages ->
            conversationMessageDao.insertMessages(
                messages.map { ConversationMessageEntity(recordingId = localId, document = it) }
            )
        }
        // Pin updated to remote value — the entry/message inserts auto-
        // bumped `updated` to now() which would round-trip back as a
        // re-upload via the push observer.
        recordingRepository.setRecordingUpdated(
            localId,
            Instant.fromEpochMilliseconds(recording.updated),
        )
        // Watermark to now
        recordingRepository.setLastPushedUpdated(
            localId,
            Clock.System.now().toEpochMilliseconds(),
        )
    }

    override suspend fun processTask(task: RecordingProcessingTask) {
        val taskData = task.task
        val stage = task.lastSuccessfulStage?.let { RecordingProcessingStage.fromJson(it) }
        val handle = TaskHandle(task.id, stage)
        when (taskData) {
            is ProcessingTask.AudioRecording -> handleRecording(handle, taskData)
            is ProcessingTask.LocalAudioRecording -> handleRecording(handle, taskData)
            is ProcessingTask.TextRecording -> handleChat(handle, taskData)
        }
    }

    private suspend fun forcedNoteTool(messageText: String, sessionContext: SessionContext): ToolCallResult {
        val call = get<Preferences>().defaultCaptureType.value.fallbackToolCall(messageText)
        val tool: BuiltInMcpTool =
            if (call.toolName == ReminderTool.TOOL_NAME) ReminderTool() else get<CreateNoteTool>()
        return tool.call(call.arguments, sessionContext)
    }

    private suspend fun handleRecording(
        handle: TaskHandle,
        recordingId: Long,
        fileId: String,
        transferId: Long?,
        buttonSequence: String?
    ) {
        try {
            trace.markEvent("recording_preprocessing_start", TraceEventData.TransferIdInfo(transferId ?: -1))
            recordingPreprocessor.preprocess(fileId)
            trace.markEvent("recording_preprocessing_end", TraceEventData.TransferIdInfo(transferId ?: -1))
        } catch (e: Exception) {
            logger.e(e) { "Preprocessing failed for file $fileId: ${e.message}, skipping preprocessing" }
        }
        val operation = try {
            recordingOperationFactory.createForButtonSequence(
                recordingId = recordingId,
                fileId = fileId,
                transferId = transferId,
                forcedNoteTool = ::forcedNoteTool,
                sequence = buttonSequence?.parseAsButtonSequence()
            )
        } catch (e: AgentAuthenticationException) {
            logger.e(e) { "Creation of recording operation failed" }
            withContext(Dispatchers.IO) {
                val recordingEntryDao: RecordingEntryDao = get()
                val stagedEntry =
                    (handle.stage as? RecordingProcessingStage.RecordingEntryCreated)
                        ?.recordingEntryId?.let { recordingEntryDao.getById(it) }
                if (stagedEntry != null) {
                    // Retrying an existing entry — update it in place rather than
                    // inserting a duplicate failed entry on the same recording.
                    recordingEntryDao.backfillRecordingEntryFileName(stagedEntry.id, fileId)
                    recordingEntryDao.updateRecordingEntryStatus(
                        stagedEntry.id,
                        status = RecordingEntryStatus.agent_error,
                        error = "Login required for cloud processing",
                        errorType = RecordingEntryErrorType.login_required
                    )
                    // Keep parity with createFailedRecordingEntry: surface the error
                    // as the transcription text — but never clobber a real transcript.
                    if (stagedEntry.transcription.isNullOrBlank()) {
                        recordingEntryDao.updateRecordingEntryTranscription(
                            stagedEntry.id,
                            transcription = "Error: Login required for cloud processing",
                            modelUsed = stagedEntry.transcribedUsingModel,
                            localFallback = stagedEntry.transcribedViaLocalFallback,
                        )
                    }
                    // The insert path bumps the parent recording; do the same so
                    // sync dirty-detection sees the in-place change.
                    recordingEntryDao.touchLocalRecording(recordingId, Clock.System.now())
                } else {
                    recordingRepository.createFailedRecordingEntry(
                        recordingId = recordingId,
                        errorMessage = "Login required for cloud processing",
                        errorType = RecordingEntryErrorType.login_required,
                        fileName = fileId
                    )
                }
            }
            return
        }
        operation.run(handle)
    }

    private suspend fun handleRecording(handle: TaskHandle, task: ProcessingTask.LocalAudioRecording) {
        val (fileId, buttonSequence) = task
        logger.v { "Handling local recording $fileId" }
        val recordingId = if (handle.stage is RecordingProcessingStage.RecordingEntityCreated) {
            (handle.stage as RecordingProcessingStage.RecordingEntityCreated).recordingEntityId
        } else {
            val firestoreRecordingsDao: FirestoreRecordingsDao = get()
            val id = recordingRepository.createRecording(
                firestoreId = firestoreRecordingsDao.newDocumentId(),
                localTimestamp = task.created,
            )
            handle.updateStage(
                RecordingProcessingStage.RecordingEntityCreated(id)
            )
            id
        }
        handleRecording(
            handle,
            recordingId,
            fileId = fileId,
            transferId = null,
            buttonSequence = buttonSequence
        )
    }

    private suspend fun handleRecording(handle: TaskHandle, task: ProcessingTask.AudioRecording) {
        val (buttonSequence, transferId) = task
        logger.v { "Handling transfer $transferId" }
        trace.markEvent("handling_audio_task_start", TraceEventData.HandlingAudioTask(transferId))
        val transfer = transferRepository.getRingTransferById(transferId)
            ?: throw IllegalStateException("Transfer $transferId not found")
        val fileId = transfer.fileId
            ?: throw IllegalStateException("Transfer $transferId has no associated fileId")
        val recordingId = if (handle.stage is RecordingProcessingStage.RecordingEntityCreated) {
            val res = (handle.stage as RecordingProcessingStage.RecordingEntityCreated).recordingEntityId
            trace.markEvent("recording_entity_reused", TraceEventData.RecordingEntityCreated(
                recordingId = res,
                transferId = transferId
            ))
            transferRepository.linkRecordingToTransfer(
                transferId = transferId,
                recordingId = res
            )
            res
        } else {
            val firestoreRecordingsDao: FirestoreRecordingsDao = get()
            val id = recordingRepository.createRecordingForTransfer(
                firestoreId = firestoreRecordingsDao.newDocumentId(),
                localTimestamp = transfer.transferInfo?.buttonPressed?.let { Instant.fromEpochMilliseconds(it) } ?: task.created,
                transferId = transferId,
            )
            queueTaskRepository.updateTaskRecordingId(
                taskId = handle.taskId,
                recordingId = id
            )
            trace.markEvent("recording_entity_created", TraceEventData.RecordingEntityCreated(
                recordingId = id,
                transferId = transferId
            ))
            handle.updateStage(
                RecordingProcessingStage.RecordingEntityCreated(id)
            )
            id
        }
        handleRecording(
            handle = handle,
            recordingId = recordingId,
            fileId = fileId,
            transferId = transferId,
            buttonSequence = buttonSequence
        )
        trace.markEvent("handling_audio_task_end", TraceEventData.HandlingAudioTask(transferId))
    }

    private suspend fun handleChat(
        handle: TaskHandle,
        task: ProcessingTask.TextRecording
    ) {
        val transcription = task.transcription
        val gesture = task.buttonSequence?.parseAsButtonSequence()?.let { RingGesture.forSequence(it) }
        logger.v { "Handling text recording" }
        val recordingId = if (handle.stage is RecordingProcessingStage.RecordingEntityCreated) {
            (handle.stage as RecordingProcessingStage.RecordingEntityCreated).recordingEntityId
        } else {
            val firestoreRecordingsDao: FirestoreRecordingsDao = get()
            val id = recordingRepository.createRecording(
                firestoreId = firestoreRecordingsDao.newDocumentId(),
                localTimestamp = task.created,
            )
            if (task.buttonSequence != null) {
                queueTaskRepository.updateTaskRecordingId(taskId = handle.taskId, recordingId = id)
            }
            handle.updateStage(
                RecordingProcessingStage.RecordingEntityCreated(id)
            )
            id
        }
        val operation = recordingOperationFactory.createTextOnlyOperation(
            recordingId = recordingId,
            text = transcription,
            forcedTool = { sessionContext -> forcedNoteTool(transcription, sessionContext) },
            gesture = gesture,
        )
        operation.run(handle)
    }

    private suspend fun scheduleTask(task: RecordingProcessingTask): Long {
        val id = withContext(Dispatchers.IO) {
            queueTaskRepository.insertTask(task)
        }
        super.scheduleTask(id)
        return id
    }

    /**
     * Queues an audio processing task.
     * @return A deferred that completes with the created recording entry ID, or null if none was created/failure.
     */
    suspend fun queueAudioProcessing(
        transferId: Long,
        buttonSequence: String?,
    ) {
        val task = ProcessingTask.AudioRecording(
            transferId = transferId,
            buttonSequence = buttonSequence,
        )
        trace.markEvent("scheduling_audio_task",
            TraceEventData.SchedulingAudioTask(transferId, buttonSequence)
        )
        scheduleTask(
            RecordingProcessingTask(
                task = task
            )
        )
    }

    /**
     * Queues an audio processing task.
     * @return A deferred that completes with the created recording entry ID, or null if none was created/failure.
     */
    suspend fun queueLocalAudioProcessing(
        fileId: String,
        buttonSequence: String? = null,
    ) {
        if ((recordingStorage.statCachedRecordingSource(fileId) ?: 0L) == 0L) {
            logger.w { "Local recording $fileId is missing/empty, ignoring" }
            return
        }
        val task = ProcessingTask.LocalAudioRecording(
            fileId = fileId,
            buttonSequence = buttonSequence,
        )
        trace.markEvent("scheduling_local_audio_task")
        scheduleTask(
            RecordingProcessingTask(
                task = task
            )
        )
    }

    suspend fun queueTextProcessing(
        transcription: String,
        buttonSequence: String? = null,
    ) {
        val task = ProcessingTask.TextRecording(
            transcription = transcription,
            buttonSequence = buttonSequence,
        )
        trace.markEvent("scheduling_text_task")
        scheduleTask(
            RecordingProcessingTask(
                task = task
            )
        )
    }

    suspend fun retryRecording(
        transferId: Long,
        buttonSequence: String?,
        recordingId: Long,
        recordingEntryId: Long,
    ) {
        val stage = RecordingProcessingStage.RecordingEntryCreated(
            recordingEntryId = recordingEntryId,
            recordingEntityId = recordingId,
        )
        val persistedButtonSequence = buttonSequence
            ?: queueTaskRepository.getLatestButtonSequenceForTransfer(transferId)
        val task = ProcessingTask.AudioRecording(
            transferId = transferId,
            buttonSequence = persistedButtonSequence,
        )
        scheduleTask(
            RecordingProcessingTask(
                task = task,
                lastSuccessfulStage = stage.toJson(),
            )
        )
    }

    suspend fun retryLocalRecording(
        fileId: String,
        buttonSequence: String?,
        recordingId: Long,
        recordingEntryId: Long,
    ) {
        val stage = RecordingProcessingStage.RecordingEntryCreated(
            recordingEntryId = recordingEntryId,
            recordingEntityId = recordingId,
        )
        val task = ProcessingTask.LocalAudioRecording(
            fileId = fileId,
            buttonSequence = buttonSequence,
        )
        scheduleTask(
            RecordingProcessingTask(
                task = task,
                lastSuccessfulStage = stage.toJson(),
            )
        )
    }

    inner class TaskHandle(val taskId: Long, initialStage: RecordingProcessingStage?) {
        val stage: RecordingProcessingStage? get() = _stage
        private var _stage: RecordingProcessingStage? = initialStage
        suspend fun updateStage(newStage: RecordingProcessingStage) {
            _stage = newStage
            val stageString = newStage.toJson()
            withContext(Dispatchers.IO) {
                queueTaskRepository.updateLastSuccessfulStage(taskId, stageString)
            }
        }
    }
}

@Serializable
sealed interface RecordingProcessingStageJson {
    @Serializable
    data class RecordingEntityCreated(val recordingEntityId: Long): RecordingProcessingStageJson
    @Serializable
    data class RecordingEntryCreated(val recordingEntryId: Long, val recordingEntityId: Long): RecordingProcessingStageJson
}

fun RecordingProcessingStage.toJson(): String {
    return Json.encodeToString(
        // Remember this will return first matching type, so subsequent types should be earlier
        when (this) {
            is RecordingProcessingStage.RecordingEntryCreated -> RecordingProcessingStageJson.RecordingEntryCreated(
                recordingEntryId = this.recordingEntryId,
                recordingEntityId = this.recordingEntityId
            )
            is RecordingProcessingStage.RecordingEntityCreated -> RecordingProcessingStageJson.RecordingEntityCreated(
                recordingEntityId = this.recordingEntityId
            )
        }
    )
}

sealed interface RecordingProcessingStage {
    open class RecordingEntityCreated(val recordingEntityId: Long) : RecordingProcessingStage
    open class RecordingEntryCreated : RecordingEntityCreated {
        val recordingEntryId: Long
        constructor(recordingEntryId: Long, previous: RecordingEntityCreated): super(previous.recordingEntityId) {
            this.recordingEntryId = recordingEntryId
        }
        constructor(recordingEntryId: Long, recordingEntityId: Long): super(recordingEntityId) {
            this.recordingEntryId = recordingEntryId
        }
    }

    companion object {
        fun fromJson(json: String): RecordingProcessingStage {
            val jsonElement = Json.decodeFromString<RecordingProcessingStageJson>(json)
            return when (jsonElement) {
                is RecordingProcessingStageJson.RecordingEntityCreated -> RecordingEntityCreated(
                    recordingEntityId = jsonElement.recordingEntityId
                )
                is RecordingProcessingStageJson.RecordingEntryCreated -> RecordingEntryCreated(
                    recordingEntryId = jsonElement.recordingEntryId,
                    recordingEntityId = jsonElement.recordingEntityId
                )
            }
        }
    }
}
