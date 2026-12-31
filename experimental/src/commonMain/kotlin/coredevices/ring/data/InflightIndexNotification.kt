package coredevices.ring.data

import coredevices.mcp.data.SemanticResult
import coredevices.ring.service.recordings.button.WEBHOOK_DESTINATION
import kotlin.time.Duration
import kotlin.time.Instant

sealed interface InflightIndexNotification {
    val id: Int
    val pressedTimestamp: IndexTimestamp

    data class Transferring(
        override val id: Int,
        override val pressedTimestamp: IndexTimestamp
    ): InflightIndexNotification

    data class Transcribing(
        override val id: Int,
        override val pressedTimestamp: IndexTimestamp
    ): InflightIndexNotification

    data class AgentRunning(
        override val id: Int,
        override val pressedTimestamp: IndexTimestamp,
        val userText: String
    ): InflightIndexNotification {
        override fun toString(): String {
            return "AgentRunning(id=$id, pressedTimestamp=$pressedTimestamp, userText=<${userText.length} chars>)"
        }
    }

    data class AgentComplete(
        override val id: Int,
        override val pressedTimestamp: IndexTimestamp,
        val recordingId: Long,
        val userText: String,
        val pressToRXLatency: Duration?,
        val actionsTaken: List<SemanticResult>,
        val shortcutAction: NoteShortcutType,
        /** The agent's tagged answer, when it gave one. */
        val answer: String? = null,
    ): InflightIndexNotification {
        /** The webhook-only route delivered the recording; any reply is up to the user's endpoint. */
        val isWebhookDelivery: Boolean
            get() = (actionsTaken.lastOrNull() as? SemanticResult.ListItemCreation)?.destination == WEBHOOK_DESTINATION

        override fun toString(): String {
            return "AgentComplete(id=$id, pressedTimestamp=$pressedTimestamp, recordingId=$recordingId, userText=<${userText.length} chars>, pressToRXLatency=$pressToRXLatency, actionsTaken=<${actionsTaken.size}>, answer=<${answer?.length ?: 0} chars>, shortcutAction=$shortcutAction)"
        }
    }

    data class NoSpeech(
        override val id: Int,
        override val pressedTimestamp: IndexTimestamp
    ): InflightIndexNotification

    data class Error(
        override val id: Int,
        override val pressedTimestamp: IndexTimestamp,
        val message: String
    ): InflightIndexNotification
    data class Discarded(
        override val id: Int,
        override val pressedTimestamp: IndexTimestamp
    ): InflightIndexNotification
}

data class IndexTimestamp(
    val timestamp: Instant,
    val source: Source
) {
    enum class Source {
        RemoteDevice,
        LocalDevice
    }
}