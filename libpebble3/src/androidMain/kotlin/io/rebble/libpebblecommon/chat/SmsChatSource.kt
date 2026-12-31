package io.rebble.libpebblecommon.chat

import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatNetwork
import io.rebble.libpebblecommon.database.entity.ChatPhoto
import io.rebble.libpebblecommon.database.entity.ChatThread
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/** The phone's SMS, MMS and (with Google Messages) RCS chats. */
internal class SmsChatSource(
    private val provider: SmsProvider,
    private val platform: ChatPlatform,
    private val strings: LibPebbleStringsFlow,
) : ChatSource {
    /** By chat key, so that sending a picture doesn't read all the contacts again. */
    private val pictureIds = ConcurrentHashMap<String, List<Long>>()

    override val id = ID
    override val availability: StateFlow<ChatAvailability> get() = platform.availability
    override val changes: Flow<Unit> get() = provider.changes

    override suspend fun readChats(chatLimit: Int, messageLimit: Int): ChatRead {
        if (!provider.canRead) return ChatRead.Failed(ChatResult.NeedsPermission)
        val threads = chatThreads()
        val unread = provider.unread()
        val names = Names()
        val chats = mutableListOf<SourceChat>()
        var completeSince = Instant.DISTANT_PAST
        for ((key, chatThreads) in threads) {
            if (chats.size == chatLimit) {
                completeSince = maxOf(chatThreads.first().date, chats.minOf { chat -> chat.messages.maxOf { it.time } })
                break
            }
            // One more, to know whether that's all.
            val messages = read(chatThreads, null, messageLimit + 1)
            if (messages.isEmpty()) continue
            chats += sourceChat(key, chatThreads, messages.take(messageLimit), names).copy(
                unread = chatThreads.sumOf { unread[it.id] ?: 0 },
                complete = messages.size <= messageLimit,
            )
        }
        return ChatRead.Success(chats, completeSince, threads.keys)
    }

    override suspend fun readOlderMessages(chat: ChatThread, oldest: ChatMessage?, limit: Int): List<SourceMessage> {
        val threads = chatThreads()[chat.sourceKey] ?: return emptyList()
        val names = Names()
        return read(threads, oldest?.timestamp?.instant, limit).map { it.toSource(names) }
    }

    override suspend fun searchChats(query: String, limit: Int): List<SourceChat> =
        provider.findContacts(query, limit).map { (name, number) -> chatWith(name, number) }.distinctBy { it.key }

    override suspend fun send(chat: ChatThread, newest: ChatMessage?, text: String): Boolean = platform.send(chat.addresses.single(), text)

    override fun chatWith(name: String, number: String) = SourceChat(
        key = key(number),
        network = NETWORK,
        title = name,
        isGroup = false,
        canSend = isPhoneNumber(number),
        addresses = listOf(number),
    )

    /** Newest first. One person can have several threads, for example with their number in different formats. */
    private suspend fun chatThreads(): Map<String, List<SmsThread>> =
        provider.threads().filter { it.recipients.isNotEmpty() }.sortedByDescending { it.date }
            .groupBy { thread -> thread.recipients.singleOrNull()?.let(::key) ?: "thread:${thread.id}" }

    private fun key(address: String): String =
        (if (isPhoneNumber(address)) provider.e164(address) else null) ?: addressKey(address)

    /** Not an email, or a name like "VODAFONE". */
    private fun isPhoneNumber(address: String) =
        '@' !in address && address.none { it.isLetter() } && address.any { it.isDigit() }

    private suspend fun sourceChat(key: String, threads: List<SmsThread>, messages: List<Message>, names: Names): SourceChat {
        val recipients = threads.first().recipients
        val members = members(key, recipients, messages)
        return SourceChat(
            key = key,
            network = NETWORK,
            title = members.addresses.map { names.of(it) }.sorted().joinToString(),
            isGroup = members.isGroup,
            canSend = !members.isGroup && isPhoneNumber(recipients.single()),
            addresses = recipients,
            avatarHash = pictures(findPictures(key, members, names)).ifEmpty { null }?.map { it.contentHashCode() }?.hashCode(),
            messages = messages.map { it.toSource(names) },
        )
    }

    private class Members(val isGroup: Boolean, val addresses: Collection<String>)

    private fun members(key: String, recipients: List<String>, messages: List<Message>): Members {
        // An RCS group's only recipient is an id for the group, which isn't in its messages.
        val others = if (recipients.isEmail()) messages.others() else emptyMap()
        val isRcsGroup = others.isNotEmpty() && key !in others
        return Members(recipients.size > 1 || isRcsGroup, if (isRcsGroup) others.values else recipients)
    }

    /** None for a group with only one: it'd look like a chat with that person. */
    private suspend fun findPictures(key: String, members: Members, names: Names): List<Long> =
        members.addresses.sortedBy(::key).mapNotNull { names.contact(it)?.pictureId }.distinct().take(MAX_PICTURES)
            .takeIf { !members.isGroup || it.size > 1 }.orEmpty()
            .also { pictureIds[key] = it }

    private suspend fun pictures(ids: List<Long>): List<ByteArray> {
        val pictures = provider.contactPictures(ids)
        return ids.mapNotNull { pictures[it] }
    }

    override suspend fun avatar(chat: ChatThread): List<ByteArray> {
        pictureIds[chat.sourceKey]?.let { return pictures(it) }
        val threads = chatThreads()[chat.sourceKey] ?: return emptyList()
        val messages = read(threads, null, ChatHistory.WATCH_MESSAGES)
        return pictures(findPictures(chat.sourceKey, members(chat.sourceKey, threads.first().recipients, messages), Names()))
    }

    override suspend fun photo(chat: ChatThread, photo: ChatPhoto): ByteArray? = provider.photo(photo.source)

    /** Or the id of an RCS group, which looks like one. */
    private fun List<String>.isEmail() = size == 1 && '@' in single()

    /** Everyone but the user in the messages' addresses, by key. */
    private fun List<Message>.others(): Map<String, String> {
        val own = (mapNotNull { message -> message.from.takeIf { message.outgoing } } + listOfNotNull(provider.ownNumber()))
            .map(::key).toSet()
        return flatMap { it.to + listOfNotNull(it.from) }.associateBy(::key) - own
    }

    private class Message(
        val key: String,
        val time: Instant,
        val outgoing: Boolean,
        val body: String,
        val from: String?,
        val to: List<String>,
        val photos: List<ChatPhoto> = emptyList(),
    )

    private suspend fun Message.toSource(names: Names) =
        SourceMessage(key, time, outgoing, body, sender = from?.takeIf { !outgoing }?.let { names.of(it) }, photos)

    /** Newest first. */
    private suspend fun read(threads: List<SmsThread>, until: Instant?, limit: Int): List<Message> {
        val ids = threads.map { it.id }
        val recipients = threads.first().recipients
        val sms = provider.sms(ids, until, limit).map {
            Message("sms:${it.id}", it.date, it.outgoing, it.body, it.address.takeIf { _ -> !it.outgoing }, emptyList())
        }
        val mms = provider.mms(ids, until, limit, withAddresses = recipients.size > 1 || recipients.isEmail()).map {
            // Tells apart messages from the same second, in the order they were stored.
            val time = it.date + (it.id % 1000).milliseconds
            Message("mms:${it.id}", time, it.outgoing, it.body(), it.from, it.to, it.parts.mapNotNull { part -> part.photo })
        }
        return (sms + mms).filter { until == null || it.time <= until }.sortedByDescending { it.time }.take(limit)
    }

    private fun MmsRow.body(): String {
        val content = parts.filter { it.contentType != "application/smil" }
        val text = content.filter { it.contentType == "text/plain" }.mapNotNull { it.text?.ifBlank { null } }
        val attachment = strings.value.chatAttachment.takeIf { content.any { it.contentType != "text/plain" && it.photo == null } }
        return (text + listOfNotNull(attachment)).joinToString("\n")
    }

    /** Android's own lookup doesn't find "(555) 123-4567" by "+15551234567". Reads the contacts once. */
    private inner class Names {
        private var contacts: Map<String, SmsContact>? = null

        suspend fun contact(address: String): SmsContact? {
            if (!isPhoneNumber(address)) return null
            val contacts = contacts ?: provider.contacts().associateBy { key(it.number) }.also { contacts = it }
            return contacts[key(address)]
        }

        suspend fun of(address: String): String = contact(address)?.name ?: address
    }

    companion object {
        const val ID = "sms"
        private const val MAX_PICTURES = 4
        private val NETWORK = ChatNetwork(id = 1, title = "SMS", icon = ChatNetwork.ICON_SMS)
    }
}
