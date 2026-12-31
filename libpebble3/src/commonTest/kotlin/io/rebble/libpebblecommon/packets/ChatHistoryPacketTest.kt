package io.rebble.libpebblecommon.packets

import io.rebble.libpebblecommon.chat.ChatResult
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatPhoto
import io.rebble.libpebblecommon.database.entity.ChatThread
import io.rebble.libpebblecommon.protocolhelpers.PebblePacket
import io.rebble.libpebblecommon.protocolhelpers.ProtocolEndpoint
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val ID = Uuid.parse("00112233-4455-6677-8899-aabbccddeeff")
private val OTHER_ID = Uuid.parse("ffeeddcc-bbaa-9988-7766-554433221100")
private val ID_BYTES = ID.toUByteArray()
private const val FRAME_BYTES = 4
private const val MAX_REPLY = 2044

private fun utf8(text: String) = text.encodeToByteArray().asUByteArray()

/** Layouts from the firmware's chat_wire.c. */
class ChatHistoryPacketTest {
    private val message = ChatMessage(
        id = ID, chatId = OTHER_ID, sourceKey = "1", timestamp = Instant.fromEpochMilliseconds(5).asMillisecond(),
        outgoing = false, body = "Hi", sender = null, photos = emptyList(),
    )
    private val largest = message.copy(
        body = "a".repeat(600), sender = "b".repeat(64), photos = List(5) { ChatPhoto("p", 1, 1) },
    )
    private val chat = ChatThread(
        id = ID, networkId = 1, sourceId = "sms", sourceKey = "1", addresses = listOf("1"), title = "c".repeat(64),
        isGroup = false, canSend = true, unread = 0, contactId = OTHER_ID, avatarHash = 1,
    )

    private fun received(vararg content: Collection<UByte>): ChatHistoryPacket {
        val bytes = content.flatMap { it }.toUByteArray()
        val frame = ubyteArrayOf((bytes.size shr 8).toUByte(), bytes.size.toUByte(), 0u, 0x37u)
        return PebblePacket.deserialize(frame + bytes) as ChatHistoryPacket
    }

    private fun ChatHistoryPacket.content() = serialize().drop(FRAME_BYTES).toUByteArray()

    @Test
    fun imageRequests() {
        fun request(vararg content: Collection<UByte>): PebblePacket {
            val bytes = content.flatMap { it }.toUByteArray()
            return PebblePacket.deserialize(ubyteArrayOf(0u, bytes.size.toUByte(), 0u, 0x35u) + bytes)
        }
        val avatar = request(ubyteArrayOf(1u, 7u, 2u, 1u, 38u, 0u, 38u, 0u), ID_BYTES) as Imaging.ChatAvatarRequest
        assertEquals(ID, avatar.chatId.get())
        assertEquals(Imaging.Format.Color8Bit, Imaging.Format.from(avatar.format.get()))
        val photo = request(ubyteArrayOf(1u, 7u, 3u, 2u, 44u, 1u, 120u, 0u), ID_BYTES, ubyteArrayOf(4u)) as Imaging.ChatPhotoRequest
        assertEquals(listOf(300, 120, 4), listOf(photo.width.get().toInt(), photo.height.get().toInt(), photo.index.get().toInt()))
        assertEquals(ID, photo.messageId.get())
    }

