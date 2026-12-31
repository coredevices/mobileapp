package coredevices.ring.service

import CommonRoutes
import co.touchlab.kermit.Logger
import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.index_notif_action_error
import coreapp.ring.generated.resources.index_notif_agent_error
import coreapp.ring.generated.resources.index_notif_alarm_set
import coreapp.ring.generated.resources.index_notif_answered
import coreapp.ring.generated.resources.index_notif_assistant_complete
import coreapp.ring.generated.resources.index_notif_calendar_added
import coreapp.ring.generated.resources.index_notif_email_to_me
import coreapp.ring.generated.resources.index_notif_evicted_text
import coreapp.ring.generated.resources.index_notif_evicted_title
import coreapp.ring.generated.resources.index_notif_legacy_text
import coreapp.ring.generated.resources.index_notif_legacy_title
import coreapp.ring.generated.resources.index_notif_no_audio_text
import coreapp.ring.generated.resources.index_notif_no_audio_title
import coreapp.ring.generated.resources.index_notif_pairing_text
import coreapp.ring.generated.resources.index_notif_pairing_title
import coreapp.ring.generated.resources.index_notif_recovering_text
import coreapp.ring.generated.resources.index_notif_recovering_title
import coreapp.ring.generated.resources.index_notif_reminder_set
import coreapp.ring.generated.resources.index_notif_send_to
import coreapp.ring.generated.resources.index_notif_speech_model_pending_text
import coreapp.ring.generated.resources.index_notif_speech_model_pending_title
import coreapp.ring.generated.resources.index_notif_speech_model_required_text
import coreapp.ring.generated.resources.index_notif_speech_model_required_title
import coreapp.ring.generated.resources.index_notif_timer_set
import coreapp.ring.generated.resources.index_notif_timer_set_no_duration
import coreapp.ring.generated.resources.index_notif_transcribe_failed
import coreapp.ring.generated.resources.index_notif_transfer_failed
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.error
import coredevices.indexai.data.entity.MessageRole
import coredevices.indexai.data.entity.RecordingEntryEntity
import coredevices.indexai.data.entity.RecordingEntryErrorType
import coredevices.indexai.data.entity.RecordingEntryStatus
import coredevices.indexai.data.entity.isAnswer
import coredevices.indexai.database.dao.ConversationMessageDao
import coredevices.libindex.database.entity.RingTransfer
import coredevices.libindex.database.entity.RingTransferStatus
import coredevices.libindex.database.repository.RingTransferRepository
import coredevices.mcp.data.SemanticResult
import coredevices.mcp.data.isConfirmationRequest
import coredevices.ring.agent.integrations.providers.IntegrationProvider
import coredevices.ring.agent.integrations.providers.IntegrationProviderRepository
import coredevices.ring.agent.integrations.providers.LegacyDestinations
import coredevices.ring.data.IndexTimestamp
import coredevices.ring.data.InflightIndexNotification
import coredevices.ring.data.NoteShortcutType
import coredevices.ring.data.entity.room.TraceEventData
import coredevices.ring.database.Preferences
import coredevices.ring.database.room.repository.RecordingRepository
import coredevices.ring.ui.UITimeUtil
import coredevices.ring.ui.components.chat.actionText
import coredevices.ring.ui.navigation.RingRoutes
import coredevices.ring.util.trace.RingTraceSession
import coredevices.util.BugReportContext
import coredevices.util.Platform
import coredevices.util.transcription.LocalTranscriptionService
import coredevices.util.transcription.SpeechModelPrompt
import io.ktor.http.encodeURLParameter
import io.ktor.utils.io.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format
import kotlinx.datetime.format.char
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.Instant
import org.jetbrains.compose.resources.getString

data class GenericNotification(
    val id: Int,
    val title: String,
    val contentText: String? = null,
    val inProgress: NotificationProgress? = null,
    val localOnly: Boolean = false,
    val deepLink: String? = null,
    val actions: List<NotificationAction> = emptyList(),
    val channel: IndexNotificationChannel = IndexNotificationChannel.Default,
    val timeoutAfter: Duration? = null
)

enum class IndexNotificationChannel {
    Default,
    /** Notifications showing the action taken for a recording (e.g. "Noted"). */
    IndexAction,
    /** Something is wrong with the ring and the user has to act (e.g. re-pair). */
    Problem
}

data class NotificationAction(
    val title: String,
    val deepLink: String,
    /** Handle the deep link without bringing the app to the foreground. */
    val background: Boolean = false,
)

sealed interface NotificationProgress {
    object Indeterminate: NotificationProgress
    data class Determinate(val progress: Float): NotificationProgress
}

