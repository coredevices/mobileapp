package io.rebble.libpebblecommon.connection.endpointmanager.timeline

import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction.ActionType
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction.SemanticAction
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotificationActionResultTest {
    private val strings = LibPebbleStrings()

    private data class Case(
        val title: String,
        val semanticAction: SemanticAction,
        val expectedIcon: TimelineIcon,
        val expectedTitle: String,
    )

    private fun action(
        title: String = "Action",
        semanticAction: SemanticAction = SemanticAction.None,
        resultTitle: String? = null,
    ) = LibPebbleNotificationAction(
        packageName = "com.example.app",
        title = title,
        semanticAction = semanticAction,
        pendingIntent = null,
        remoteInput = null,
        type = ActionType.Generic,
        resultTitle = resultTitle,
    )

    @Test
    fun `semantic actions map to result titles and icons`() {
        val cases = listOf(
            Case("Gefällt mir", SemanticAction.ThumbsUp, TimelineIcon.ThumbsUp, "Liked"),
            Case("Dislike", SemanticAction.ThumbsDown, TimelineIcon.GenericConfirmation, "Disliked"),
            Case("Mark as read", SemanticAction.MarkAsRead, TimelineIcon.NotificationGoogleInbox, "Marked as read"),
            Case("Mark as unread", SemanticAction.MarkAsUnread, TimelineIcon.GenericEmail, "Marked as unread"),
            Case("Delete", SemanticAction.Delete, TimelineIcon.ResultDeleted, "Deleted"),
            Case("Archive", SemanticAction.Archive, TimelineIcon.GenericConfirmation, "Archived"),
            Case("Mute", SemanticAction.Mute, TimelineIcon.ResultMute, "Muted"),
            Case("Unmute", SemanticAction.Unmute, TimelineIcon.ResultUnmute, "Unmuted"),
            Case("Call", SemanticAction.Call, TimelineIcon.DuringPhoneCall, "Calling"),
            Case("Open", SemanticAction.None, TimelineIcon.GenericConfirmation, "Complete"),
        )

        for (case in cases) {
            val result = action(case.title, case.semanticAction).genericActionResult(strings)

            assertTrue(result.success, "success for ${case.semanticAction}")
            assertEquals(case.expectedIcon, result.icon, "icon for ${case.semanticAction}")
            assertEquals(case.expectedTitle, result.title, "title for ${case.semanticAction}")
        }
    }

    // A reply action only lands here when it has no free-form input, so it cannot have sent anything.
    @Test
    fun `reply semantic action reaching the generic path does not report a reply`() {
        val result = action(title = "Reply", semanticAction = SemanticAction.Reply).genericActionResult(strings)

        assertTrue(result.success)
        assertEquals(TimelineIcon.GenericConfirmation, result.icon)
        assertEquals("Complete", result.title)
    }

    @Test
    fun `result title from the action overrides the semantic result`() {
        val result = action(semanticAction = SemanticAction.Delete, resultTitle = "Starting update")
            .genericActionResult(strings)

        assertTrue(result.success)
        assertEquals(TimelineIcon.GenericConfirmation, result.icon)
        assertEquals("Starting update", result.title)
    }
}
