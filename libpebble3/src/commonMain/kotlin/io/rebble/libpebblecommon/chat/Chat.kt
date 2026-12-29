package io.rebble.libpebblecommon.chat

import io.rebble.libpebblecommon.database.entity.ChatContact
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** Sending text messages to favourite contacts: from the watch's Chat app, and from the phone app. */
public interface Chat {
    public val chatAvailability: StateFlow<ChatAvailability>
    public val chatFavourites: Flow<List<ChatContact>>
    public fun addChatFavourite(name: String, number: String)
    public fun removeChatFavourite(id: Uuid)
    public fun reorderChatFavourites(ids: List<Uuid>)

    /** Android: the phone numbers of a contact from [io.rebble.libpebblecommon.connection.Contacts]. */
    public suspend fun chatPhoneNumbers(contactLookupKey: String): List<ChatPhoneNumber>

    public suspend fun sendChatMessage(number: String, text: String): Boolean

    /** iOS: runs the Pebble Chat shortcut end to end without sending anything. */
    public suspend fun testChatShortcut(): Boolean

    /** iOS: called by the shortcut (through an App Intent) to fetch the next task. */
    public fun takeChatShortcutTask(): ChatShortcutTask?

    /** iOS: called by the shortcut (through an App Intent) once a task is done; [conversations]/[messages] only for a read. */
    public fun reportChatShortcutResult(
        taskId: String,
        success: Boolean,
        shortcutVersion: Int,
        conversations: List<String>,
        messages: List<String>,
    )
}

public enum class ChatAvailability {
    /** iOS before 27. */
    Unsupported,

    /** Android: SMS permission not granted. */
    NeedsPermission,

    /** iOS: the shortcut hasn't passed a test. */
    NeedsShortcut,

    /** iOS: an older version of the shortcut is installed, which has to be deleted before installing the current one. */
    NeedsShortcutUpdate,
    Ready,
}

/** Why nothing can be read or sent; null when ready. */
internal fun ChatAvailability.problem(): ChatResult? = when (this) {
    ChatAvailability.Ready -> null
    ChatAvailability.Unsupported -> ChatResult.Unsupported
    ChatAvailability.NeedsPermission -> ChatResult.NeedsPermission
    ChatAvailability.NeedsShortcut, ChatAvailability.NeedsShortcutUpdate -> ChatResult.NeedsSetup
}

public data class ChatPhoneNumber(val number: String, val label: String?)

/**
 * A read finds the [conversationLimit] latest conversations active within [conversationWindow] (whole days), and
 * the [messageLimit] latest messages from before [messagesBefore] (if set) whose body contains [bodyFilter] (if set),
 * each with its conversation's recipients if [withRecipients].
 */
public data class ChatShortcutTask(
    val id: String,
    val op: String,
    val number: String,
    val text: String,
    val bodyFilter: String = "",
    val conversationWindow: Duration = 7.days,
    val conversationLimit: Int = 10,
    val messageLimit: Int = 50,
    val messagesBefore: Instant? = null,
    val withRecipients: Boolean = false,
) {
    public companion object {
        public const val OP_PING: String = "ping"
        public const val OP_SEND: String = "send"
        public const val OP_READ: String = "read"
    }
}

internal interface ChatPlatform {
    val availability: StateFlow<ChatAvailability>
    fun refresh() {}
    suspend fun send(number: String, text: String): Boolean
    suspend fun phoneNumbers(lookupKey: String): List<ChatPhoneNumber> = emptyList()

    /** (name, number) of the contacts the user starred in the OS, or null if they can't be read yet. */
    suspend fun starredContacts(): List<Pair<String, String>>? = emptyList()
    suspend fun testShortcut(): Boolean = false

    /**
     * Recent Messages messages with their conversations' recipients, where replying to Messages notifications is
     * supported. Only messages containing [bodyFilter], if set, and the [limit] latest before [before], if set.
     */
    suspend fun readMessages(bodyFilter: String = "", before: Instant? = null, limit: Int? = null): ShortcutResult? = null

    /**
     * iOS: the [limit] latest messages in any conversation, before [before] if set. Without recipients, which take much
     * longer to read.
     */
    suspend fun readNewestMessages(limit: Int, before: Instant? = null): ShortcutResult? = null
    fun takeShortcutTask(): ChatShortcutTask? = null
    fun reportShortcutResult(taskId: String, result: ShortcutResult) {}
}

/** Whether this phone can send at all (iOS 27+ for the Shortcuts actions); decides the capability and locker entry. */
internal expect fun chatSupported(): Boolean