// Fixed id so repeated prompts replace the visible notification rather than stack.
internal const val SPEECH_MODEL_PROMPT_NOTIFICATION_ID = 5
internal const val LEGACY_DESTINATION_NOTIFICATION_ID = 6
internal val COLLECTIONS_EVICTED_NOTIFICATION_ID = "index_collections_evicted".hashCode()
// Shared so a stale-bond notification replaces an earlier pairing-issue one for the same reset.
internal val PAIRING_ISSUE_NOTIFICATION_ID = "index_pairing_issue".hashCode()

// Fixed id so each copy replaces the previous confirmation rather than stacking.
internal const val COPIED_TO_CLIPBOARD_NOTIFICATION_ID = 7
private val COPIED_TO_CLIPBOARD_NOTIFICATION_TIMEOUT = 30.seconds

expect class PlatformIndexNotificationManager{
    fun notify(notification: GenericNotification)
    fun cancel(notificationId: Int)
}

class IndexNotificationManager(
    private val recordingRepo: RecordingRepository,
    private val ringTransferRepo: RingTransferRepository,
    private val conversationMessageDao: ConversationMessageDao,
    private val platformIndexNotificationManager: PlatformIndexNotificationManager,
    private val prefs: Preferences,
    private val providers: IntegrationProviderRepository,
    private val trace: RingTraceSession,
    private val platform: Platform,
    private val localTranscription: LocalTranscriptionService?,
    private val legacyDestinations: LegacyDestinations,
) {
    companion object {
        private val logger = Logger.withTag("IndexNotificationManager")
        internal const val DEEP_LINK_URI = "pebble://navbar/index"
        /** The Watches tab, where a ring is removed and paired. */
        internal const val WATCHES_DEEP_LINK_URI = "pebble://show-watches"
        private const val FAQ_URL = "https://help.repebble.com/en/articles/15900461-index-01-faq-and-tips"
        internal const val RESET_URL = "https://help.repebble.com/en/articles/15724430-hard-resets-how-to-fix-most-problems-on-index-01"
        private val BUG_REPORT_DEBOUNCE = 1.minutes
        private val PAIRING_ISSUE_DEBOUNCE = 30.minutes
        private val STALE_BOND_CHECK_HOLD = 5.seconds
        private val SPEECH_MODEL_PROMPT_DEBOUNCE = 5.minutes
        private val LEGACY_DESTINATION_DEBOUNCE = 24.hours
        private val ACTION_NOTIFICATION_TIMEOUT = 5.minutes
    }
    private val mapMutex = Mutex() // Guards the three mutable maps below
    private val inflightNotificationJobs = mutableMapOf<Long, Job?>()
    private val inflightNotifications = mutableMapOf<Long, InflightIndexNotification>()
    private var lastBugReportPrompt: Instant? = null
    private val pairingIssueMutex = Mutex()
    private val pairingIssueDebounce = PairingIssueDebounce(PAIRING_ISSUE_DEBOUNCE)
    private var lastSpeechModelPrompt: Pair<SpeechModelPrompt, Instant>? = null
    private val transferToRecordingId = mutableMapOf<Long, Long?>()


    private suspend fun traceNotificationSent(recordingId: Long?, transferId: Long, stage: String) {
        trace.markEvent("notification_sent", TraceEventData.NotificationSent(
            recordingId = recordingId,
            transferId = transferId,
            stage = stage
        ))
    }

    private suspend fun makeInflightNotification(notifId: Int, transfer: RingTransfer, entry: RecordingEntryEntity?): InflightIndexNotification {
        val remoteTimestamp = transfer.transferInfo?.buttonPressed?.let { Instant.fromEpochMilliseconds(it) }
        val timestamp = IndexTimestamp(
            remoteTimestamp ?: transfer.createdAt,
            if (remoteTimestamp != null) IndexTimestamp.Source.RemoteDevice else IndexTimestamp.Source.LocalDevice
        )

        when (transfer.status) {
            RingTransferStatus.Started, RingTransferStatus.Saving -> {
                return InflightIndexNotification.Transferring(notifId, timestamp)
            }
            RingTransferStatus.Discarded -> {
                return InflightIndexNotification.Discarded(notifId, timestamp)
            }
            RingTransferStatus.Failed -> {
                return InflightIndexNotification.Error(notifId, timestamp, getString(Res.string.index_notif_transfer_failed))
            }
            else -> {} // Continue to process
        }

        when(entry?.status) {
            null -> {
                return InflightIndexNotification.Transferring(notifId, timestamp)
            }
            RecordingEntryStatus.pending -> {
                return InflightIndexNotification.Transcribing(notifId, timestamp)
            }
            RecordingEntryStatus.agent_processing -> {
                return InflightIndexNotification.AgentRunning(
                    notifId,
                    timestamp,
                    entry.transcription ?: "<No text>"
                )
            }
            RecordingEntryStatus.agent_error -> {
                return InflightIndexNotification.Error(notifId, timestamp, entry.error ?: getString(Res.string.index_notif_agent_error))
            }
            RecordingEntryStatus.transcription_error -> {
                return if (entry.errorType == RecordingEntryErrorType.no_speech) {
                    InflightIndexNotification.NoSpeech(notifId, timestamp)
                } else {
                    InflightIndexNotification.Error(notifId, timestamp, getString(Res.string.index_notif_transcribe_failed))
                }
            }
            RecordingEntryStatus.completed -> {} // Continue to process
        }

        val localRecording = transfer.recordingId?.let { recordingRepo.getRecording(it) } ?:
            return InflightIndexNotification.Transferring(notifId, timestamp)

        val messages = conversationMessageDao.getMessagesForRecording(localRecording.id).first()
        val lastMessageRole = conversationMessageDao.getLastMessageForRecording(localRecording.id).first()?.document?.role
        val actions = messages
            .filter { it.document.role == MessageRole.tool }
            .mapNotNull { it.document.semantic_result }
            .filterNot { it.isConfirmationRequest }
        val answer = messages.lastOrNull { it.document.isAnswer }?.document?.content?.takeIf { it.isNotBlank() }

        return when {
            (lastMessageRole ?: MessageRole.user) == MessageRole.assistant || actions.any { it !is SemanticResult.SupportingData } -> {
                val rxComplete = transfer.transferInfo?.transferCompleted
                val pressToRxLatency = if (remoteTimestamp != null && rxComplete != null) {
                    Instant.fromEpochMilliseconds(rxComplete) - remoteTimestamp
                } else {
                    null
                }

                if (actions.isEmpty() && answer == null) {
                    InflightIndexNotification.AgentRunning(
                        notifId,
                        timestamp,
                        entry.transcription ?: "<No text>"
                    )
                } else {
                    InflightIndexNotification.AgentComplete(
                        notifId,
                        timestamp,
                        localRecording.id,
                        entry.transcription ?: "<No text>",
                        pressToRxLatency,
                        actions,
                        prefs.noteShortcut.value,
                        answer,
                    )
                }

            }
            else -> {
                InflightIndexNotification.AgentRunning(
                    notifId,
                    timestamp,
                    entry.transcription ?: "<No text>"
                )
            }
        }
    }
    private fun buildNotifTimestamp(notification: InflightIndexNotification): String {
        return buildString {
            append("Pressed: Today at ")
            append(
                notification.pressedTimestamp.timestamp.toLocalDateTime(TimeZone.currentSystemDefault()).format(
                    LocalDateTime.Format {
                        amPmHour()
                        char(':')
                        minute()
                        char(':')
                        second()
                        char(' ')
                        amPmMarker("AM", "PM")
                    }
                )
            )
            if (prefs.debugDetailsEnabled.value) {
                append(" (${notification.pressedTimestamp.source})")
            }
        }
    }
    private suspend fun nextNotificationId() = mapMutex.withLock {
        (inflightNotifications.values.maxByOrNull { it.id }?.id?.plus(1) ?: (10 + 1))
    }
    @OptIn(FlowPreview::class)
    private suspend fun startNotificationJobFor(transfer: RingTransfer, scope: CoroutineScope) {
        if (mapMutex.withLock { inflightNotificationJobs.containsKey(transfer.id) }) {
            logger.d { "Notification job already exists for recording ${transfer.id}" }
            return
        }

        val id = transfer.id
        val job = scope.launch {
            platform.runWithBgTask("transfer_notif_${transfer.id}") {
                ringTransferRepo.getTransferWithFeedItemFlow(transfer.id).filterNotNull().flatMapLatest {
                    val conv = it.ringTransfer?.recordingId?.let {conversationMessageDao.getMessagesForRecording(it) } ?: flowOf(null)
                    combine(
                        flowOf(it),
                        conv
                    ) { transfer, _ ->
                        transfer
                    }
                }.mapNotNull { (transfer, rec) ->
                    transfer ?: return@mapNotNull null

                    val lastEntry = rec?.entry
                    rec?.id?.let {
                        mapMutex.withLock { transferToRecordingId[transfer.id] = it }
                    }
                    val notifId = mapMutex.withLock { inflightNotifications[id]?.id } ?: nextNotificationId()
                    val notif = makeInflightNotification(
                        notifId,
                        transfer,
                        lastEntry
                    )
                    if (!prefs.debugDetailsEnabled.value) {
                        // Mute non-final notifications when not in debug mode
                        when (notif) {
                            is InflightIndexNotification.Transferring -> return@mapNotNull null
                            is InflightIndexNotification.Transcribing -> return@mapNotNull null
                            is InflightIndexNotification.AgentRunning -> return@mapNotNull null
                            else -> {}
                        }
                    }
                    mapMutex.withLock { inflightNotifications[transfer.id] = notif }

                    notif
                }
                    .distinctUntilChanged()
                    .debounce(100)
                    .onEach { notification ->
                        logger.d { "(Job ID ${currentCoroutineContext()[Job]?.hashCode()?.toHexString()}) Handling notification for transfer ${transfer.id}: $notification" }
                        val notif = when (notification) {
                            is InflightIndexNotification.Discarded -> null
                            is InflightIndexNotification.Transferring -> {
                                GenericNotification(
                                    id = notification.id,
                                    title = "Transferring recording",
                                    inProgress = NotificationProgress.Indeterminate,
                                    localOnly = false,
                                    deepLink = DEEP_LINK_URI
                                )
                            }
                            is InflightIndexNotification.Transcribing -> {
                                GenericNotification(
                                    id = notification.id,
                                    title = "Transcribing",
                                    inProgress = NotificationProgress.Indeterminate,
                                    localOnly = true,
                                    deepLink = DEEP_LINK_URI
                                )
                            }
                            is InflightIndexNotification.AgentRunning -> {
                                val contextText = buildString {
                                    appendLine(notification.userText)
                                    appendLine()
                                    append(buildNotifTimestamp(notification))
                                }
                                GenericNotification(
                                    id = notification.id,
                                    title = "Assistant running",
                                    contentText = contextText,
                                    inProgress = NotificationProgress.Indeterminate,
                                    localOnly = true,
                                    deepLink = DEEP_LINK_URI
                                )
                            }
                            is InflightIndexNotification.AgentComplete -> {
                                val contentText = buildString {
                                    if (notification.pressToRXLatency != null && prefs.debugDetailsEnabled.value) {
                                        val latencyInSeconds = notification.pressToRXLatency
                                            .toString(DurationUnit.SECONDS, 1)
                                        appendLine("Press->RX: $latencyInSeconds")
                                    }
                                    if (notification.actionsTaken.isNotEmpty() || notification.answer != null) {
                                        if (prefs.debugDetailsEnabled.value) {
                                            val actionNames = notification.actionsTaken
                                                .map { it.actionText() }
                                                .joinToString(", ")
                                            appendLine("Actions taken: $actionNames")
                                            appendLine()
                                            appendLine(buildNotifTimestamp(notification))
                                        } else if (notification.answer != null) {
                                            appendLine(notification.answer)
                                        } else {
                                            when (val lastAction = notification.actionsTaken.lastOrNull()) {
                                                is SemanticResult.GenericFailure -> {
                                                    if (lastAction.userErrorMessage != null) {
                                                        appendLine(lastAction.userErrorMessage)
                                                    } else {
                                                        appendLine(getString(Res.string.index_notif_action_error))
                                                    }
                                                }
                                                is SemanticResult.TaskCreation if (lastAction.deadline != null) -> {
                                                    val dateTime = lastAction.deadline!!.toLocalDateTime(
                                                        TimeZone.currentSystemDefault()
                                                    )
                                                    val humanDate = UITimeUtil.humanDate(dateTime.date)
                                                    val humanTime = dateTime.time.format(UITimeUtil.timeFormat())

                                                    appendLine(getString(Res.string.index_notif_reminder_set, humanDate, humanTime))
                                                    appendLine()
                                                    appendLine(lastAction.title)
                                                }
                                                is SemanticResult.AlarmCreation -> {
                                                    val time = lastAction.fireTime
                                                    appendLine(getString(Res.string.index_notif_alarm_set, time.format(UITimeUtil.timeFormat())))
                                                }
                                                is SemanticResult.CalendarEventCreation -> {
                                                    val dateTime = lastAction.startTime.toLocalDateTime(
                                                        TimeZone.currentSystemDefault()
                                                    )
                                                    val humanDate = UITimeUtil.humanDate(dateTime.date)
                                                    val humanTime = dateTime.time.format(UITimeUtil.timeFormat())
                                                    appendLine(getString(Res.string.index_notif_calendar_added, humanDate, humanTime))
                                                    appendLine()
                                                    appendLine(lastAction.title)
                                                }
                                                is SemanticResult.TimerCreation -> {
                                                    val requested = lastAction.requestedDuration
                                                    val time = lastAction.fireTime.toLocalDateTime(TimeZone.currentSystemDefault())
                                                    if (requested != null) {
                                                        appendLine(getString(Res.string.index_notif_timer_set, requested.toString(), time.time.format(UITimeUtil.timeFormat())))
                                                    } else {
                                                        appendLine(getString(Res.string.index_notif_timer_set_no_duration, time.time.format(UITimeUtil.timeFormat())))
                                                    }
                                                }
                                                is SemanticResult.MessageSent -> {
                                                    appendLine(lastAction.text)
                                                }
                                                else -> {
                                                    appendLine(notification.userText)
                                                }
                                            }
                                        }
                                    }
                                }.trim()
                                GenericNotification(
                                    id = notification.id,
                                    title = when {
                                        prefs.debugDetailsEnabled.value -> notification.userText
                                        notification.answer != null -> getString(Res.string.index_notif_answered)
                                        else -> notification.actionsTaken.lastOrNull()?.actionText()
                                            ?: getString(Res.string.index_notif_assistant_complete)
                                    },
                                    contentText = contentText,
                                    inProgress = null,
                                    localOnly = false,
                                    deepLink = RingRoutes.recordingDeepLink(notification.recordingId),
                                    channel = IndexNotificationChannel.IndexAction,
                                    timeoutAfter = if (prefs.autoDismissActionNotifications.value) {
                                        ACTION_NOTIFICATION_TIMEOUT
                                    } else {
                                        null
                                    },
                                    actions = listOf(
                                        notification.shortcutAction.let { action ->
                                            when (action) {
                                                NoteShortcutType.SendToMe -> NotificationAction(
                                                    getString(Res.string.index_notif_email_to_me),
                                                    "pebblecore://index-link/send-to-me?recordingId=${notification.recordingId}"
                                                )
                                                is NoteShortcutType.SendToNoteProvider -> NotificationAction(
                                                    getString(Res.string.index_notif_send_to, providers.shortcutDestinationTitle(action).orEmpty()),
                                                    "pebblecore://index-link/send-to-note-provider?recordingId=${notification.recordingId}&provider=${action.providerId}"
                                                )
                                                is NoteShortcutType.SendToReminderProvider -> NotificationAction(
                                                    getString(Res.string.index_notif_send_to, providers.shortcutDestinationTitle(action).orEmpty()),
                                                    "pebblecore://index-link/send-to-reminder-provider?recordingId=${notification.recordingId}&provider=${action.providerId}"
                                                )
                                            }
                                        }
                                    )
                                )
                            }
                            is InflightIndexNotification.NoSpeech -> {
                                GenericNotification(
                                    id = notification.id,
                                    title = getString(Res.string.index_notif_no_audio_title),
                                    contentText = getString(Res.string.index_notif_no_audio_text),
                                    inProgress = null,
                                    localOnly = false,
                                    deepLink = DEEP_LINK_URI
                                )
                            }
                            is InflightIndexNotification.Error -> {
                                GenericNotification(
                                    id = notification.id,
                                    title = getString(UtilRes.string.error),
                                    contentText = notification.message,
                                    inProgress = null,
                                    localOnly = false,
                                    deepLink = DEEP_LINK_URI
                                )
                            }
                        }
                        if (notif != null) {
                            platformIndexNotificationManager.notify(notif)
                            traceNotificationSent(
                                transfer.recordingId,
                                transfer.id,
                                when (notification) {
                                    is InflightIndexNotification.Transferring -> "transferring"
                                    is InflightIndexNotification.Transcribing -> "transcribing"
                                    is InflightIndexNotification.AgentRunning -> "agent_running"
                                    is InflightIndexNotification.AgentComplete -> "agent_complete"
                                    is InflightIndexNotification.NoSpeech -> "no_speech"
                                    is InflightIndexNotification.Error -> "error"
                                    is InflightIndexNotification.Discarded -> "dismissed_discarded"
                                }
                            )
                        } else {
                            mapMutex.withLock { inflightNotifications[transfer.id]?.id }?.let { platformIndexNotificationManager.cancel(it) }
                        }

                        if (
                            notification is InflightIndexNotification.AgentComplete ||
                            notification is InflightIndexNotification.NoSpeech ||
                            notification is InflightIndexNotification.Error ||
                            notification is InflightIndexNotification.Discarded
                        ) {
                            mapMutex.withLock { inflightNotificationJobs.remove(id) }?.cancel("Notification complete")
                        }
                    }.onCompletion {
                        val recordingId = mapMutex.withLock {
                            inflightNotificationJobs.remove(id)
                            transferToRecordingId[transfer.id]
                        }
                        val recordingIdTxt = recordingId?.let {
                            "recording $it"
                        } ?: "transfer $id"
                        if (it is CancellationException) {
                            logger.w { "Notification job for $recordingIdTxt cancelled: ${it.message}" }
                        } else {
                            logger.d { "Notification job for $recordingIdTxt completed" }
                        }
                    }.collect()
            }
        }
        mapMutex.withLock { inflightNotificationJobs[id] = job }
    }

    suspend fun sendBugReportPrompt(
        title: String,
        content: String,
        context: String? = null,
        reportText: String? = null
    ) {
        val now = Clock.System.now()
        lastBugReportPrompt?.let { last ->
            if (now - last < BUG_REPORT_DEBOUNCE) {
                logger.d { "Skipping bug report prompt notification; last sent at $lastBugReportPrompt" }
                return
            }
        }
        lastBugReportPrompt = now
        val notif = GenericNotification(
            id = nextNotificationId(),
            title = title,
            contentText = content,
            inProgress = null,
            localOnly = false,
            deepLink = buildString {
                append("pebblecore://deep-link/bug-report?pebble=false")
                context?.let {
                    append("&context=${BugReportContext.encodeBugReportContext(context)}")
                }
                reportText?.let {
                    append("&text=${reportText.encodeURLParameter()}")
                }
            },
            channel = IndexNotificationChannel.Problem
        )
        platformIndexNotificationManager.notify(notif)
    }


    @OptIn(FlowPreview::class)
    suspend fun startNotificationProcessingJob(scope: CoroutineScope) {
        localTranscription?.let { scope.launch { processSpeechModelPrompts(it) } }
        val lastTimestamp = MutableStateFlow(ringTransferRepo.getMostRecentTransfer()?.createdAt ?: Instant.DISTANT_PAST)

        lastTimestamp.flatMapLatest {
            ringTransferRepo.getTransfersAfterFlow(it)
        }.debounce(100).collect { transfers ->
            transfers.filter { it.status != RingTransferStatus.Discarded }
                .forEach { startNotificationJobFor(it, scope) }
            lastTimestamp.value = transfers
                .maxByOrNull { it.createdAt }
                ?.createdAt
                ?: lastTimestamp.value
        }
    }

    suspend fun processRingSyncTransferNotifications(events: Flow<RingEvent>) = coroutineScope {
        launch { processFirmwareUpdateNotifications(events) }
        launch { processCollectionsEvictedNotifications(events) }
        launch { processPairingIssueNotifications(events) }
        launch { cancelPairingIssueOnRepair() }
    }

    // The processing queue retries a recording while its model is missing, so the same prompt
    // arrives repeatedly; a changed prompt (e.g. download started) gets through immediately.
    private suspend fun processSpeechModelPrompts(service: LocalTranscriptionService) {
        service.modelPrompts.collect { prompt ->
            val now = Clock.System.now()
            lastSpeechModelPrompt?.let { (last, at) ->
                if (last == prompt && now - at < SPEECH_MODEL_PROMPT_DEBOUNCE) return@collect
            }
            lastSpeechModelPrompt = prompt to now
            platformIndexNotificationManager.notify(speechModelPromptNotification(prompt))
        }
    }

    // Runs for the whole process, not just while the ring service is up: legacy destinations
    // are also reached from shares, shortcuts and typed notes.
    // The settings badge carries the reminder between uses, so one nag a day per provider.
    suspend fun notifyLegacyDestinationUse() {
        val lastPrompt = mutableMapOf<String, Instant>()
        legacyDestinations.legacyUse.collect { provider ->
            val now = Clock.System.now()
            val last = lastPrompt[provider.id]
            if (last != null && now - last < LEGACY_DESTINATION_DEBOUNCE) return@collect
            lastPrompt[provider.id] = now
            platformIndexNotificationManager.notify(legacyDestinationNotification(provider))
        }
    }

    // One collector for both events so they are posted in the order they happened; they share
    // a notification id.
    private suspend fun processPairingIssueNotifications(events: Flow<RingEvent>) {
        pairingNotificationEvents(events, STALE_BOND_CHECK_HOLD).collect { event ->
            pairingIssueMutex.withLock {
                when (event) {
                    is RingEvent.StaleBondRemoved -> {
                        logger.i { "Posting stale bond removed notification for ${event.ringId} (ringWasReset=${event.ringWasReset})" }
                        pairingIssueDebounce.onStaleBondRemoved(Clock.System.now())
                        platformIndexNotificationManager.notify(staleBondRemovedNotification(event.ringWasReset))
                    }
                    is RingEvent.BluetoothPeerPairingIssue -> {
                        val notification = pairingIssueNotification(event, pairingIssueDebounce, Clock.System.now())
                        if (notification == null) {
                            logger.d { "Skipping pairing issue notification for ${event.ringId} (reason=${event.reason}); last sent at ${pairingIssueDebounce.lastPosted}" }
                            return@withLock
                        }
                        logger.i { "Posting pairing issue notification for ${event.ringId} (staleBondRemovalFailed=${event.staleBondRemovalFailed})" }
                        platformIndexNotificationManager.notify(
                            GenericNotification(
                                id = PAIRING_ISSUE_NOTIFICATION_ID,
                                title = getString(Res.string.index_notif_pairing_title),
                                contentText = getString(Res.string.index_notif_pairing_text),
                                inProgress = null,
                                localOnly = false,
                                deepLink = RESET_URL,
                                channel = IndexNotificationChannel.Problem
                            )
                        )
                    }
                    is RingEvent.PairingRestored -> {
                        logger.i { "Pairing with ${event.ringId} works again; cancelling pairing issue notification" }
                        pairingIssueDebounce.onRingPaired()
                        platformIndexNotificationManager.cancel(PAIRING_ISSUE_NOTIFICATION_ID)
                    }
                    else -> {}
                }
            }
        }
    }

    private suspend fun cancelPairingIssueOnRepair() {
        prefs.ringPaired
            .map { it != null }
            .distinctUntilChanged()
            .drop(1)
            .filter { it }
            .collect {
                pairingIssueMutex.withLock {
                    logger.i { "Ring paired again; cancelling pairing issue notification" }
                    pairingIssueDebounce.onRingPaired()
                    platformIndexNotificationManager.cancel(PAIRING_ISSUE_NOTIFICATION_ID)
                }
            }
    }

    private suspend fun processCollectionsEvictedNotifications(events: Flow<RingEvent>) {
        events.filterIsInstance<RingEvent.CollectionsEvicted>()
            .collect {
                platformIndexNotificationManager.notify(
                    GenericNotification(
                        id = COLLECTIONS_EVICTED_NOTIFICATION_ID,
                        title = getString(Res.string.index_notif_evicted_title),
                        contentText = getString(Res.string.index_notif_evicted_text),
                        deepLink = FAQ_URL
                    )
                )
            }
    }

    private suspend fun processFirmwareUpdateNotifications(events: Flow<RingEvent>) {
        var inProgressUpdate: GenericNotification? = null
        events.filterIsInstance<RingEvent.FirmwareUpdate>()
            .collect {
                when (it) {
                    is RingEvent.FirmwareUpdate.Started -> {
                        val notifId = nextNotificationId()
                        if (it.isFailsafe) {
                            val notif = GenericNotification(
                                id = notifId,
                                title = getString(Res.string.index_notif_recovering_title),
                                contentText = getString(Res.string.index_notif_recovering_text),
                                inProgress = NotificationProgress.Indeterminate,
                                localOnly = true
                            )
                            inProgressUpdate = notif
                            platformIndexNotificationManager.notify(notif)
                        }
                    }
                    is RingEvent.FirmwareUpdate.Success, is RingEvent.FirmwareUpdate.Failed -> {
                        inProgressUpdate?.let { notif -> platformIndexNotificationManager.cancel(notif.id) }
                        inProgressUpdate = null
                    }
                    is RingEvent.FirmwareUpdate.NotStarted -> {
                        logger.d { "Firmware update to ${it.newVersion} did not start, dropping update notification" }
                        inProgressUpdate?.let { notif -> platformIndexNotificationManager.cancel(notif.id) }
                        inProgressUpdate = null
                    }
                }
            }
    }
}