    @Test
    fun requests() {
        val opened = received(ubyteArrayOf(1u, 1u, 0x34u, 0x12u, 0u))
        assertEquals(0x1234u, opened.requestId.get())
        assertEquals(ChatHistoryRequest.AppOpened, opened.request())
        assertEquals(
            ChatHistoryRequest.GetMessages(ID, Long.MAX_VALUE, OTHER_ID, 200),
            received(
                ubyteArrayOf(2u, 1u, 1u, 0u), ID_BYTES, UByteArray(7) { 0xFFu } + 0x7Fu.toUByte(), OTHER_ID.toUByteArray(),
                ubyteArrayOf(200u, 0u),
            ).request(),
        )
        assertEquals(
            ChatHistoryRequest.GetFullText(ID),
            received(ubyteArrayOf(3u, 1u, 1u, 0u), ID_BYTES, ubyteArrayOf(0u)).request(),
        )
        assertEquals(
            ChatHistoryRequest.Send(ID, toFavourite = true, OTHER_ID, "é".repeat(150)),
            received(
                ubyteArrayOf(4u, 1u, 1u, 0u), ID_BYTES, ubyteArrayOf(1u), OTHER_ID.toUByteArray(),
                ubyteArrayOf(1u, 3u, 0x2Cu, 1u), utf8("é".repeat(150)),
            ).request(),
        )
        assertEquals(
            ChatHistoryRequest.Search("Al"),
            received(ubyteArrayOf(5u, 1u, 1u, 0u, 1u, 1u, 2u, 0u), utf8("Al")).request(),
        )
        assertEquals(
            ChatHistoryRequest.FindChat(Instant.fromEpochMilliseconds(0x0102), title = "Al", subtitle = "", text = "Hi"),
            received(
                ubyteArrayOf(6u, 1u, 1u, 0u, 2u, 1u, 0u, 0u, 0u, 0u, 0u, 0u, 4u, 32u, 0u, 0u, 1u, 2u, 0u), utf8("Al"),
                ubyteArrayOf(2u, 0u, 0u, 3u, 2u, 0u), utf8("Hi"),
            ).request(),
        )
        assertEquals(
            ChatHistoryRequest.NotificationPosted("app"),
            received(ubyteArrayOf(7u, 1u, 0u, 0u, 1u, 32u, 3u, 0u), utf8("app")).request(),
        )
    }

    @Test
    fun badRequests() {
        assertNull(received(ubyteArrayOf(8u, 1u, 1u, 0u, 0u)).request())
        assertFails { received(ubyteArrayOf(3u, 1u, 1u, 0u, 9u)).request() }
        assertFails { received(ubyteArrayOf(5u, 1u, 1u, 0u, 1u, 1u, 200u, 0u, 1u)).request() }
    }

    @Test
    fun replies() {
        val result = ChatHistoryPacket.result(0x1234u, ChatResult.NeedsPermission)
        assertEquals(ProtocolEndpoint.CHAT_HISTORY, result.endpoint)
        assertContentEquals(ubyteArrayOf(0x83u, 1u, 0x34u, 0x12u, 5u, 0u), result.content())

        val record = message.record()!!
        assertContentEquals(
            ubyteArrayOf(0x81u, 1u, 2u, 0u, 1u, 1u, (16 + record.size).toUByte(), 0u) + ID_BYTES + record + 0u.toUByte(),
            ChatHistoryPacket.messages(2u, listOf(message), hasMore = true).content(),
        )
        assertContentEquals(
            ubyteArrayOf(0x81u, 1u, 2u, 0u, 0u, 0u, 0u),
            ChatHistoryPacket.messages(2u, emptyList(), hasMore = false).content(),
        )
        val chatRecord = chat.record()!!
        assertContentEquals(
            ubyteArrayOf(0x82u, 1u, 2u, 0u, 1u, (16 + chatRecord.size).toUByte(), 0u) + ID_BYTES + chatRecord + 0u.toUByte(),
            ChatHistoryPacket.chats(2u, listOf(chat)).content(),
        )
    }

    @Test
    fun repliesCarryWhatFits() {
        val messages = ChatHistoryPacket.messages(1u, List(10) { largest }, hasMore = false).content()
        assertTrue(messages.size <= MAX_REPLY)
        assertEquals(1u, messages[4])
        assertEquals(3u, messages[5])
        assertEquals(0u, ChatHistoryPacket.messages(1u, List(3) { largest }, hasMore = false).content()[4])

        val chats = ChatHistoryPacket.chats(1u, List(20) { chat }).content()
        assertTrue(chats.size <= MAX_REPLY)
        assertEquals(17u, chats[4])
    }

    @Test
    fun fullTextIsCutOnlyAtThePacketLimit() {
        val flags = FRAME_BYTES + 2 + 2 + 16 + 25
        val whole = ChatHistoryPacket.fullText(1u, largest)!!.content()
        assertEquals(0u, whole[flags])
        assertTrue(whole.size > largest.record()!!.size + 80)

        val cut = ChatHistoryPacket.fullText(1u, largest.copy(body = "a".repeat(70_000)))!!.content()
        assertEquals(MAX_REPLY, cut.size)
        assertEquals(2u, cut[flags])
        assertTrue(ChatHistoryPacket.fullText(1u, largest.copy(body = "é".repeat(5000)))!!.content().size in MAX_REPLY - 1..MAX_REPLY)
    }
}
