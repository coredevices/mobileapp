package io.rebble.libpebblecommon.database.entity

import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.MillisecondInstant
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem
import io.rebble.libpebblecommon.structmapper.SUInt
import io.rebble.libpebblecommon.structmapper.SUShort
import io.rebble.libpebblecommon.structmapper.SUUID
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.Endian
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

private const val RECORD_VERSION: UByte = 1u

// Attribute ids of the chat databases' records only (the firmware's chat_wire.h).
private const val ATTRIBUTE_ICON: UByte = 54u
private const val ATTRIBUTE_CONTACT: UByte = 56u
private const val ATTRIBUTE_AVATAR: UByte = 57u
private const val ATTRIBUTE_PHOTOS: UByte = 58u

private const val MAX_NETWORK_TITLE_BYTES = 32
private const val MAX_NAME_BYTES = 64
private const val MAX_BODY_BYTES = 512
private const val MAX_PHOTOS = 5

/** A messaging network that chats are on. Those with `sync` set are in the watch's Networks database. */
@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.ChatNetworks,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = true,
)
internal data class ChatNetwork(
    val id: Int,
    val title: String,
    /** One of the icons built into the watch; null for its generic one. */
    val icon: Int?,
) : BlobDbItem {
    override fun key(): UByteArray = ubyteArrayOf(id.toUByte())

    override fun value(params: ValueParams): UByteArray? = record()

    /** Null if the watch would reject it. */
    fun record(): UByteArray? {
        val title = textAttribute(TimelineAttribute.Title.id, title, MAX_NETWORK_TITLE_BYTES) ?: return null
        return ubyteArrayOf(RECORD_VERSION) + attributeList(
            title,
            icon?.let { TimelineItem.Attribute(ATTRIBUTE_ICON, ubyteArrayOf(it.toUByte())) },
        )
    }

    override fun recordHashCode(): Int = record().contentHashCode()

    companion object {
        const val ICON_SMS = 1
        const val ICON_IMESSAGE = 2
    }
}

/** A conversation. Those with `sync` set are in the watch's Chats database. */
@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.Chats,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = true,
)
internal data class ChatThread(
    val id: Uuid,
    /** A [ChatNetwork.id]. */
    val networkId: Int,
    /** Phone-only: the ChatSource it's from. */
    val sourceId: String,
    /** Phone-only: identifies the conversation within its source. */
    val sourceKey: String,
    /** Phone-only: who a message to this chat is sent to. */
    val addresses: List<String>,
    val title: String,
    val isGroup: Boolean,
    val canSend: Boolean,
    val unread: Int,
    /** The [ChatContact] this one-to-one chat is with. */
    val contactId: Uuid?,
    /** Hash of the source picture; null if there's none. */
    val avatarHash: Int?,
) : BlobDbItem {
    override fun key(): UByteArray = SUUID(StructMapper(), id).toBytes()

    override fun value(params: ValueParams): UByteArray? = record()

    /** Null if the watch would reject it. */
    fun record(): UByteArray? {
        val title = textAttribute(TimelineAttribute.Title.id, title, MAX_NAME_BYTES) ?: return null
        val flags = (if (isGroup) FLAG_GROUP else 0) or (if (canSend) FLAG_CAN_SEND else 0)
        return ubyteArrayOf(RECORD_VERSION, networkId.toUByte(), flags.toUByte()) +
            uShortBytes(unread) +
            attributeList(
                title,
                contactId?.let { TimelineItem.Attribute(ATTRIBUTE_CONTACT, SUUID(StructMapper(), it).toBytes()) },
                avatarHash?.let {
                    TimelineItem.Attribute(ATTRIBUTE_AVATAR, SUInt(StructMapper(), it.toUInt(), Endian.Little).toBytes())
                },
            )
    }

    override fun recordHashCode(): Int = record().contentHashCode()

    private companion object {
        const val FLAG_GROUP = 1
        const val FLAG_CAN_SEND = 2
    }
}