/**
 * Leading-edge debounce for the shared pairing issue notification: the ring scans continuously,
 * so a lost pairing can be reported repeatedly. The stale-bond notification, and a classified one
 * (raised once per change of cause), take the slot of any earlier post, and a failed stale-bond
 * removal always gets through.
 */
internal class PairingIssueDebounce(private val window: Duration) {
    var lastPosted: Instant? = null
        private set

    fun onPairingIssue(now: Instant, staleBondRemovalFailed: Boolean): Boolean {
        val last = lastPosted
        if (!staleBondRemovalFailed && last != null && now - last < window) return false
        lastPosted = now
        return true
    }

    fun onStaleBondRemoved(now: Instant) {
        lastPosted = now
    }

    fun onRingPaired() {
        lastPosted = null
    }
}

/**
 * Pairing issue and stale-bond events, in order. A pairing issue raised while a stale-bond removal
 * may still follow is held for [hold] and dropped if any later event arrives first.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun pairingNotificationEvents(events: Flow<RingEvent>, hold: Duration): Flow<RingEvent> =
    events
        .filter {
            it is RingEvent.BluetoothPeerPairingIssue || it is RingEvent.StaleBondRemoved || it is RingEvent.PairingRestored
        }
        .transformLatest { event ->
            if (event is RingEvent.BluetoothPeerPairingIssue && event.awaitingStaleBondCheck) delay(hold)
            emit(event)
        }

internal fun staleBondRemovedNotification(ringWasReset: Boolean): GenericNotification = GenericNotification(
    id = PAIRING_ISSUE_NOTIFICATION_ID,
    title = if (ringWasReset) "Index 01 was reset" else "Index 01 paired elsewhere",
    contentText = if (ringWasReset) {
        "Your Index 01 was reset. Open the app to pair it again."
    } else {
        "Your Index 01 is now paired to another phone."
    },
    deepLink = IndexNotificationManager.DEEP_LINK_URI,
)

/**
 * The notification for a pairing issue, or null to skip it. A classified issue (iOS) is raised once per change of
 * cause, so it is always posted. An unclassified one (Android) is debounced.
 */
