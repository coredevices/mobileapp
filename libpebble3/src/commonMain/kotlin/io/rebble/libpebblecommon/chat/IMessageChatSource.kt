package io.rebble.libpebblecommon.chat

import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatNetwork
import io.rebble.libpebblecommon.database.entity.ChatRepliesEntry
import io.rebble.libpebblecommon.database.entity.ChatThread
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transform
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal const val IMESSAGE_RECHECKED_KEY = "chat_imessage_rechecked"

/**
 * The iPhone's Messages chats, read through the Pebble Chat shortcut. A read returns the newest messages across all
 * chats, without ids, so a quiet chat only has what earlier reads found.
 */
internal class IMessageChatSource(
    private val platform: ChatPlatform,
    private val strings: LibPebbleStringsFlow,
    private val settings: Settings,
    private val clock: Clock,
) : ChatSource {
    private val logger = Logger.withTag("IMessageChatSource")
    private val notified = Channel<Unit>(Channel.CONFLATED)

    override val id = "imessage"
    override val availability: StateFlow<ChatAvailability> get() = platform.availability
    override val canReadOlder = false
    override val cooldown = READ_COOLDOWN

    override val changes: Flow<Unit>
        get() = merge(
            platform.availability.filter { it == ChatAvailability.Ready }.map { },
            notified.receiveAsFlow().transform {
                delay(NOTIFICATION_DELAY)
                emit(Unit)
                delay(READ_COOLDOWN)
            },
        )

    override fun notificationPosted(appId: String) {
        if (appId == ChatRepliesEntry.MESSAGES_APP_ID) notified.trySend(Unit)
    }

    private class Message(val line: MessagesReplyMatcher.Message, val chatKey: String, val second: Long)

    override suspend fun readChats(chatLimit: Int, messageLimit: Int): ChatRead {
        availability.value.problem()?.let { return ChatRead.Failed(it) }
        val page = readPage(before = null) ?: return ChatRead.Failed(ChatResult.Failed)
        return chatRead(listOf(page))
    }

    override suspend fun recheckOlder(): ChatRead.Success? {
        val now = clock.now()
        if (now - Instant.fromEpochMilliseconds(settings.getLong(IMESSAGE_RECHECKED_KEY, 0)) < RECHECK_PERIOD) return null
        val pages = mutableListOf<Page>()
        while (pages.size < RECHECK_PAGES) {
            val last = pages.lastOrNull()
            // The oldest second again, as the last page can have only some of it.
            val before = last?.oldest?.let { Instant.fromEpochSeconds(it + 1) }
            val page = readPage(before) ?: break
            if (page.oldest == null || page.oldest == last?.oldest) break
            pages += page
            if (!page.full) break
        }
        if (pages.isEmpty()) return null
        logger.d { "Rechecked ${pages.sumOf { it.messages.size }} messages" }
        settings.putLong(IMESSAGE_RECHECKED_KEY, now.toEpochMilliseconds())
        return chatRead(pages)
    }

    override fun cleared() = settings.remove(IMESSAGE_RECHECKED_KEY)

    /** [messages] are newest first. If it's [full], there can be more from the [oldest] second it reached. */
    private class Page(val messages: List<Message>, val oldest: Long?, val full: Boolean)

    /** Null if it failed. */
    private suspend fun readPage(before: Instant?): Page? {
        val lines = platform.readNewestMessages(READ_LIMIT, before)?.messages ?: return null
        val messages = MessagesReplyMatcher.parse(lines).mapNotNull { line ->
            Message(line, chatKey(line.conversation) ?: return@mapNotNull null, line.date?.epochSeconds ?: return@mapNotNull null)
        }
        logger.d { "Read ${lines.size} messages, ${messages.size} usable; ${describeAuthors(messages)}" }
        val oldest = messages.minOfOrNull { it.second }
        val full = lines.size >= READ_LIMIT
        return Page(messages.filter { !full || it.second != oldest }, oldest, full)
    }

    private fun chatRead(pages: List<Page>): ChatRead.Success {
        val oldest = pages.last().oldest ?: return ChatRead.Success(emptyList(), Instant.DISTANT_FUTURE)
        val chats = pages.flatMap { it.messages }
            .groupBy { it.chatKey }
            .map { (key, chatMessages) -> sourceChat(key, chatMessages.sortedByDescending { it.second }) }
        return ChatRead.Success(chats, completeSince = Instant.fromEpochSeconds(oldest) + 999.milliseconds)
    }

    /** [messages] are newest first. */
    private fun sourceChat(key: String, messages: List<Message>): SourceChat {
        val newest = messages.first().line
        val handle = MessagesReplyMatcher.oneToOneHandle(newest.conversation)
        val sourceMessages = sourceMessages(messages.asReversed(), handle)
        return SourceChat(
            key = key,
            network = NETWORK,
            title = newest.conversationName.ifBlank {
                handle ?: sourceMessages.mapNotNull { it.sender }.distinct().sorted().joinToString()
            },
            isGroup = handle == null,
            canSend = handle == null || canSendTo(handle),
            addresses = listOfNotNull(handle),
            messages = sourceMessages,
        )
    }

    /** Oldest first. Messages from the same second get distinct times and keys. */
    private fun sourceMessages(messages: List<Message>, handle: String?): List<SourceMessage> {
        val perSecond = mutableMapOf<Long, Int>()
        val perKey = mutableMapOf<String, Int>()
        fun <K> MutableMap<K, Int>.countOf(key: K) = (this[key] ?: 0).also { this[key] = it + 1 }
        return messages.map { message ->
            val outgoing = isOutgoing(message.line.author, handle)
            val key = "${message.second}:$outgoing:${message.line.body.hashCode()}"
            val repeat = perKey.countOf(key)
            SourceMessage(
                key = if (repeat == 0) key else "$key:$repeat",
                time = Instant.fromEpochSeconds(message.second) + perSecond.countOf(message.second).milliseconds,
                outgoing = outgoing,
                body = message.line.body.replace(ATTACHMENT_PLACEHOLDER, "").trim().ifEmpty { strings.value.chatAttachment },
                sender = message.line.author.takeIf { !outgoing && it.isNotBlank() },
            )
        }
    }

    /** Messages gives the user's own contact id as the author of what they sent, or perhaps their own number or email. */
    private fun isOutgoing(author: String, handle: String?): Boolean =
        CONTACT_ID.matches(author) ||
            (handle != null && MessagesReplyMatcher.isHandle(author) && addressKey(author) != addressKey(handle) &&
                !isSamePerson(addressKey(author), addressKey(handle)))

    private fun describeAuthors(messages: List<Message>): String {
        val authors = messages.map { it.line.author }
        val ids = authors.count(CONTACT_ID::matches)
        val handles = authors.count(MessagesReplyMatcher::isHandle)
        val blank = authors.count { it.isBlank() }
        return "authors: ids=$ids handles=$handles blank=$blank names=${authors.size - ids - handles - blank}"
    }

    private fun chatKey(conversation: String): String? =
        MessagesReplyMatcher.oneToOneHandle(conversation)?.let(::addressKey)
            ?: MessagesReplyMatcher.groupId(conversation)?.let { "group:$it" }

    override fun isSamePerson(key: String, other: String) = isWithoutCountryCode(key, other) || isWithoutCountryCode(other, key)

    /** Whether [local] could be how [full] is dialled within its country. */
    private fun isWithoutCountryCode(local: String, full: String): Boolean {
        if (!PHONE_KEY.matches(local) || !PHONE_KEY.matches(full) || local.startsWith('+')) return false
        val digits = local.trimStart('0')
        return digits.length >= MIN_LOCAL_DIGITS && full.endsWith(digits)
    }

    /** Not a name like "VODAFONE". */
    private fun canSendTo(handle: String) = '@' in handle || (handle.none { it.isLetter() } && handle.any { it.isDigit() })

    override suspend fun readOlderMessages(chat: ChatThread, oldest: ChatMessage?, limit: Int): List<SourceMessage> = emptyList()

    override suspend fun searchChats(query: String, limit: Int): List<SourceChat> = emptyList()

    override suspend fun send(chat: ChatThread, newest: ChatMessage?, text: String): Boolean {
        val recipients = if (chat.isGroup) groupMembers(chat, newest) else chat.addresses
        if (recipients.isNullOrEmpty()) {
            logger.w { "No recipients (group=${chat.isGroup})" }
            return false
        }
        return platform.send(recipients.joinToString(", "), text)
    }

    /** Read for each send, as members can change. */
    private suspend fun groupMembers(chat: ChatThread, newest: ChatMessage?): List<String>? {
        val time = newest?.timestamp?.instant ?: return null
        val read = platform.readMessages(before = Instant.fromEpochSeconds(time.epochSeconds + 1), limit = MEMBERS_READ_LIMIT)
        return MessagesReplyMatcher.parse(read?.messages.orEmpty())
            .firstOrNull { chatKey(it.conversation) == chat.sourceKey }
            ?.let { MessagesReplyMatcher.groupHandles(it.conversation, it.recipients) }
    }

    override fun chatWith(name: String, number: String) = SourceChat(
        key = addressKey(number),
        network = NETWORK,
        title = name,
        isGroup = false,
        canSend = canSendTo(number),
        addresses = listOf(number),
    )

    companion object {
        private val NETWORK = ChatNetwork(id = 2, title = "iMessage", icon = ChatNetwork.ICON_IMESSAGE)
        private val CONTACT_ID = Regex("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$")
        private const val ATTACHMENT_PLACEHOLDER = "\uFFFC"
        private val PHONE_KEY = Regex("^\\+?[0-9]+$")
        private const val MIN_LOCAL_DIGITS = 7
        private const val READ_LIMIT = 50
        private const val MEMBERS_READ_LIMIT = 10
        private const val RECHECK_PAGES = 10
        private val RECHECK_PERIOD = 1.days

        /** For Messages to index the message, and any others arriving with it. */
        private val NOTIFICATION_DELAY = 1.seconds
        private val READ_COOLDOWN = 10.seconds
    }
}