/** A message in a [ChatThread]. Those with `sync` set are in the watch's ChatMessages database. */
@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.ChatMessages,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = true,
)
internal data class ChatMessage(
    val id: Uuid,
    /** A [ChatThread.id]. */
    val chatId: Uuid,
    /** Phone-only: identifies the message within its chat; null until a sent message is found by its source. */
    val sourceKey: String?,
    val timestamp: MillisecondInstant,
    val outgoing: Boolean,
    /** The full text, which the watch's record may cut short. */
    val body: String,
    /** Only for incoming messages in groups. */
    val sender: String?,
    val photos: List<ChatPhoto>,
) : BlobDbItem {
    /** The photos the watch is told about, in the order it asks for them by index. */
    val watchPhotos: List<ChatPhoto>
        get() = photos.filter { it.width > 0 && it.height > 0 }.take(MAX_PHOTOS)

    override fun key(): UByteArray = SUUID(StructMapper(), id).toBytes()

    override fun value(params: ValueParams): UByteArray? = record()

    /** The record with as much of the text as fits in [maxBytes]. */
    fun fullRecord(maxBytes: Int): UByteArray? {
        val full = record(Int.MAX_VALUE) ?: return null
        val excess = full.size - maxBytes
        return if (excess <= 0) full else record(cleanText(body).size - excess)
    }

    /** Null if the watch would reject it: it needs text or a photo. */
    fun record(maxBodyBytes: Int = MAX_BODY_BYTES): UByteArray? {
        val body = textAttribute(TimelineAttribute.Body.id, body, maxBodyBytes)
        val photos = photosAttribute()
        if (body == null && photos == null) return null
        val truncated = cleanText(this.body).size > maxBodyBytes
        val flags = (if (outgoing) FLAG_OUTGOING else 0) or (if (truncated) FLAG_TRUNCATED else 0)
        return ubyteArrayOf(RECORD_VERSION) +
            SUUID(StructMapper(), chatId).toBytes() +
            longBytes(timestamp.instant.toEpochMilliseconds()) +
            ubyteArrayOf(flags.toUByte()) +
            attributeList(body, sender?.let { textAttribute(TimelineAttribute.Sender.id, it, MAX_NAME_BYTES) }, photos)
    }

    private fun photosAttribute(): TimelineItem.Attribute? {
        val photos = watchPhotos.ifEmpty { return null }
        val content = photos.fold(ubyteArrayOf(photos.size.toUByte())) { bytes, photo ->
            bytes + PHOTO_ENTRY_BYTES + uShortBytes(photo.width) + uShortBytes(photo.height)
        }
        return TimelineItem.Attribute(ATTRIBUTE_PHOTOS, content)
    }

    override fun recordHashCode(): Int = record().contentHashCode()

    private companion object {
        const val FLAG_OUTGOING = 1
        const val FLAG_TRUNCATED = 2
        const val PHOTO_ENTRY_BYTES: UByte = 4u
    }
}

/** [source] is where the platform finds the photo again; the size is the original's. */
@Serializable
internal data class ChatPhoto(val source: String, val width: Int, val height: Int)

private fun attributeList(vararg attributes: TimelineItem.Attribute?): UByteArray {
    val present = attributes.filterNotNull()
    return present.fold(ubyteArrayOf(present.size.toUByte())) { bytes, attribute -> bytes + attribute.toBytes() }
}

// The watch rejects a record with a NUL in its text.
private fun cleanText(text: String): UByteArray = text.replace("\u0000", "").encodeToByteArray().asUByteArray()

private fun textAttribute(id: UByte, text: String, maxBytes: Int): TimelineItem.Attribute? {
    val bytes = cleanText(text).ifEmpty { return null }
    var end = minOf(bytes.size, maxBytes)
    while (end < bytes.size && bytes[end].isUtf8Continuation()) end--
    return TimelineItem.Attribute(id, bytes.copyOf(end))
}

private fun UByte.isUtf8Continuation() = (toInt() and 0xC0) == 0x80

private fun uShortBytes(value: Int): UByteArray =
    SUShort(StructMapper(), value.coerceIn(0, UShort.MAX_VALUE.toInt()).toUShort(), Endian.Little).toBytes()

private fun longBytes(value: Long): UByteArray = UByteArray(Long.SIZE_BYTES) { (value shr (8 * it)).toUByte() }