internal fun pairingIssueNotification(
    event: RingEvent.BluetoothPeerPairingIssue,
    debounce: PairingIssueDebounce,
    now: Instant,
): GenericNotification? {
    event.reason?.let { reason ->
        debounce.onStaleBondRemoved(now)
        return brokenPairingNotification(reason, event.phoneMayHoldOldBond)
    }
    if (!debounce.onPairingIssue(now, event.staleBondRemovalFailed)) return null
    return GenericNotification(
        id = PAIRING_ISSUE_NOTIFICATION_ID,
        title = "Index 01 Pairing Issue",
        contentText = "Your Index 01 requires re-pairing to function correctly. Tap for info.",
        inProgress = null,
        localOnly = false,
        deepLink = IndexNotificationManager.RESET_URL
    )
}

/** For a pairing [BrokenRingPairingDetector] found broken (iOS, so the wording names the iPhone). */
internal fun brokenPairingNotification(reason: StaleBondReason, phoneMayHoldOldBond: Boolean): GenericNotification =
    when (reason) {
        StaleBondReason.RingReset -> GenericNotification(
            id = PAIRING_ISSUE_NOTIFICATION_ID,
            title = "Index 01 was reset",
            contentText = if (phoneMayHoldOldBond) {
                "Your Index 01 was reset. Forget it in your iPhone's Bluetooth settings, then pair it again in the app."
            } else {
                "Your Index 01 was reset. Pair it again in the app."
            },
            deepLink = IndexNotificationManager.WATCHES_DEEP_LINK_URI,
        )
        StaleBondReason.PairedElsewhere -> GenericNotification(
            id = PAIRING_ISSUE_NOTIFICATION_ID,
            title = "Index 01 paired elsewhere",
            contentText = "Your Index 01 is paired with another device. Reset it to use it with this iPhone.",
            deepLink = IndexNotificationManager.RESET_URL,
        )
        StaleBondReason.PhoneLostPairing -> GenericNotification(
            id = PAIRING_ISSUE_NOTIFICATION_ID,
            title = "Index 01 pairing lost",
            contentText = "Your iPhone no longer has the pairing for Index 01. Reset the ring, then pair it again in the app.",
            deepLink = IndexNotificationManager.RESET_URL,
        )
    }

