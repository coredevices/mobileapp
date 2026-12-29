package io.rebble.libpebblecommon.database.entity

import coredev.BlobDatabase
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.supportedBy
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val CHAT_ID = Uuid.parse("00112233-4455-6677-8899-aabbccddeeff")
private val MESSAGE_ID = Uuid.parse("ffeeddcc-bbaa-9988-7766-554433221100")
private val CHAT_ID_BYTES = CHAT_ID.toByteArray().toUByteArray()
private const val FLAGS_OFFSET = 1 + 16 + 8

private fun utf8(text: String) = text.encodeToByteArray().toUByteArray()

/** Layouts from the firmware's chat_wire.c. */
class ChatHistoryRecordTest {
    private val chat = ChatThread(
        id = CHAT_ID, networkId = 1, sourceId = "sms", sourceKey = "+1", addresses = listOf("+1"), title = "Al",
        isGroup = false, canSend = true, unread = 0, contactId = null, avatarHash = null,
    )
    private val message = ChatMessage(
        id = MESSAGE_ID, chatId = CHAT_ID, sourceKey = "sms:1",
        timestamp = Instant.fromEpochMilliseconds(0x0102030405).asMillisecond(),
        outgoing = false, body = "Hi", sender = null, photos = emptyList(),
    )

    /** The Body attribute's content, which is always the first attribute. */
    private fun ChatMessage.recordBody(): UByteArray {
        val record = record()!!
        val attribute = FLAGS_OFFSET + 2
        assertEquals(3u, record[attribute])
        val length = record[attribute + 1].toInt() or (record[attribute + 2].toInt() shl 8)
        return record.copyOfRange(attribute + 3, attribute + 3 + length)
    }

    @Test
    fun networkRecord() {
        val network = ChatNetwork(1, "SMS", ChatNetwork.ICON_SMS)
        assertContentEquals(ubyteArrayOf(1u), network.key())
        assertContentEquals(
            ubyteArrayOf(1u, 2u, 1u, 3u, 0u) + utf8("SMS") + ubyteArrayOf(54u, 1u, 0u, 1u),
            network.record(),
        )
        assertContentEquals(ubyteArrayOf(1u, 1u, 1u, 3u, 0u) + utf8("SMS"), network.copy(icon = null).record())
    }

    @Test
    fun chatRecord() {
        assertContentEquals(CHAT_ID_BYTES, chat.key())
        assertContentEquals(ubyteArrayOf(1u, 1u, 2u, 0u, 0u, 1u, 1u, 2u, 0u) + utf8("Al"), chat.record())
        val full = chat.copy(isGroup = true, unread = 0x0102, contactId = CHAT_ID, avatarHash = 0xF1020304u.toInt())
        assertContentEquals(
            ubyteArrayOf(1u, 1u, 3u, 2u, 1u, 3u, 1u, 2u, 0u) + utf8("Al") +
                ubyteArrayOf(56u, 16u, 0u) + CHAT_ID_BYTES +
                ubyteArrayOf(57u, 4u, 0u, 0x04u, 0x03u, 0x02u, 0xF1u),
            full.record(),
        )
    }

    @Test
    fun messageRecord() {
        val full = message.copy(
            outgoing = true, sender = "Bo",
            photos = listOf(ChatPhoto("part:1", 300, 200), ChatPhoto("part:2", 1, 70000)),
        )
        assertContentEquals(
            ubyteArrayOf(1u) + CHAT_ID_BYTES + ubyteArrayOf(5u, 4u, 3u, 2u, 1u, 0u, 0u, 0u) +
                ubyteArrayOf(1u, 3u) + // outgoing, 3 attributes
                ubyteArrayOf(3u, 2u, 0u) + utf8("Hi") +
                ubyteArrayOf(12u, 2u, 0u) + utf8("Bo") +
                ubyteArrayOf(58u, 11u, 0u, 2u, 4u, 0x2Cu, 1u, 200u, 0u, 4u, 1u, 0u, 0xFFu, 0xFFu),
            full.record(),
        )
    }

    @Test
    fun longBodyIsCutAtACharacterAndFlagged() {
        val exact = message.copy(body = "a".repeat(512))
        assertEquals(0u, exact.record()!![FLAGS_OFFSET])
        assertEquals(512, exact.recordBody().size)

        // The emoji's 4 bytes straddle the limit.
        val long = message.copy(body = "a".repeat(510) + "\uD83D\uDE00")
        assertEquals(2u, long.record()!![FLAGS_OFFSET])
        assertContentEquals(utf8("a".repeat(510)), long.recordBody())
    }

    @Test
    fun recordsTheWatchWouldRejectAreNotSent() {
        assertNull(ChatNetwork(1, "", null).record())
        assertNull(chat.copy(title = "\u0000").record())
        assertNull(message.copy(body = "").record())
        assertNull(message.copy(body = "", photos = listOf(ChatPhoto("part:1", 0, 10))).record())
    }

    @Test
    fun nulsAreRemoved() {
        assertContentEquals(utf8("Hi"), message.copy(body = "H\u0000i").recordBody())
    }

    @Test
    fun photosAreCappedAndSkipUnknownSizes() {
        val photos = listOf(ChatPhoto("unknown", 0, 0)) + (1..6).map { ChatPhoto("part:$it", it, it) }
        val withPhotos = message.copy(body = "", photos = photos)
        assertEquals((1..5).map { "part:$it" }, withPhotos.watchPhotos.map { it.source })
        // 58, length, count
        assertContentEquals(ubyteArrayOf(58u, 26u, 0u, 5u), withPhotos.record()!!.copyOfRange(FLAGS_OFFSET + 2, FLAGS_OFFSET + 6))
    }

    @Test
    fun threeFullMessagesFitInOneReply() {
        val largest = message.copy(
            body = "a".repeat(600), sender = "b".repeat(100), photos = List(5) { ChatPhoto("p", 1, 1) },
        ).record()!!
        val replyHeader = 4 + 2
        val attributeCount = 1
        assertTrue(replyHeader + 3 * (2 + 16 + largest.size) + attributeCount <= 2044)
    }

    @Test
    fun phoneOnlyChangesDoNotResync() {
        assertEquals(chat.recordHashCode(), chat.copy(sourceKey = "2", addresses = listOf("+2")).recordHashCode())
        assertEquals(message.recordHashCode(), message.copy(sourceKey = null).recordHashCode())
        assertNotEquals(chat.recordHashCode(), chat.copy(unread = 1).recordHashCode())
        assertNotEquals(message.recordHashCode(), message.copy(body = "Ho").recordHashCode())
    }

    @Test
    fun onlySyncedToWatchesWithChatHistory() {
        val flags = ProtocolCapsFlag.makeFlags(listOf(ProtocolCapsFlag.SupportsChatHistory))
        assertContentEquals(ubyteArrayOf(0u, 0u, 0u, 0u, 1u, 0u, 0u, 0u), flags)
        val supported = ProtocolCapsFlag.fromFlags(flags)
        listOf(BlobDatabase.Chats, BlobDatabase.ChatMessages, BlobDatabase.ChatNetworks).forEach {
            assertTrue(it.supportedBy(supported))
            assertFalse(it.supportedBy(emptySet()))
        }
        assertTrue(BlobDatabase.Contacts.supportedBy(emptySet()))
    }
}
