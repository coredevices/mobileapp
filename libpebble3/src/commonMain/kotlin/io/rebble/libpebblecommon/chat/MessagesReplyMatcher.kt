package io.rebble.libpebblecommon.chat

import io.ktor.http.decodeURLPart
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Finds the conversation a Messages notification came from, in the shortcut's `read` result
 * (format in make_pebble_chat.py), and returns the handles to reply to.
 */
internal object MessagesReplyMatcher {
    private const val SEP = '\u001f'
    private const val PERSON_SEP = '\u001e'
    private const val KIND_SEP = '\u001d'
    private val ADDRESSES = Regex("[?&]address(?:es)?=([^&]*)")

    // A one-to-one conversation's group id is the other person's handle; a group's is `chat…`.
    private val GROUP_ID = Regex("[?&]groupid=([^&]*)")
    private val PHONE = Regex("^\\+?[0-9 ().-]{5,}$")
    private val EMAIL = Regex("^[^\\s@,;]+@[^\\s@,;]+\\.[^\\s@,;]+$")

    private val MAX_TIME_DIFFERENCE = 2.minutes
    private const val BODY_FILTER_LENGTH = 40

    private data class Message(val conversation: String, val conversationName: String, val author: String, val body: String, val date: Instant?)

    private fun parse(messages: List<String>) = messages.mapNotNull { line ->
        val f = line.split(SEP)
        if (f.size < 7) null else Message(
            conversation = clean(f[1]),
            conversationName = f[2],
            author = f[3],
            body = f[5],
            date = runCatching { Instant.parse(f[6].trim()) }.getOrNull(),
        )
    }

    /** Why nothing matched, as counts only. */
    fun describeNoMatch(
        sender: String,
        group: String?,
        body: String?,
        notifiedAt: Instant,
        messages: List<String>,
        conversations: List<String>,
    ): String {
        val notificationBody = body?.let(::normalised).orEmpty()
        val parsed = parse(messages)
        val sameTime = parsed.filter { closeInTime(notifiedAt, it.date) }
        val sameBody = sameTime.filter { notificationBody.isNotEmpty() && bodiesMatch(notificationBody, normalised(it.body)) }
        val sameConversation = sameBody.filter { if (group == null) it.conversationName == sender else it.author == sender && it.conversationName == group }
        return "group=${group != null} messages=${messages.size} parsed=${parsed.size} dated=${parsed.count { it.date != null }} " +
            "sameTime=${sameTime.size} sameBody=${sameBody.size} " +
            "sameConversation=${sameConversation.size} conversations=${sameConversation.map { it.conversation }.distinct().size} " +
            "recipients=${sameConversation.map { recipients(it.conversation, group != null, conversations)?.size }}"
    }

    /**
     * The handles of the one conversation with a message matching the notification's [body], sent
     * close to [notifiedAt]: for a one-to-one conversation, named [sender]; for a group (the
     * notification's subtitle is [group]), named [group] with the message from [sender].
     */
    fun replyRecipients(
        sender: String,
        group: String?,
        body: String?,
        notifiedAt: Instant,
        messages: List<String>,
        conversations: List<String>,
    ): List<String>? {
        val notificationBody = body?.let(::normalised)?.takeIf { it.isNotEmpty() } ?: return null
        val conversation = parse(messages)
            .filter { closeInTime(notifiedAt, it.date) }
            .filter { bodiesMatch(notificationBody, normalised(it.body)) }
            .filter { if (group == null) it.conversationName == sender else it.author == sender && it.conversationName == group }
            .map { it.conversation }
            .distinct()
            .singleOrNull() ?: return null
        return recipients(conversation, group != null, conversations)
    }

    private fun recipients(key: String, group: Boolean, conversations: List<String>): List<String>? =
        if (group) groupHandles(key, conversations) else oneToOneHandle(key)?.let(::listOf)

    /** `sms://open?address(es)=<handle>|<guid>`: the handle when the conversation has exactly one other person. */
    internal fun oneToOneHandle(rawKey: String): String? {
        val key = clean(rawKey)
        val url = key.substringBefore('|')
        val guid = key.substringAfter('|', "")
        val addresses = ADDRESSES.find(url)?.groupValues?.get(1).orEmpty()
        if (addresses.isNotEmpty()) {
            return addresses.decodeURLPart().split(',').singleOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        }
        GROUP_ID.find(url)?.groupValues?.get(1)?.decodeURLPart()?.trim()?.let { id ->
            return id.takeIf(::isHandle)
        }
        return guid.substringAfter(";-;", "").trim().takeIf { it.isNotEmpty() }
    }

    /**
     * Everyone in a group conversation: its `addresses=` list, else one handle per person in its
     * conversation line's recipients (first phone number, else first email).
     */
    internal fun groupHandles(rawKey: String, conversations: List<String>): List<String>? {
        val key = clean(rawKey)
        if (oneToOneHandle(key) != null) return null
        ADDRESSES.find(key.substringBefore('|'))?.groupValues?.get(1)?.takeIf { it.isNotEmpty() }?.let { addresses ->
            val handles = addresses.decodeURLPart().split(',').map { it.trim() }
            return handles.takeIf { it.size >= 2 && it.all(::isHandle) }
        }
        val line = conversations.map { it.split(SEP) }.singleOrNull { it.size >= 7 && clean(it[0]) == key } ?: return null
        val people = line[6].split(PERSON_SEP).drop(1)
        val handles = people.map { person ->
            val phones = person.substringBefore(KIND_SEP).lines().map { it.trim() }.filter { it.isNotEmpty() }
            val emails = person.substringAfter(KIND_SEP, "").lines().map { it.trim() }.filter { it.isNotEmpty() }
            phones.firstOrNull() ?: emails.firstOrNull() ?: return null
        }
        return handles.takeIf { it.size >= 2 }
    }

    /** A start of the notification's [body] that the message's body should contain, for the shortcut to find it by. */
    fun bodyFilter(body: String?): String? {
        val start = body?.lineSequence()?.firstOrNull()?.trim()?.removeSuffix("…")?.trim()?.take(BODY_FILTER_LENGTH)
        return start?.dropLastWhile { it.isHighSurrogate() }?.takeIf { it.isNotEmpty() }
    }

    // Messages can put bidi marks around handles.
    private fun clean(key: String) = key.filterNot { it.category == CharCategory.FORMAT }

    private fun isHandle(value: String) =
        (PHONE.matches(value) && value.count(Char::isDigit) >= 5) || EMAIL.matches(value)

    private fun closeInTime(notifiedAt: Instant, date: Instant?) =
        date != null && (date - notifiedAt).absoluteValue <= MAX_TIME_DIFFERENCE

    // The notification body can be cut short with an ellipsis.
    private fun bodiesMatch(notification: String, message: String) =
        message == notification || (notification.endsWith('…') && message.startsWith(notification.dropLast(1)))

    private fun normalised(text: String) = text.trim().replace(Regex("\\s+"), " ")
}
