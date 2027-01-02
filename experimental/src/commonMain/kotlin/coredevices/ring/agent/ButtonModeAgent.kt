package coredevices.ring.agent

import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.index_button_mode_activated
import coreapp.ring.generated.resources.index_button_mode_active
import coreapp.ring.generated.resources.index_button_mode_ambiguous
import coreapp.ring.generated.resources.index_button_mode_command
import coreapp.ring.generated.resources.index_button_mode_command_back
import coreapp.ring.generated.resources.index_button_mode_command_named
import coreapp.ring.generated.resources.index_button_mode_skipped
import coreapp.ring.generated.resources.index_button_mode_unknown
import coreapp.ring.generated.resources.settings_button_mode_default
import coredevices.indexai.agent.Agent
import coredevices.indexai.data.entity.ConversationMessageDocument
import coredevices.indexai.data.entity.MessageRole
import coredevices.indexai.data.entity.MessageTag
import coredevices.mcp.SessionContext
import coredevices.mcp.client.McpSession
import coredevices.ring.service.button.ButtonMode
import coredevices.ring.service.button.DEFAULT_BUTTON_MODE_ID
import coredevices.ring.service.button.GestureRoutingPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class ButtonModeAgent private constructor(
    private val name: String,
    private val defaultName: String,
    private val routing: GestureRoutingPreferences,
) : Agent by CaptureOnlyAgent() {
    override val label = "Button mode"

    companion object {
        private val whitespace = Regex("\\s+")
        private val commands = listOf(
            Res.string.index_button_mode_command,
            Res.string.index_button_mode_command_named,
            Res.string.index_button_mode_command_back,
        )

        suspend fun forCommand(
            text: String,
            routing: GestureRoutingPreferences,
            commandString: suspend (StringResource) -> String,
        ): ButtonModeAgent? {
            val phrase = text.normalized()
            for (command in commands) {
                val parts = commandString(command).normalized().split("%1\$s")
                if (parts.size != 2 || parts.all { it.isBlank() }) continue
                val (prefix, suffix) = parts
                if (phrase.length <= prefix.length + suffix.length ||
                    !phrase.startsWith(prefix, ignoreCase = true) || !phrase.endsWith(suffix, ignoreCase = true)
                ) continue
                val name = phrase.substring(prefix.length, phrase.length - suffix.length).trim()
                if (name.isEmpty()) continue
                val defaultName = commandString(Res.string.settings_button_mode_default)
                // Only an explicit single-name request can claim an unknown mode.
                if (name.equals(defaultName, ignoreCase = true) || routing.modeState.value.modes.any { it.matches(name) } ||
                    (command == Res.string.index_button_mode_command && ' ' !in name)
                ) return ButtonModeAgent(name, defaultName, routing)
            }
            return null
        }

        private fun String.normalized() =
            trim().trimEnd('.', '!', '?', '。', '！', '？').trimEnd().replace(whitespace, " ")

        private fun ButtonMode.matches(requested: String) =
            (name?.replace(whitespace, " ") ?: number.toString()).equals(requested, ignoreCase = true)
    }

    override suspend fun send(
        input: String,
        mcpSession: McpSession,
        sessionContext: SessionContext,
        includePromptsFromMcps: Map<String, Set<String>>,
        skipToolExecution: Boolean,
    ) {
        addMessage(ConversationMessageDocument(role = MessageRole.user, content = input))
        val (response, target) = withContext(Dispatchers.Main.immediate) {
            switchMode(sessionContext.timeBase, skipToolExecution, Clock.System.now())
        }
        addMessage(
            ConversationMessageDocument(
                role = MessageRole.assistant,
                content = getString(response, target),
                messageTags = listOf(MessageTag.AnswerResponse()),
            )
        )
    }

    internal fun switchMode(
        capturedAt: Instant?,
        skipToolExecution: Boolean,
        now: Instant,
    ): Pair<StringResource, String> {
        val state = routing.modeState.value
        val id: String
        val target: String
        if (name.equals(defaultName, ignoreCase = true)) {
            id = DEFAULT_BUTTON_MODE_ID
            target = defaultName
        } else {
            val matches = state.modes.filter { it.matches(name) }
            if (matches.isEmpty()) return Res.string.index_button_mode_unknown to name
            val mode = matches.singleOrNull() ?: return Res.string.index_button_mode_ambiguous to name
            id = mode.id
            target = mode.name ?: name
        }
        // A delayed transfer or retry must not undo a more recent selection.
        if (skipToolExecution || capturedAt == null || routing.modeChangedSince(capturedAt) ||
            now - capturedAt !in Duration.ZERO..2.minutes
        ) return Res.string.index_button_mode_skipped to target
        routing.selectMode(id, capturedAt)
        val response = if (state.activeModeId == id) Res.string.index_button_mode_active else Res.string.index_button_mode_activated
        return response to target
    }
}
