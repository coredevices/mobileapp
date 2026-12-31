package io.rebble.libpebblecommon.chat

import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatNetwork
import io.rebble.libpebblecommon.database.entity.ChatPhoto
import io.rebble.libpebblecommon.database.entity.ChatThread
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration
import kotlin.time.Instant

/** Somewhere [ChatHistory] gets chats from and sends through. Its chats can be on several networks. */
internal interface ChatSource {
    /** Stored with its chats, so it can't change. */
    val id: String
    val availability: StateFlow<ChatAvailability>

    /** Emits when [readChats] should be called other than for a watch: it might return something new, or needs permission. */
    val changes: Flow<Unit>

    /** Whether [readOlderMessages] works. If not, older messages we have are kept even if there might be some missing after them. */
    val canReadOlder: Boolean get() = true

    /** Opening the watch's Chat app doesn't read again this soon after the last read. */
    val cooldown: Duration get() = Duration.ZERO

    /** iOS: a watch received a notification from [appId]. */
    fun notificationPosted(appId: String) {}

    /**
     * Reads further back than [readChats], for what it can't tell was deleted. Null if it's not needed, or was done
     * recently.
     */
    suspend fun recheckOlder(): ChatRead.Success? = null

    /** Everything read from it was deleted. */
    fun cleared() {}

    /** The [chatLimit] most recent chats, with up to [messageLimit] messages each. */
    suspend fun readChats(chatLimit: Int, messageLimit: Int): ChatRead

    /**
     * The [limit] newest messages in [chat] up to the time of [oldest], the oldest we have, or of all if that's null.
     * Ones we already have are ignored.
     */
    suspend fun readOlderMessages(chat: ChatThread, oldest: ChatMessage?, limit: Int): List<SourceMessage>

    /** Chats matching [query], and people who could be messaged, without messages. */
    suspend fun searchChats(query: String, limit: Int): List<SourceChat>

    /** [newest] is the newest message we have which the source knows. */
    suspend fun send(chat: ChatThread, newest: ChatMessage?, text: String): Boolean

    /** Image files of [chat]'s picture. A group can have several, which are shown together. */
    suspend fun avatar(chat: ChatThread): List<ByteArray> = emptyList()

    /** The image file of a photo from one of [chat]'s messages. */
    suspend fun photo(chat: ChatThread, photo: ChatPhoto): ByteArray? = null

    /** Whether two different chat keys are for the same person, as a number can be missing its country code. */
    fun isSamePerson(key: String, other: String): Boolean = false

    /** The chat with a favourite's phone number or email, which might not exist yet; null if this isn't the phone's own source. */
    fun chatWith(name: String, number: String): SourceChat? = null
}

/** A chat as its source has it. */
internal data class SourceChat(
    /** Identifies it within its source. */
    val key: String,
    /** Its id is unique across all sources. */
    val network: ChatNetwork,
    val title: String,
    val isGroup: Boolean,
    val canSend: Boolean,
    val addresses: List<String> = emptyList(),
    val unread: Int = 0,
    val avatarHash: Int? = null,
    /** The newest messages, with none missing since the oldest of them. */
    val messages: List<SourceMessage> = emptyList(),
    /** Whether [messages] is every message in the chat. */
    val complete: Boolean = false,
)

internal data class SourceMessage(
    val key: String,
    /** Distinct within a chat. */
    val time: Instant,
    val outgoing: Boolean,
    val body: String,
    val sender: String? = null,
    val photos: List<ChatPhoto> = emptyList(),
)

internal sealed interface ChatRead {
    /** Each chat once. [chats] has every chat of the source with a message after [completeSince]. */
    data class Success(
        val chats: List<SourceChat>,
        val completeSince: Instant,
        /** The keys of every chat the source has, if it knows: others were deleted. */
        val allKeys: Set<String>? = null,
    ) : ChatRead
    data class Failed(val result: ChatResult) : ChatRead
}

/** A [SourceChat.key] for a chat with one person, which ignores how their number or email is formatted. */
internal fun addressKey(address: String): String =
    if ('@' in address || address.any { it.isLetter() }) {
        address.trim().lowercase()
    } else {
        address.filter { it.isDigit() || it == '+' }.ifEmpty { address.trim() }
    }
