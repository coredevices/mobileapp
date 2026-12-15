package io.rebble.libpebblecommon.notification

import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import io.rebble.libpebblecommon.util.encodeToByteArrayTrimmed
import io.rebble.libpebblecommon.util.stripBidiIsolates

/**
 * Who the notification is from, so the watch can group its history by conversation: the
 * conversation title when set, otherwise the sender of the newest incoming message.
 */
internal fun StatusBarNotification.extractSender(conversationTitleHasMessageCount: Boolean): String? {
    val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        ?: return null
    val user = style.user
    val newestIncoming = style.messages.asReversed().firstOrNull { message ->
        val person = message.person
        person != null && person != user
    }
    val sender = selectSender(
        conversationTitle = style.conversationTitle?.let {
            if (conversationTitleHasMessageCount) stripMessageCount(it) else it
        },
        isGroupConversation = style.isGroupConversation,
        newestIncomingSender = newestIncoming?.person?.name,
    )
    return stripBidiIsolates(sender)?.trim()?.takeIf { it.isNotEmpty() }
}

// e.g. "Family (3 messages)", localized
internal fun stripMessageCount(title: CharSequence): String = title.replace(MESSAGE_COUNT_SUFFIX, "")

private val MESSAGE_COUNT_SUFFIX = Regex("""\s*\(\d+ [^()\d]+\)$""")

internal fun selectSender(
    conversationTitle: CharSequence?,
    isGroupConversation: Boolean,
    newestIncomingSender: CharSequence?,
): CharSequence? = when {
    !conversationTitle.isNullOrBlank() -> conversationTitle
    isGroupConversation -> null
    else -> newestIncomingSender
}

/**
 * Group chat titles are "<sender>: <person>" (e.g. Discord's "Server #channel: Alice"), and the
 * watch's Title holds 64 bytes, so a long chat name pushes the person out (FIRM-4987). Shorten the
 * sender, and the title it starts, to a fixed length instead, so every message of a chat keeps the
 * same Sender and Title still starts with it, which the watch needs to show the person on their own.
 */
internal fun fitGroupTitle(title: String?, sender: String?): Pair<String?, String?> {
    if (sender == null) return title to null
    val shortSender = sender.encodeToByteArrayTrimmed(MAX_SENDER_BYTES).decodeToString()
    val shortTitle = if (title != null && title.startsWith(sender)) shortSender + title.removePrefix(sender) else title
    return shortTitle to shortSender
}

private const val MAX_SENDER_BYTES = 40