internal suspend fun legacyDestinationNotification(provider: IntegrationProvider): GenericNotification = GenericNotification(
    id = LEGACY_DESTINATION_NOTIFICATION_ID,
    title = getString(Res.string.index_notif_legacy_title, provider.title),
    contentText = getString(Res.string.index_notif_legacy_text, provider.title),
    deepLink = RingRoutes.SETTINGS_DEEP_LINK,
)

internal suspend fun speechModelPromptNotification(prompt: SpeechModelPrompt): GenericNotification = when (prompt) {
    is SpeechModelPrompt.DownloadRequired -> GenericNotification(
        id = SPEECH_MODEL_PROMPT_NOTIFICATION_ID,
        title = getString(Res.string.index_notif_speech_model_required_title),
        contentText = getString(Res.string.index_notif_speech_model_required_text),
        deepLink = CommonRoutes.SPEECH_MODEL_DOWNLOAD_DEEP_LINK,
    )
    is SpeechModelPrompt.DownloadPending -> GenericNotification(
        id = SPEECH_MODEL_PROMPT_NOTIFICATION_ID,
        title = getString(Res.string.index_notif_speech_model_pending_title),
        contentText = getString(Res.string.index_notif_speech_model_pending_text),
        deepLink = CommonRoutes.SPEECH_MODEL_DOWNLOAD_DEEP_LINK,
    )
}

/** Confirms that a recording's transcript was put on the clipboard. */
internal fun copiedToClipboardNotification(transcription: String) = GenericNotification(
    id = COPIED_TO_CLIPBOARD_NOTIFICATION_ID,
    title = "Index 01: transcription copied",
    contentText = transcription,
    channel = IndexNotificationChannel.IndexAction,
    timeoutAfter = COPIED_TO_CLIPBOARD_NOTIFICATION_TIMEOUT,
)
