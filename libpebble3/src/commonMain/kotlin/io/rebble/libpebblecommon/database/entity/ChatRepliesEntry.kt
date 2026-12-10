package io.rebble.libpebblecommon.database.entity

import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem
import io.rebble.libpebblecommon.structmapper.SFixedString
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.TimelineAttributeFactory

/**
 * The Chat (Send Text) app's reply action, in the watch's notification prefs. The firmware only
 * shows the app while this exists.
 */
@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.CannedResponses,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
internal data class ChatRepliesEntry(
    val id: String,
    val replies: List<String>,
) : BlobDbItem {
    override fun key(): UByteArray = SFixedString(StructMapper(), id.length, id).toBytes()

    override fun value(params: ValueParams): UByteArray = NotificationAppBlobItem(
        actions = listOf(replyAction(0u, TimelineActionType.Response)),
    ).toBytes()

    fun replyAction(id: UByte, type: TimelineActionType, title: String? = null): TimelineItem.Action = TimelineItem.Action(
        actionID = id,
        type = type,
        attributes = listOfNotNull(
            title?.let { TimelineAttributeFactory.createTextAttribute(TimelineAttribute.Title, it) },
            TimelineAttributeFactory.createStringListAttribute(
                TimelineAttribute.CannedResponse,
                trimCannedResponses(replies),
            ),
        ),
    )

    override fun recordHashCode(): Int = hashCode()

    companion object {
        const val KEY = "com.pebble.sendText"
        const val MESSAGES_APP_ID = "com.apple.MobileSMS"

        /** The id the firmware's tests use; the native ANCS actions are 0 and 1. */
        val MESSAGES_REPLY_ACTION_ID: UByte = 12u
    }
}
