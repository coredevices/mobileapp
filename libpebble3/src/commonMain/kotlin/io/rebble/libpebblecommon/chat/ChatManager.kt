package io.rebble.libpebblecommon.chat

import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import io.rebble.libpebblecommon.LibPebbleAnalytics
import io.rebble.libpebblecommon.LibPebbleConfigFlow
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.database.dao.ChatContactRealDao
import io.rebble.libpebblecommon.database.dao.NotificationAppRealDao
import io.rebble.libpebblecommon.database.dao.TimelineNotificationRealDao
import io.rebble.libpebblecommon.database.entity.AppPrefsEntryDao
import io.rebble.libpebblecommon.database.entity.ChatContact
import io.rebble.libpebblecommon.database.entity.ChatRepliesEntry
import io.rebble.libpebblecommon.database.entity.ChatRepliesEntryDao
import io.rebble.libpebblecommon.database.entity.buildTimelineNotification
import io.rebble.libpebblecommon.database.entity.setChatContacts
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemLayout
import io.rebble.libpebblecommon.services.blobdb.TimelineActionResult
import io.rebble.libpebblecommon.structmapper.SUInt
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.DataBuffer
import io.rebble.libpebblecommon.util.Endian
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal const val CHAT_FAVOURITES_SEEDED_KEY = "chat_favourites_seeded"

