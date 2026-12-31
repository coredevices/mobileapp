package io.rebble.libpebblecommon.notification

import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.NotificationConfig
import io.rebble.libpebblecommon.database.entity.BaseAttribute
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotification
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction.ActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

class NotificationActionOrderTest {
    private val defaults = NotificationConfig(cannedResponses = listOf("On my way"))
    private val dismissLast = defaults.copy(dismissActionLast = true)

    private fun notification(vararg types: ActionType) = LibPebbleNotification(
        packageName = "example",
        uuid = Uuid.random(),
        groupKey = null,
        key = "mail",
        timestamp = Instant.fromEpochMilliseconds(0),
        title = "Mail",
        body = null,
        icon = TimelineIcon.GenericEmail,
        actions = types.mapIndexed { index, type ->
            LibPebbleNotificationAction(
                packageName = "example",
                title = "$type $index",
                semanticAction = LibPebbleNotificationAction.SemanticAction.None,
                pendingIntent = null,
                remoteInput = null,
                type = type,
            )
        },
        people = emptyList(),
        vibrationPattern = null,
        previousUuids = emptyList(),
    )

    @Test
    fun movesOnlyDismissKeepingIdsAndAttributes() {
        val mail = notification(
            ActionType.Dismiss, ActionType.Reply, ActionType.Generic, ActionType.Generic,
            ActionType.OpenOnPhone, ActionType.MuteApp, ActionType.MuteChannel,
        )
        val original = mail.toTimelineNotification(defaults, LibPebbleStrings()).content.actions
        assertEquals(mail.actions.indices.toList(), original.map { it.actionID.toInt() })
        val reordered = mail.toTimelineNotification(dismissLast, LibPebbleStrings()).content.actions
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 0), reordered.map { it.actionID.toInt() })
        val responses = reordered.first().attributes.single { it.attribute == TimelineAttribute.CannedResponse }
        assertEquals(listOf("On my way"), (responses as BaseAttribute.TextListAttribute).text)
        reordered.forEach { assertEquals(original[it.actionID.toInt()], it) }
    }

    @Test
    fun missingOrSoleDismissLeavesMenuUnchanged() {
        for (item in listOf(notification(), notification(ActionType.Dismiss), notification(ActionType.Reply, ActionType.MuteApp))) {
            assertEquals(
                item.toTimelineNotification(defaults, LibPebbleStrings()).content.actions,
                item.toTimelineNotification(dismissLast, LibPebbleStrings()).content.actions,
            )
        }
    }
}
