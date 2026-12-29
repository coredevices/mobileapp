package io.rebble.libpebblecommon.notification

import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleConfigFlow
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.NotificationConfig
import io.rebble.libpebblecommon.chat.ChatLink
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotification
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction.ActionType
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction.SemanticAction
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.services.FirmwareVersion
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

class OpenChatActionTest {
    private val chatId = Uuid.random()
    private val link = ChatLink(chatId)

    private fun notification(chatLink: ChatLink?, vararg types: ActionType) = LibPebbleNotification(
        packageName = "sms",
        uuid = Uuid.random(),
        groupKey = null,
        key = "key",
        timestamp = Instant.fromEpochSeconds(1_800_000_000),
        title = "Al",
        body = "Hi",
        icon = TimelineIcon.GenericSms,
        actions = types.map { LibPebbleNotificationAction("sms", it.name, SemanticAction.None, null, null, it) },
        people = emptyList(),
        vibrationPattern = null,
        previousUuids = emptyList(),
        chatLink = chatLink,
    ).toTimelineNotification(NotificationConfig(cannedResponses = emptyList()), LibPebbleStrings())

    private fun ids(chatLink: ChatLink?, vararg types: ActionType) =
        notification(chatLink, *types).content.actions.map { it.actionID.toInt() }

    @Test
    fun followsTheRepliesWithoutChangingOtherIds() {
        assertEquals(listOf(0, 1, 255, 2), ids(link, ActionType.Dismiss, ActionType.Reply, ActionType.MuteApp))
        assertEquals(listOf(0, 255), ids(link, ActionType.Dismiss))
        assertEquals(listOf(255, 0), ids(link, ActionType.MuteApp))
        assertEquals(listOf(0, 1), ids(null, ActionType.Dismiss, ActionType.MuteApp))
    }

    @Test
    fun isOnlySentToWatchesWithChatHistory() {
        fun bytes(vararg capabilities: ProtocolCapsFlag) = notification(link, ActionType.Dismiss, ActionType.MuteApp).value(
            ValueParams(
                platform = WatchType.EMERY,
                capabilities = capabilities.toSet(),
                firmwareVersion = FirmwareVersion("v0.0.0", Instant.DISTANT_PAST, 0, 0, 0, null, "", false, false, false),
                libPebbleConfigFlow = LibPebbleConfigFlow(MutableStateFlow(LibPebbleConfig())),
            )
        )!!.toList()
        // Id, type, 2 attributes: title, then the chat's UUID.
        val title = "Open chat".encodeToByteArray().asUByteArray()
        val action = ubyteArrayOf(255u, 0x15u, 2u, 1u, 9u, 0u) + title + ubyteArrayOf(59u, 16u, 0u) + chatId.toUByteArray()
        assertTrue(bytes(ProtocolCapsFlag.SupportsChatHistory).windowed(action.size).any { it == action.toList() })
        assertFalse(bytes().windowed(chatId.toUByteArray().size).any { it == chatId.toUByteArray().toList() })
        assertEquals(action.size, bytes(ProtocolCapsFlag.SupportsChatHistory).size - bytes().size)
    }

    @Test
    fun hasNoChatIfItIsNotKnownYet() {
        val action = notification(ChatLink(null), ActionType.Dismiss).content.actions.last()
        assertEquals(TimelineActionType.OpenChat, action.type)
        assertEquals(listOf(TimelineAttribute.Title), action.attributes.map { it.attribute })
    }
}
