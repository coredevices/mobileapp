package io.rebble.libpebblecommon.database.entity

import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchHasPhoneOwnedPartsTest {
    /** The Messages prefs record a watch wrote back after a notification, with the Chat Reply action. */
    private val watchMessages = intArrayOf(
        0, 0, 0, 0, 5, 1, 30, 8, 0, 77, 101, 115, 115, 97, 103, 101, 115, 40, 1, 0, 0, 14, 4, 0, 151, 107, 24, 107,
        50, 4, 0, 0, 0, 0, 0, 51, 1, 0, 0, 12, 13, 2, 1, 5, 0, 82, 101, 112, 108, 121, 8, 54, 0, 87, 104, 97, 116,
        39, 115, 32, 117, 112, 63, 0, 79, 110, 32, 116, 104, 101, 32, 119, 97, 121, 33, 0, 82, 101, 97, 100, 121,
        63, 0, 73, 39, 109, 32, 104, 101, 114, 101, 46, 0, 87, 104, 101, 114, 101, 32, 97, 114, 101, 32, 121, 111,
        117, 63,
    ).map { it.toUByte() }.toUByteArray()

    private val reply = ChatRepliesEntry(
        ChatRepliesEntry.KEY,
        listOf("What's up?", "On the way!", "Ready?", "I'm here.", "Where are you?"),
    ).replyAction(ChatRepliesEntry.MESSAGES_REPLY_ACTION_ID, TimelineActionType.AncsResponse, title = "Reply")

    private fun phoneMessages(
        attributes: List<TimelineItem.Attribute> = emptyList(),
        actions: List<TimelineItem.Action> = listOf(reply),
    ) = NotificationAppBlobItem(attributes = attributes, actions = actions).toBytes()

    @Test
    fun watchEchoWithTheReplyActionIsCurrent() {
        assertTrue(watchHasPhoneOwnedParts(phoneMessages(), watchMessages))
    }

    @Test
    fun watchWithoutTheReplyActionIsNotCurrent() {
        val watchWithoutReply = phoneMessages(actions = emptyList())
        assertFalse(watchHasPhoneOwnedParts(phoneMessages(), watchWithoutReply))
    }

    @Test
    fun watchMissingAVibrationPatternIsNotCurrent() {
        val vibration = TimelineItem.Attribute(TimelineAttribute.VibrationPattern.id, ubyteArrayOf(100u, 0u, 50u, 0u))
        assertFalse(watchHasPhoneOwnedParts(phoneMessages(attributes = listOf(vibration)), watchMessages))
    }
}
