package coredevices.ring.service.button

import com.russhwolf.settings.Settings
import coredevices.ring.database.Preferences
import coredevices.util.flow.mapState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal const val DEFAULT_BUTTON_MODE_ID = "default"

data class ButtonMode(
    val id: String,
    val name: String?,
    val number: Int,
    val overrides: Map<RingGesture, GestureDestination>,
)

data class ButtonModeState(
    val modes: List<ButtonMode>,
    val activeModeId: String,
    val defaultRoutes: Map<RingGesture, GestureDestination>,
    val routes: Map<RingGesture, GestureDestination>,
) {
    internal fun nextNumber(): Int {
        val used = modes.map { it.number }.toSet()
        return (1..(modes.size + 1)).first { it !in used }
    }
}

/**
 * The legacy per-gesture routes are the editable Default. Custom modes override individual gestures.
 */
class GestureRoutingPreferences(
    private val settings: Settings,
    prefs: Preferences,
) {
    companion object {
        private const val KEY_PREFIX = "ring_gesture_route_"
        private const val COMMAND_KEY_PREFIX = "ring_gesture_command_"
        private const val MODES_KEY = "ring_button_modes"
        private const val ACTIVE_MODE_KEY = "ring_button_active_mode"
        private const val MODE_CHANGED_AT_KEY = "ring_button_mode_changed_at"
        private const val LEGACY_LLM_MODE_KEY = "llm_mode"
        private const val LEGACY_LLM_MODE_LOCAL_ONLY = 1
        private const val LEGACY_LOCAL_LLM_SWITCH_KEY = "use_cactus_agent"
        private val modesJson = Json { ignoreUnknownKeys = true }
    }

    private val _modeState = MutableStateFlow(loadState(prefs))
    val modeState: StateFlow<ButtonModeState> = _modeState.asStateFlow()
    val routes = modeState.mapState { it.routes }

    private val _commands = MutableStateFlow(
        RingGesture.entries.associateWith { settings.getString(COMMAND_KEY_PREFIX + it.name, "") }
    )
    /** Text a gesture routed to [GestureDestination.AgentCommand] sends to the agent. */
    val commands = _commands.asStateFlow()

    fun commandFor(gesture: RingGesture): String = _commands.value[gesture].orEmpty()

    fun setCommand(gesture: RingGesture, command: String) {
        settings.putString(COMMAND_KEY_PREFIX + gesture.name, command)
        _commands.value = _commands.value + (gesture to command)
    }

    fun destinationFor(gesture: RingGesture): GestureDestination =
        routes.value[gesture] ?: GestureDestination.Nothing

    /** Destination for a recording produced by [gesture]. Unknown sequences and gestures that
     *  don't record (null included) fall back to the Index agent, as they always have. */
    fun recordingDestinationFor(gesture: RingGesture?): GestureDestination.Recording =
        gesture?.takeIf { it.kind == GestureKind.Recording }
            ?.let { destinationFor(it) } as? GestureDestination.Recording
            ?: GestureDestination.IndexAgent

    fun setRoute(gesture: RingGesture, destination: GestureDestination) =
        setRoutes(mapOf(gesture to destination))

    fun setRoutes(routes: Map<RingGesture, GestureDestination>) {
        routes.forEach { (gesture, destination) -> gesture.validate(destination) }
        save(_modeState.value, defaultChanges = routes)
    }

    fun createMode(name: String?) {
        val state = _modeState.value
        val mode = ButtonMode(Uuid.random().toString(), name.modeName(), state.nextNumber(), emptyMap())
        save(state, modes = state.modes + mode, activeModeId = mode.id)
    }

    fun selectMode(id: String, selectedAt: Instant = Clock.System.now()) {
        val state = _modeState.value
        if (id == DEFAULT_BUTTON_MODE_ID || state.modes.any { it.id == id }) {
            save(state, activeModeId = id, selectedAt = selectedAt)
        }
    }

    internal fun modeChangedSince(capturedAt: Instant): Boolean =
        settings.getLong(MODE_CHANGED_AT_KEY, Long.MIN_VALUE) >= capturedAt.toEpochMilliseconds()

    fun renameMode(id: String, name: String?) {
        editMode(id) { it.copy(name = name.modeName()) }
    }

    fun deleteMode(id: String) {
        val state = _modeState.value
        val modes = state.modes.filterNot { it.id == id }
        if (modes.size == state.modes.size) return
        save(
            state,
            modes = modes,
            activeModeId = if (state.activeModeId == id) DEFAULT_BUTTON_MODE_ID else state.activeModeId,
        )
    }

    fun setModeRoute(id: String, gesture: RingGesture, destination: GestureDestination?) {
        if (id == DEFAULT_BUTTON_MODE_ID) {
            if (destination != null) setRoute(gesture, destination)
            return
        }
        editMode(id) { mode ->
            val overrides = if (destination == null) {
                mode.overrides - gesture
            } else {
                gesture.validate(destination)
                mode.overrides + (gesture to destination)
            }
            mode.copy(overrides = overrides)
        }
    }

    private fun editMode(id: String, edit: (ButtonMode) -> ButtonMode) {
        val state = _modeState.value
        save(state, modes = state.modes.map { if (it.id == id) edit(it) else it })
    }

    /** Re-points matching Default routes and explicit overrides, including in inactive modes. */
    fun rerouteAll(from: GestureDestination, to: GestureDestination): Boolean {
        val state = _modeState.value
        val affectedDefaults = state.defaultRoutes.filterValues { it == from }
        if (affectedDefaults.isEmpty() && state.modes.none { from in it.overrides.values }) return false

        fun replacement(gesture: RingGesture): GestureDestination = to.also { gesture.validate(it) }
        val defaultChanges = affectedDefaults.mapValues { (gesture, _) -> replacement(gesture) }
        val modes = state.modes.map { mode ->
            mode.copy(overrides = mode.overrides.mapValues { (gesture, destination) ->
                if (destination == from) replacement(gesture) else destination
            })
        }
        save(state, defaultChanges = defaultChanges, modes = modes)
        return true
    }

    private fun save(
        state: ButtonModeState,
        defaultChanges: Map<RingGesture, GestureDestination> = emptyMap(),
        modes: List<ButtonMode> = state.modes,
        activeModeId: String = state.activeModeId,
        selectedAt: Instant? = null,
    ) {
        defaultChanges.forEach { (gesture, destination) ->
            settings.putString(KEY_PREFIX + gesture.name, destination.encode())
        }
        if (modes != state.modes) {
            settings.putString(MODES_KEY, modesJson.encodeToString(modes.map { mode ->
                StoredButtonMode(
                    mode.id, mode.name, mode.number,
                    mode.overrides.mapKeys { it.key.name }.mapValues { JsonPrimitive(it.value.encode()) },
                )
            }))
        }
        if (selectedAt != null || activeModeId != state.activeModeId) {
            settings.putLong(MODE_CHANGED_AT_KEY, (selectedAt ?: Clock.System.now()).toEpochMilliseconds())
        }
        if (activeModeId != state.activeModeId) settings.putString(ACTIVE_MODE_KEY, activeModeId)
        _modeState.value = buttonModeState(state.defaultRoutes + defaultChanges, modes, activeModeId)
    }

    private fun loadState(prefs: Preferences): ButtonModeState {
        val defaults = load(migratedRoutes(prefs.musicControlMode.value, prefs.secondaryMode.value))
        val modes = readString(MODES_KEY)?.let { raw ->
            decodeOrNull { modesJson.parseToJsonElement(raw) } as? JsonArray
        }?.mapNotNull { item ->
            val stored = decodeOrNull { modesJson.decodeFromJsonElement<StoredButtonMode>(item) }
            if (stored == null || Uuid.parseOrNull(stored.id) == null || stored.number < 1) {
                return@mapNotNull null
            }
            val overrides = RingGesture.entries.mapNotNull { gesture ->
                val value = (stored.overrides[gesture.name] as? JsonPrimitive)?.takeIf { it.isString }
                value?.content?.let(gesture::decodeRoute)?.let { gesture to it }
            }.toMap()
            ButtonMode(stored.id, stored.name.modeName(), stored.number, overrides)
        }?.distinctBy { it.id }.orEmpty()
        return buttonModeState(defaults, modes, readString(ACTIVE_MODE_KEY))
    }

    private fun readString(key: String): String? = try {
        settings.getStringOrNull(key)
    } catch (_: ClassCastException) {
        null
    }

    private fun load(defaults: Map<RingGesture, GestureDestination>): Map<RingGesture, GestureDestination> {
        val routes = RingGesture.entries.associateWith { gesture ->
            readString(KEY_PREFIX + gesture.name)
                ?.let(gesture::decodeRoute)
                ?: defaults.getValue(gesture)
        }
        return migrateLegacyLlmMode(routes)
    }

    /** The removed app-wide LLM mode becomes a route on every gesture that ran the Index agent:
     *  local-only to the local agent, anything else stays on the Index agent. One-shot: the
     *  legacy keys are cleared afterwards. */
    private fun migrateLegacyLlmMode(
        routes: Map<RingGesture, GestureDestination>,
    ): Map<RingGesture, GestureDestination> {
        val legacyMode = settings.getIntOrNull(LEGACY_LLM_MODE_KEY)
            ?: LEGACY_LLM_MODE_LOCAL_ONLY.takeIf { settings.getBoolean(LEGACY_LOCAL_LLM_SWITCH_KEY, false) }
        settings.remove(LEGACY_LLM_MODE_KEY)
        settings.remove(LEGACY_LOCAL_LLM_SWITCH_KEY)
        if (legacyMode != LEGACY_LLM_MODE_LOCAL_ONLY) return routes
        return routes.mapValues { (gesture, destination) ->
            if (destination != GestureDestination.IndexAgent) return@mapValues destination
            settings.putString(KEY_PREFIX + gesture.name, GestureDestination.LocalAgent.encode())
            GestureDestination.LocalAgent
        }
    }
}

