package coredevices.ring.agent.builtin_servlets.notifications

import coredevices.mcp.SessionContext
import coredevices.mcp.client.BuiltInMcpIntegration
import io.rebble.libpebblecommon.connection.NotificationReplies
import kotlin.time.Clock

class NotificationReplyServlet(
    replyTool: ReplyToWatchNotificationTool,
    private val notificationReplies: NotificationReplies,
) : BuiltInMcpIntegration(
    name = NAME,
    tools = listOf(
        replyTool,
    )
) {
    companion object {
        const val NAME = "builtin_notification_reply"
        const val ON_SCREEN_CONTEXT = "A notification was on screen on the user's Pebble watch when they made this " +
            "request. It can be replied to with the '${ReplyToWatchNotificationTool.TOOL_NAME}' tool if they ask."
    }

    override suspend fun getExtraContext(sessionContext: SessionContext?): String? {
        val at = sessionContext?.timeBase ?: Clock.System.now()
        return listOfNotNull(
            super.getExtraContext(sessionContext),
            ON_SCREEN_CONTEXT.takeIf { notificationReplies.canReplyToDisplayedNotification(at) },
        ).joinToString("\n").takeIf { it.isNotEmpty() }
    }
}
