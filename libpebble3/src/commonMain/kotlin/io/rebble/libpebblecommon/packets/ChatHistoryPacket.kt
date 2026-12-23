package io.rebble.libpebblecommon.packets

import io.rebble.libpebblecommon.chat.ChatResult
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatThread
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.protocolhelpers.PacketRegistry
import io.rebble.libpebblecommon.protocolhelpers.PebblePacket
import io.rebble.libpebblecommon.protocolhelpers.ProtocolEndpoint
import io.rebble.libpebblecommon.structmapper.SBytes
import io.rebble.libpebblecommon.structmapper.SUByte
import io.rebble.libpebblecommon.structmapper.SUShort
import io.rebble.libpebblecommon.util.Endian
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val VERSION: UByte = 1u
private const val MAX_REPLY_BYTES = 2044
private const val HEADER_BYTES = 4
private const val UUID_BYTES = 16

/** Chat endpoint (0x37): the watch asks for what isn't in its chat databases, and sends messages. */
internal class ChatHistoryPacket(
    command: UByte = 0u,
    requestId: UShort = 0u,
    body: UByteArray = ubyteArrayOf(),
) : PebblePacket(ProtocolEndpoint.CHAT_HISTORY) {
    val command: SUByte = SUByte(m, command)
    val version: SUByte = SUByte(m, VERSION)

    /** Echoed in the reply; 0 if none is wanted. */
    val requestId: SUShort = SUShort(m, requestId, endianness = Endian.Little)
    val body: SBytes = SBytes(m, body.size, body, allRemainingBytes = true)

    /** Null if it's not a request we know. Throws if it's malformed. */
    fun request(): ChatHistoryRequest? {
        val reader = Reader(body.get())
        return when (command.get()) {
            COMMAND_APP_OPENED -> ChatHistoryRequest.AppOpened
            COMMAND_GET_MESSAGES -> ChatHistoryRequest.GetMessages(
                chatId = reader.uuid(),
                beforeMs = reader.long(),
                beforeId = reader.uuid(),
                maxCount = reader.uByte(),
            )
            COMMAND_GET_FULL_TEXT -> ChatHistoryRequest.GetFullText(reader.uuid())
            COMMAND_SEND -> ChatHistoryRequest.Send(
                messageId = reader.uuid(),
                toFavourite = when (val target = reader.uByte()) {
                    TARGET_CHAT -> false
                    TARGET_CONTACT -> true
                    else -> throw IllegalArgumentException("Unknown send target $target")
                },
                targetId = reader.uuid(),
                text = reader.attributes()[TimelineAttribute.Body.id].orEmpty(),
            )
            COMMAND_SEARCH -> ChatHistoryRequest.Search(reader.attributes()[TimelineAttribute.Title.id].orEmpty())
            COMMAND_FIND_CHAT -> {
                val time = Instant.fromEpochMilliseconds(reader.long())
                val attributes = reader.attributes()
                ChatHistoryRequest.FindChat(
                    time = time,
                    title = attributes[TimelineAttribute.Title.id].orEmpty(),
                    subtitle = attributes[TimelineAttribute.Subtitle.id].orEmpty(),
                    text = attributes[TimelineAttribute.Body.id].orEmpty(),
                )
            }
            COMMAND_NOTIFICATION_POSTED ->
                ChatHistoryRequest.NotificationPosted(reader.attributes()[ATTRIBUTE_APP_ID].orEmpty())
            else -> null
        }
    }

    private class Reader(private val bytes: UByteArray) {
        private var position = 0

        private fun take(count: Int): UByteArray =
            bytes.copyOfRange(position, position + count).also { position += count }

        fun uByte(): Int = take(1)[0].toInt()
        fun uuid(): Uuid = Uuid.fromUByteArray(take(UUID_BYTES))
        fun long(): Long = take(Long.SIZE_BYTES).foldRight(0L) { byte, value -> (value shl 8) or byte.toLong() }

        /** Text attributes by id. */
        fun attributes(): Map<UByte, String> = buildMap {
            repeat(uByte()) {
                val id = take(1)[0]
                val length = uByte() or (uByte() shl 8)
                put(id, take(length).asByteArray().decodeToString())
            }
        }
    }

    companion object {
        const val COMMAND_APP_OPENED: UByte = 0x01u
        const val COMMAND_GET_MESSAGES: UByte = 0x02u
        const val COMMAND_GET_FULL_TEXT: UByte = 0x03u
        const val COMMAND_SEND: UByte = 0x04u
        const val COMMAND_SEARCH: UByte = 0x05u
        const val COMMAND_FIND_CHAT: UByte = 0x06u
        const val COMMAND_NOTIFICATION_POSTED: UByte = 0x07u
        private const val COMMAND_MESSAGES: UByte = 0x81u
        private const val COMMAND_CHATS: UByte = 0x82u
        private const val COMMAND_RESULT: UByte = 0x83u
        private const val ATTRIBUTE_APP_ID: UByte = 32u
        private const val TARGET_CHAT = 0
        private const val TARGET_CONTACT = 1
        private const val NO_ATTRIBUTES: UByte = 0u

        fun result(requestId: UShort, result: ChatResult) =
            ChatHistoryPacket(COMMAND_RESULT, requestId, ubyteArrayOf(result.code, NO_ATTRIBUTES))

        /** As many of [messages] as fit. */
        fun messages(requestId: UShort, messages: List<ChatMessage>, hasMore: Boolean): ChatHistoryPacket {
            val rows = messages.mapNotNull { message -> message.record()?.let { row(message.id, it) } }
            val fitting = fitting(rows, countBytes = 2)
            val more: UByte = if (hasMore || fitting.size < rows.size) 1u else 0u
            return ChatHistoryPacket(COMMAND_MESSAGES, requestId, ubyteArrayOf(more) + rowList(fitting))
        }

        /** [message] with as much of its text as fits, or null if it can't be shown. */
        fun fullText(requestId: UShort, message: ChatMessage): ChatHistoryPacket? {
            val room = MAX_REPLY_BYTES - HEADER_BYTES - 2 - (2 + UUID_BYTES) - 1
            val record = message.fullRecord(room) ?: return null
            return ChatHistoryPacket(COMMAND_MESSAGES, requestId, ubyteArrayOf(0u) + rowList(listOf(row(message.id, record))))
        }

        /** As many of [chats] as fit. */
        fun chats(requestId: UShort, chats: List<ChatThread>): ChatHistoryPacket {
            val rows = chats.mapNotNull { chat -> chat.record()?.let { row(chat.id, it) } }
            return ChatHistoryPacket(COMMAND_CHATS, requestId, rowList(fitting(rows, countBytes = 1)))
        }

        private fun row(id: Uuid, record: UByteArray): UByteArray {
            val length = UUID_BYTES + record.size
            return ubyteArrayOf(length.toUByte(), (length shr 8).toUByte()) + id.toUByteArray() + record
        }

        private fun fitting(rows: List<UByteArray>, countBytes: Int): List<UByteArray> {
            var room = MAX_REPLY_BYTES - HEADER_BYTES - countBytes - 1
            return rows.takeWhile { row ->
                room -= row.size
                room >= 0
            }
        }

        private fun rowList(rows: List<UByteArray>): UByteArray =
            rows.fold(ubyteArrayOf(rows.size.toUByte())) { bytes, row -> bytes + row } + NO_ATTRIBUTES
    }
}

internal sealed interface ChatHistoryRequest {
    data object AppOpened : ChatHistoryRequest

    /** The newest messages ordered before ([beforeMs], [beforeId]). */
    data class GetMessages(val chatId: Uuid, val beforeMs: Long, val beforeId: Uuid, val maxCount: Int) : ChatHistoryRequest
    data class GetFullText(val messageId: Uuid) : ChatHistoryRequest
    data class Send(val messageId: Uuid, val toFavourite: Boolean, val targetId: Uuid, val text: String) : ChatHistoryRequest
    data class Search(val query: String) : ChatHistoryRequest

    /** The chat that a notification was about. */
    data class FindChat(val time: Instant, val title: String, val subtitle: String, val text: String) : ChatHistoryRequest

    /** The watch received an iOS notification from [appId]. Gets no reply. */
    data class NotificationPosted(val appId: String) : ChatHistoryRequest
}

internal fun chatHistoryPacketsRegister() {
    PacketRegistry.register(ProtocolEndpoint.CHAT_HISTORY) { ChatHistoryPacket() }
}