internal class ChatManager(
    private val contactDao: ChatContactRealDao,
    private val repliesDao: ChatRepliesEntryDao,
    private val appPrefsDao: AppPrefsEntryDao,
    private val notificationAppDao: NotificationAppRealDao,
    private val timelineNotificationDao: TimelineNotificationRealDao,
    private val platform: ChatPlatform,
    private val config: LibPebbleConfigFlow,
    private val strings: LibPebbleStringsFlow,
    private val settings: Settings,
    private val scope: LibPebbleCoroutineScope,
    private val analytics: LibPebbleAnalytics,
) : Chat {
    private val logger = Logger.withTag("ChatManager")
    private val favouritesLock = Mutex()
    private val replyLock = Mutex()

    private class PendingReply(val recipients: Deferred<List<String>?>, val name: String)

    /** ANCS notification id to who its reply goes to, between the watch's two reply steps. */
    private val pendingReplies = LinkedHashMap<Uuid, PendingReply>()

    override val chatAvailability: StateFlow<ChatAvailability> = platform.availability
    override val chatFavourites: Flow<List<ChatContact>> = contactDao.getAllFlow()

    fun init() {
        if (!chatSupported()) return
        scope.launch {
            contactDao.getAllFlow().map { contacts -> contacts.map { it.id } }.distinctUntilChanged().collect {
                appPrefsDao.setChatContacts(it)
            }
        }
        scope.launch {
            // The watch creates the Messages prefs record itself, without our Reply action.
            val messagesPrefsExist = notificationAppDao.getEntryFlow(ChatRepliesEntry.MESSAGES_APP_ID)
                .map { it != null }.distinctUntilChanged()
            var prefsExisted: Boolean? = null
            combine(
                platform.availability,
                config.flow.map { it.notificationConfig.chatCannedResponses }.distinctUntilChanged(),
                messagesPrefsExist,
            ) { availability, replies, prefsExist -> Triple(availability, replies, prefsExist) }.collect { (availability, replies, prefsExist) ->
                val wanted = if (availability == ChatAvailability.Ready) ChatRepliesEntry(ChatRepliesEntry.KEY, replies) else null
                val changed = repliesDao.getEntry(ChatRepliesEntry.KEY) != wanted
                if (changed) {
                    if (wanted != null) repliesDao.insertOrReplace(wanted) else repliesDao.markForDeletion(ChatRepliesEntry.KEY)
                }
                if (changed || (prefsExist && prefsExisted == false)) {
                    notificationAppDao.bumpRulesFingerprint(ChatRepliesEntry.MESSAGES_APP_ID)
                }
                prefsExisted = prefsExist
            }
        }
        scope.launch {
            config.flow.map { it.watchConfig.syncChatHistory }.distinctUntilChanged().drop(1).collect { resendMessagesPrefs() }
        }
        seedFromStarredContacts()
    }

    /** They only have the Open chat action for watches with chat history, while it's on. */
    private suspend fun resendMessagesPrefs() = notificationAppDao.bumpRulesFingerprint(ChatRepliesEntry.MESSAGES_APP_ID)

    /** A watch which got the Messages prefs before it had chat history needs them again. */
    suspend fun onWatchConnected(capabilities: Set<ProtocolCapsFlag>, previousCapabilities: Set<ProtocolCapsFlag>) {
        if (ProtocolCapsFlag.SupportsChatHistory in capabilities - previousCapabilities) resendMessagesPrefs()
    }

    fun handlePermissionsGranted() {
        if (!chatSupported()) return
        platform.refresh()
        seedFromStarredContacts()
    }

    /** Once, the first time the OS's starred contacts can be read. */
    private fun seedFromStarredContacts() {
        if (settings.getBoolean(CHAT_FAVOURITES_SEEDED_KEY, false)) return
        scope.launch {
            val starred = platform.starredContacts() ?: return@launch
            favouritesLock.withLock {
                if (contactDao.getAll().isEmpty()) {
                    contactDao.insertOrReplace(starred.mapIndexed { index, (name, number) ->
                        ChatContact(Uuid.random(), name, number, index)
                    })
                }
            }
            settings.putBoolean(CHAT_FAVOURITES_SEEDED_KEY, true)
        }
    }

    override fun addChatFavourite(name: String, number: String) {
        scope.launch {
            favouritesLock.withLock {
                val position = (contactDao.getAll().maxOfOrNull { it.position } ?: -1) + 1
                contactDao.insertOrReplace(ChatContact(Uuid.random(), name, number, position))
            }
        }
    }

    override fun removeChatFavourite(id: Uuid) {
        scope.launch { favouritesLock.withLock { contactDao.markForDeletion(id) } }
    }

    override fun reorderChatFavourites(ids: List<Uuid>) {
        scope.launch {
            favouritesLock.withLock {
                val byId = contactDao.getAll().associateBy { it.id }
                contactDao.insertOrReplace(ids.mapIndexedNotNull { index, id -> byId[id]?.copy(position = index) })
            }
        }
    }

    override suspend fun chatPhoneNumbers(contactLookupKey: String): List<ChatPhoneNumber> =
        platform.phoneNumbers(contactLookupKey)

    override suspend fun sendChatMessage(number: String, text: String): Boolean = send(number, text, SEND_SOURCE_API)

    private suspend fun send(number: String, text: String, source: String): Boolean {
        if (chatAvailability.value != ChatAvailability.Ready) return false
        val sent = platform.send(number, text)
        countSend(source, if (sent) "success" else "failed")
        return sent
    }

    private fun countSend(source: String, outcome: String) = analytics.incrementHeartbeatCounter("chat.send.$source.$outcome")

    override suspend fun testChatShortcut(): Boolean = platform.testShortcut()

    override fun takeChatShortcutTask(): ChatShortcutTask? = platform.takeShortcutTask()

    override fun reportChatShortcutResult(
        taskId: String,
        success: Boolean,
        shortcutVersion: Int,
        conversations: List<String>,
        messages: List<String>,
    ) = platform.reportShortcutResult(taskId, ShortcutResult(success, shortcutVersion, conversations, messages))

    /** A reply picked in the watch's Chat app: Title is the text, Sender the number. */
    suspend fun sendFromWatch(attributes: List<TimelineItem.Attribute>): TimelineActionResult {
        val text = attributes.text(TimelineAttribute.Title)
        val number = attributes.text(TimelineAttribute.Sender)
        if (text.isNullOrEmpty() || number.isNullOrEmpty()) {
            logger.w { "Chat send from watch without text or number" }
            return failed(strings.value.resultFailed)
        }
        val name = contactDao.getAll().firstOrNull { it.number == number }?.name ?: number
        return sendForWatch(text, name, { icon, title -> TimelineActionResult(success = true, icon = icon, title = title) }) {
            send(number, text, SEND_SOURCE_WATCH)
        }
    }

    /**
     * The watch shows "Failed" if it gets no answer within about 6 seconds, so a send still going
     * then answers "Sending…" and reports how it went in a watch notification.
     */
    private suspend fun sendForWatch(
        text: String,
        recipientName: String,
        success: (TimelineIcon, String) -> TimelineActionResult,
        sendMessage: suspend () -> Boolean,
    ): TimelineActionResult {
        val send = scope.async { sendMessage() }
        return when (withTimeoutOrNull(WATCH_ANSWER_WAIT) { send.await() }) {
            true -> success(TimelineIcon.ResultSent, strings.value.resultSent)
            false -> failed(if (chatAvailability.value != ChatAvailability.Ready) strings.value.chatNotSetUp else strings.value.resultFailed)
            null -> {
                scope.launch { notifyLateResult(send.await(), recipientName, text) }
                success(TimelineIcon.GenericSms, strings.value.chatSending)
            }
        }
    }

    private suspend fun notifyLateResult(sent: Boolean, recipientName: String, text: String) {
        timelineNotificationDao.insertOrReplace(buildTimelineNotification(Uuid.NIL, Clock.System.now()) {
            layout = TimelineItemLayout.GenericNotification
            if (sent) flags { silent() }
            attributes {
                title { if (sent) strings.value.chatMessageSent else strings.value.chatMessageNotSent }
                subtitle { recipientName }
                body { text }
                tinyIcon { if (sent) TimelineIcon.ResultSent else TimelineIcon.ResultFailed }
            }
        })
    }

    /**
     * Reply on a Messages notification (iOS). Finding its conversation reads Messages through the
     * shortcut, which takes longer than the watch waits, so it runs while the user picks a reply.
     */
    suspend fun startMessagesReply(itemId: Uuid, attributes: List<TimelineItem.Attribute>): TimelineActionResult {
        if (chatAvailability.value != ChatAvailability.Ready) return failed(strings.value.chatNotSetUp)
        val sender = attributes.text(TimelineAttribute.Sender) ?: attributes.text(TimelineAttribute.Title)
        // A group message's notification has the group's name as its subtitle.
        val group = attributes.text(TimelineAttribute.Subtitle)?.takeIf { it.isNotEmpty() }
        val body = attributes.text(TimelineAttribute.Body)
        val notifiedAt = attributes.timestamp()
        if (sender == null || notifiedAt == null) {
            logger.w { "Can't reply to Messages notification (sender=${sender != null}, time=${notifiedAt != null})" }
            return failed(strings.value.chatCantReply)
        }
        val recipients = scope.async { replyRecipients(sender, group, body, notifiedAt) }
        replyLock.withLock {
            pendingReplies[itemId] = PendingReply(recipients, group ?: sender)
            while (pendingReplies.size > MAX_PENDING_REPLIES) pendingReplies.remove(pendingReplies.keys.first())
        }
        return TimelineActionResult.startReply
    }

    private suspend fun replyRecipients(sender: String, group: String?, body: String?, notifiedAt: Instant): List<String>? {
        val filter = MessagesReplyMatcher.bodyFilter(body)
        if (filter != null) {
            val read = platform.readMessages(filter) ?: return null
            // Otherwise an unfiltered read, in case the filter missed the message.
            match(sender, group, body, notifiedAt, read, filtered = true)?.let { return it }
        }
        // Nothing newer than the matcher accepts, so a few messages cover it however busy other conversations are.
        val read = platform.readMessages(
            before = notifiedAt + MessagesReplyMatcher.MAX_TIME_DIFFERENCE,
            limit = UNFILTERED_READ_LIMIT,
        ) ?: return null
        return match(sender, group, body, notifiedAt, read, filtered = false)
    }

    private fun match(sender: String, group: String?, body: String?, notifiedAt: Instant, read: ShortcutResult, filtered: Boolean): List<String>? {
        val recipients = MessagesReplyMatcher.replyRecipients(sender, group, body, notifiedAt, read.messages)
        analytics.incrementHeartbeatCounter(
            "chat.reply_match.${if (filtered) "filtered" else "fallback"}.${if (recipients != null) "hit" else "miss"}",
        )
        if (recipients == null) {
            logger.w {
                "No conversation for Messages reply (filtered=$filtered): " +
                    MessagesReplyMatcher.describeNoMatch(sender, group, body, notifiedAt, read.messages)
            }
        } else {
            logger.d { "Messages reply to ${recipients.size} recipients (group=${group != null})" }
        }
        return recipients
    }

    /** The reply picked for a Messages notification; null if [itemId] isn't one we started. */
    suspend fun sendMessagesReply(itemId: Uuid, attributes: List<TimelineItem.Attribute>): TimelineActionResult? {
        val reply = replyLock.withLock { pendingReplies.remove(itemId) } ?: return null
        val text = attributes.text(TimelineAttribute.Title)
        if (text.isNullOrEmpty()) return failed(strings.value.resultFailed)
        return sendForWatch(text, reply.name, TimelineActionResult::successDismissingAncs) {
            val recipients = reply.recipients.await() ?: run {
                countSend(SEND_SOURCE_REPLY, "no_recipients")
                return@sendForWatch false
            }
            send(recipients.joinToString(", "), text, SEND_SOURCE_REPLY)
        }
    }

    private fun failed(title: String) =
        TimelineActionResult(success = false, icon = TimelineIcon.ResultFailed, title = title)

    private fun List<TimelineItem.Attribute>.text(attribute: TimelineAttribute): String? =
        firstOrNull { it.attributeId.get() == attribute.id }
            ?.content?.get()?.asByteArray()?.decodeToString()?.trimEnd('\u0000')

    /** The notification's time, which the watch adds when an ANCS action is invoked. */
    private fun List<TimelineItem.Attribute>.timestamp(): Instant? =
        firstOrNull { it.attributeId.get() == TimelineAttribute.Timestamp.id }
            ?.content?.get()?.takeIf { it.size >= 4 }
            ?.let { bytes -> SUInt(StructMapper(), endianness = Endian.Little).apply { fromBytes(DataBuffer(bytes)) }.get() }
            ?.let { Instant.fromEpochSeconds(it.toLong()) }

    companion object {
        /** The item id the firmware's Send Text app sends replies on (`UUID_SEND_SMS`). */
        val SEND_SMS_ITEM_ID: Uuid = Uuid.parse("0f71aaba-5814-4b5c-96e2-c9828c9734cb")
        private const val MAX_PENDING_REPLIES = 5
        private val WATCH_ANSWER_WAIT = 4.seconds
        private const val UNFILTERED_READ_LIMIT = 10
        private const val SEND_SOURCE_WATCH = "watch"
        private const val SEND_SOURCE_REPLY = "reply"

        /** [sendChatMessage], which only Index uses. */
        private const val SEND_SOURCE_API = "api"
    }
}
