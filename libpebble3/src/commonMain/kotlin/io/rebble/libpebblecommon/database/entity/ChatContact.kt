package io.rebble.libpebblecommon.database.entity

import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.structmapper.SUInt
import io.rebble.libpebblecommon.structmapper.SUUID
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.Endian
import io.rebble.libpebblecommon.util.TimelineAttributeFactory
import kotlin.uuid.Uuid

/** A Chat favourite, synced to the watch's contacts database for its Chat (Send Text) app. */
@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.Contacts,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
public data class ChatContact internal constructor(
    val id: Uuid,
    val name: String,
    val number: String,
    /** Order in the watch's list. */
    val position: Int,
) : BlobDbItem {
    override fun key(): UByteArray = SUUID(StructMapper(), id).toBytes()

    // The contact's only address reuses its id.
    override fun value(params: ValueParams): UByteArray =
        SUUID(StructMapper(), id).toBytes() +
            SUInt(StructMapper(), 0u, Endian.Little).toBytes() +
            ubyteArrayOf(1u, 1u) +
            TimelineAttributeFactory.createTextAttribute(TimelineAttribute.Title, name).toBytes() +
            SUUID(StructMapper(), id).toBytes() +
            ubyteArrayOf(ADDRESS_TYPE_PHONE_NUMBER, 1u) +
            TimelineAttributeFactory.createTextAttribute(TimelineAttribute.Address, number).toBytes()

    override fun recordHashCode(): Int = listOf(id, name, number).hashCode()
}

private const val ADDRESS_TYPE_PHONE_NUMBER: UByte = 1u
