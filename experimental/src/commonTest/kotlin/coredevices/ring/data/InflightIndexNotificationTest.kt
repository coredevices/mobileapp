package coredevices.ring.data

import coredevices.mcp.data.SemanticResult
import coredevices.ring.service.recordings.button.WEBHOOK_DESTINATION
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class InflightIndexNotificationTest {
    @Test
    fun deliveredWebhookOnlyRecordingIsAWebhookDelivery() {
        assertTrue(complete(SemanticResult.ListItemCreation("Buy milk", destination = WEBHOOK_DESTINATION)).isWebhookDelivery)
    }

    @Test
    fun failuresAndOtherActionsAreNotWebhookDeliveries() {
        assertFalse(complete(SemanticResult.GenericFailure(userErrorMessage = "Couldn't reach the webhook")).isWebhookDelivery)
        assertFalse(complete(SemanticResult.ListItemCreation("Buy milk")).isWebhookDelivery)
        assertFalse(complete(SemanticResult.ListItemCreation("Buy milk", destination = "Notion")).isWebhookDelivery)
    }

    private fun complete(action: SemanticResult) = InflightIndexNotification.AgentComplete(
        id = 1,
        pressedTimestamp = IndexTimestamp(Instant.fromEpochSeconds(0), IndexTimestamp.Source.LocalDevice),
        recordingId = 1,
        userText = "Buy milk",
        pressToRXLatency = null,
        actionsTaken = listOf(action),
        shortcutAction = NoteShortcutType.SendToMe,
    )
}
