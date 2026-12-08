package io.rebble.libpebblecommon.services.blobdb

import io.rebble.libpebblecommon.connection.PebbleProtocolHandler
import io.rebble.libpebblecommon.packets.blobdb.TimelineAction
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem
import io.rebble.libpebblecommon.services.ProtocolService
import io.rebble.libpebblecommon.util.TimelineAttributeFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlin.uuid.Uuid

/**
 * Singleton that handles receiving of timeline actions.
 */
internal class TimelineService(private val protocolHandler: PebbleProtocolHandler) : ProtocolService {
    val actionInvocations: Flow<TimelineService.TimelineActionInvocation> = protocolHandler.inboundMessages
        .filterIsInstance<TimelineAction.InvokeAction>()
        .map {
            val actionId = it.actionID.get()
            val itemId = it.itemID.get()
            val attributes = it.attributes.list
            val ancs = it.command.get() == TimelineAction.Message.InvokeAncsAction.value
            TimelineActionInvocation(itemId, actionId, attributes, ancs)
        }

    val displayedItems: Flow<Uuid?> = protocolHandler.inboundMessages
        .filterIsInstance<TimelineAction.DisplayedItem>()
        .map { it.itemID.get().takeIf { id -> id != TimelineAction.NOTHING_DISPLAYED } }

    inner class TimelineActionInvocation(
        val itemId: Uuid,
        val actionId: UByte,
        val attributes: List<TimelineItem.Attribute>,
        val ancs: Boolean = false,
    ) {
        suspend fun respond(response: TimelineActionResult) {
            val responsePacket = response.toPebblePacket()
            responsePacket.itemID.set(itemId)
            protocolHandler.send(responsePacket)
        }
    }
}

public class TimelineActionResult internal constructor(
    public val success: Boolean,
    public val icon: TimelineIcon,
    public val title: String,
    private val response: UByte?,
) {
    public constructor(success: Boolean, icon: TimelineIcon, title: String) : this(success, icon, title, null)

    internal fun toPebblePacket(): TimelineAction.ActionResponse = TimelineAction.ActionResponse(
        Uuid.NIL,
        response ?: if (success) RESPONSE_ACK else RESPONSE_NACK,
        if (response == RESPONSE_START_REPLY) emptyList() else listOf(
            TimelineAttributeFactory.largeIcon(icon),
            TimelineAttributeFactory.subtitle(title)
        )
    )

    internal companion object {
        private const val RESPONSE_ACK: UByte = 0x00u
        private const val RESPONSE_NACK: UByte = 0x01u
        private const val RESPONSE_ACK_ANCS_DISMISS: UByte = 0x0Fu
        private const val RESPONSE_START_REPLY: UByte = 0x15u

        /** Opens the watch's reply menu for the ANCS notification the action was on. */
        val startReply: TimelineActionResult =
            TimelineActionResult(false, TimelineIcon.ResultFailed, "", RESPONSE_START_REPLY)

        /** Succeeded, and the watch dismisses the ANCS notification. */
        fun successDismissingAncs(icon: TimelineIcon, title: String): TimelineActionResult =
            TimelineActionResult(true, icon, title, RESPONSE_ACK_ANCS_DISMISS)
    }
}