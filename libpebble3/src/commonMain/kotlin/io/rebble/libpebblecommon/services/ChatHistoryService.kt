package io.rebble.libpebblecommon.services

import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.chat.ChatHistory
import io.rebble.libpebblecommon.chat.ChatResult
import io.rebble.libpebblecommon.connection.PebbleProtocolHandler
import io.rebble.libpebblecommon.di.ConnectionCoroutineScope
import io.rebble.libpebblecommon.packets.ChatHistoryPacket
import io.rebble.libpebblecommon.packets.ChatHistoryRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** Answers the watch's Chat app on its endpoint. */
internal class ChatHistoryService(
    private val protocolHandler: PebbleProtocolHandler,
    private val watchScope: ConnectionCoroutineScope,
    private val chatHistory: ChatHistory,
) : ProtocolService {
    private val logger = Logger.withTag("ChatHistoryService")

    // The watch can send requests as soon as it has our capabilities, during negotiation.
    private val requests = Channel<ChatHistoryPacket>(Channel.UNLIMITED)

    /** Buffers requests until [handleRequests]. */
    fun init() {
        protocolHandler.inboundMessages
            .filterIsInstance<ChatHistoryPacket>()
            .onEach { requests.send(it) }
            .launchIn(watchScope)
    }

    fun handleRequests() {
        watchScope.launch {
            // Concurrently: a send can take 30 seconds.
            for (packet in requests) launch { handle(packet) }
        }
    }

    private suspend fun handle(packet: ChatHistoryPacket) {
        val requestId = packet.requestId.get()
        val reply = try {
            val request = packet.request()
            if (request is ChatHistoryRequest.NotificationPosted) return chatHistory.notificationPosted(request.appId)
            if (requestId == NO_REPLY) return
            reply(requestId, request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Chat request ${packet.command.get()} failed" }
            if (requestId == NO_REPLY) return
            ChatHistoryPacket.result(requestId, ChatResult.Failed)
        }
        protocolHandler.send(reply)
    }

    private suspend fun reply(requestId: UShort, request: ChatHistoryRequest?): ChatHistoryPacket = when (request) {
        ChatHistoryRequest.AppOpened -> ChatHistoryPacket.result(requestId, chatHistory.refresh())
        is ChatHistoryRequest.GetMessages ->
            chatHistory.messagesBefore(request.chatId, request.beforeMs, request.beforeId, request.maxCount)
                ?.let { ChatHistoryPacket.messages(requestId, it.messages, it.hasMore) }
        is ChatHistoryRequest.GetFullText ->
            chatHistory.message(request.messageId)?.let { ChatHistoryPacket.fullText(requestId, it) }
        is ChatHistoryRequest.Send -> ChatHistoryPacket.result(
            requestId,
            if (request.toFavourite) {
                chatHistory.sendToFavourite(request.messageId, request.targetId, request.text)
            } else {
                chatHistory.sendToChat(request.messageId, request.targetId, request.text)
            },
        )
        is ChatHistoryRequest.Search -> ChatHistoryPacket.chats(requestId, chatHistory.search(request.query))
        is ChatHistoryRequest.FindChat -> chatHistory.findChat(request.time, request.title, request.subtitle, request.text)
            ?.let { ChatHistoryPacket.chats(requestId, listOf(it)) }
        is ChatHistoryRequest.NotificationPosted, null -> ChatHistoryPacket.result(requestId, ChatResult.Unsupported)
    } ?: ChatHistoryPacket.result(requestId, ChatResult.NotFound)

    private companion object {
        const val NO_REPLY: UShort = 0u
    }
}