@Serializable
private data class StoredButtonMode(
    val id: String,
    val name: String? = null,
    val number: Int,
    val overrides: Map<String, JsonElement> = emptyMap(),
)

private fun buttonModeState(
    defaults: Map<RingGesture, GestureDestination>,
    modes: List<ButtonMode>,
    activeId: String?,
): ButtonModeState {
    val active = modes.firstOrNull { it.id == activeId }
    return ButtonModeState(
        modes, active?.id ?: DEFAULT_BUTTON_MODE_ID, defaults,
        if (active == null) defaults else defaults + active.overrides,
    )
}

private fun String?.modeName(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private inline fun <T> decodeOrNull(decode: () -> T): T? = try {
    decode()
} catch (_: IllegalArgumentException) {
    null
}

private fun RingGesture.decodeRoute(raw: String): GestureDestination? =
    decodeDestination(raw)?.takeIf { accepts(it) }

private fun RingGesture.validate(destination: GestureDestination) {
    require(accepts(destination) && (destination !is GestureDestination.AgentPlugin || destination.providerId.isNotBlank())) {
        "$destination is not valid for $this"
    }
}

/** Routes to the removed MCP sandbox destination; they run the Index agent now. */
private const val LEGACY_SANDBOX_PREFIX = "mcp_sandbox:"
/** The removed cloud-only agent; the Index agent is cloud-first anyway. */
private const val LEGACY_REMOTE_AGENT = "remote_agent"
private const val AGENT_PLUGIN_PREFIX = "agent_plugin:"

private fun GestureDestination.encode(): String = when (this) {
    GestureDestination.PlayPause -> "play_pause"
    GestureDestination.NextTrack -> "next_track"
    GestureDestination.PreviousTrack -> "previous_track"
    GestureDestination.IndexAgent -> "index_agent"
    GestureDestination.LocalAgent -> "local_agent"
    GestureDestination.WebSearch -> "web_search"
    GestureDestination.WebhookOnly -> "webhook_only"
    is GestureDestination.AgentPlugin -> AGENT_PLUGIN_PREFIX + providerId
    GestureDestination.Webhook -> "webhook"
    GestureDestination.AgentCommand -> "agent_command"
    GestureDestination.Nothing -> "nothing"
}

private fun decodeDestination(raw: String): GestureDestination? = when {
    raw.startsWith(LEGACY_SANDBOX_PREFIX) || raw == LEGACY_REMOTE_AGENT -> GestureDestination.IndexAgent
    raw == "play_pause" -> GestureDestination.PlayPause
    raw == "next_track" -> GestureDestination.NextTrack
    raw == "previous_track" -> GestureDestination.PreviousTrack
    raw == "index_agent" -> GestureDestination.IndexAgent
    raw == "local_agent" -> GestureDestination.LocalAgent
    raw == "web_search" -> GestureDestination.WebSearch
    raw == "webhook_only" -> GestureDestination.WebhookOnly
    raw.startsWith(AGENT_PLUGIN_PREFIX) ->
        raw.removePrefix(AGENT_PLUGIN_PREFIX).takeIf { it.isNotBlank() }?.let { GestureDestination.AgentPlugin(it) }
    raw == "webhook" -> GestureDestination.Webhook
    raw == "agent_command" -> GestureDestination.AgentCommand
    raw == "nothing" -> GestureDestination.Nothing
    else -> null
}
