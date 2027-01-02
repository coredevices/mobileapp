package coredevices.ring.service.button

import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.Settings
import coredevices.ring.database.PreferencesImpl
import coredevices.ring.external.indexwebhook.IndexWebhookConfig
import coredevices.ring.external.indexwebhook.IndexWebhookPreferences
import coredevices.ring.service.ButtonAction
import coredevices.ring.service.buttonActionFor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ButtonModeTest {
    @Test
    fun legacyAndStoredRoutesRemainTheEditableDefault() {
        val settings = MapSettings(
            "music_control_mode" to 1,
            "ring_secondary_mode" to 2,
            "llm_mode" to 1,
            "ring_gesture_route_DoubleClick" to "previous_track",
        )
        val routing = routing(settings)
        assertEquals(DEFAULT_BUTTON_MODE_ID, routing.modeState.value.activeModeId)
        assertTrue(routing.modeState.value.modes.isEmpty())
        val migrated = mapOf(
            RingGesture.Click to GestureDestination.PlayPause,
            RingGesture.DoubleClick to GestureDestination.PreviousTrack,
            RingGesture.TripleClick to GestureDestination.Nothing,
            RingGesture.Hold to GestureDestination.LocalAgent,
            RingGesture.ClickHold to GestureDestination.WebhookOnly,
        )
        assertEquals(migrated, routing.modeState.value.defaultRoutes)
        assertEquals(migrated, routing.routes.value)
        assertFalse(settings.hasKey("llm_mode"))

        routing.createMode("Walk")
        val walk = routing.modeState.value.activeModeId
        routing.setModeRoute(walk, RingGesture.Hold, GestureDestination.Nothing)
        routing.setRoutes(mapOf(RingGesture.Hold to GestureDestination.IndexAgent))
        routing.setModeRoute(DEFAULT_BUTTON_MODE_ID, RingGesture.Click, GestureDestination.NextTrack)
        routing.setModeRoute(DEFAULT_BUTTON_MODE_ID, RingGesture.Click, null)
        assertEquals(GestureDestination.Nothing, routing.recordingDestinationFor(RingGesture.Hold))
        assertEquals(GestureDestination.NextTrack, routing.destinationFor(RingGesture.Click))

        val reloaded = routing(settings)
        assertEquals(walk, reloaded.modeState.value.activeModeId)
        reloaded.selectMode(DEFAULT_BUTTON_MODE_ID)
        assertEquals(GestureDestination.IndexAgent, reloaded.recordingDestinationFor(RingGesture.Hold))
        assertEquals("index_agent", settings.getStringOrNull("ring_gesture_route_Hold"))
        assertEquals("next_track", settings.getStringOrNull("ring_gesture_route_Click"))
    }

    @Test
    fun walkSwitchImmediatelyResolvesAllFiveGesturesAndPersistsSparseOverrides() {
        val settings = MapSettings()
        val routing = routing(settings)
        routing.setRoute(RingGesture.Hold, GestureDestination.Nothing)
        routing.setRoute(RingGesture.ClickHold, GestureDestination.WebhookOnly)
        routing.createMode("Walk")
        val walk = routing.modeState.value.modes.single()
        val overrides = mapOf(
            RingGesture.Click to GestureDestination.PlayPause,
            RingGesture.DoubleClick to GestureDestination.NextTrack,
            RingGesture.TripleClick to GestureDestination.PreviousTrack,
            RingGesture.Hold to GestureDestination.Nothing,
        )
        overrides.forEach { (gesture, destination) -> routing.setModeRoute(walk.id, gesture, destination) }
        routing.setRoute(RingGesture.Hold, GestureDestination.IndexAgent)
        routing.selectMode(DEFAULT_BUTTON_MODE_ID)
        assertEquals(routing.modeState.value.defaultRoutes, routing.routes.value)
        routing.selectMode(walk.id)
        assertEquals(routing.modeState.value.defaultRoutes + overrides, routing.routes.value)
        assertEquals(ButtonAction.PlayPause, routing.buttonActionFor(RingGesture.Click.sequence))
        assertEquals(ButtonAction.NextTrack, routing.buttonActionFor(RingGesture.DoubleClick.sequence))
        assertEquals(ButtonAction.PreviousTrack, routing.buttonActionFor(RingGesture.TripleClick.sequence))
        assertEquals(GestureDestination.Nothing, routing.recordingDestinationFor(RingGesture.Hold))
        assertEquals(GestureDestination.WebhookOnly, routing.recordingDestinationFor(RingGesture.ClickHold))

        val reloaded = routing(settings)
        assertEquals(walk.id, reloaded.modeState.value.activeModeId)
        assertEquals(walk.copy(overrides = overrides), reloaded.modeState.value.modes.single())
        reloaded.setModeRoute(walk.id, RingGesture.Hold, null)
        assertEquals(GestureDestination.IndexAgent, reloaded.recordingDestinationFor(RingGesture.Hold))
        assertFalse(routing(settings).modeState.value.modes.single().overrides.containsKey(RingGesture.Hold))
    }

    @Test
    fun inactiveAndStaleEditorsCannotChangeTheActiveModeOrItsRoutes() {
        val settings = MapSettings()
        val routing = routing(settings)
        routing.createMode("  ")
        val first = routing.modeState.value.modes.single()
        routing.createMode("Desk")
        val second = routing.modeState.value.modes.last()
        routing.createMode("Gym")
        val third = routing.modeState.value.modes.last()
        assertNull(first.name)
        assertEquals(4, setOf(DEFAULT_BUTTON_MODE_ID, first.id, second.id, third.id).size)
        assertEquals(listOf(1, 2, 3), routing.modeState.value.modes.map { it.number })

        routing.selectMode(second.id)
        val deskRoutes = routing.routes.value
        routing.renameMode(first.id, "  Walk ")
        routing.setModeRoute(first.id, RingGesture.Click, GestureDestination.AgentCommand)
        val persisted = routing(settings).modeState.value.modes
        assertEquals(listOf("Walk", "Desk", "Gym"), persisted.map { it.name })
        assertEquals(listOf(first.id, second.id, third.id), persisted.map { it.id })
        assertEquals(second.id, routing.modeState.value.activeModeId)
        assertEquals(deskRoutes, routing.routes.value)
        routing.deleteMode(first.id)
        routing.setModeRoute(first.id, RingGesture.Hold, GestureDestination.PlayPause)
        routing.renameMode(first.id, "Stale")
        routing.selectMode(first.id)
        routing.deleteMode(DEFAULT_BUTTON_MODE_ID)
        assertEquals(second.id, routing.modeState.value.activeModeId)
        assertEquals(listOf(second, third), routing(settings).modeState.value.modes)
        assertEquals(deskRoutes, routing.routes.value)

        routing.deleteMode(second.id)
        assertEquals(DEFAULT_BUTTON_MODE_ID, routing.modeState.value.activeModeId)
        assertEquals(routing.modeState.value.defaultRoutes, routing.routes.value)
        assertEquals(routing.modeState.value, routing(settings).modeState.value)
    }

    @Test
    fun corruptModeValuesFallBackWithoutLosingValidRoutes() {
        val id = "550e8400-e29b-41d4-a716-446655440000"
        val settings = MapSettings(
            "ring_button_active_mode" to id,
            "ring_gesture_route_Click" to "play_pause",
            "ring_button_modes" to """
                [false, {"id":"$id","number":1,"overrides":{
                    "Click":"index_agent","DoubleClick":42,"TripleClick":"previous_track",
                    "Hold":"agent_plugin:","ClickHold":"retired_route","FutureGesture":"play_pause"
                }}]
            """.trimIndent(),
        )
        val loaded = routing(settings).modeState.value
        assertEquals(id, loaded.activeModeId)
        val valid = mapOf<RingGesture, GestureDestination>(RingGesture.TripleClick to GestureDestination.PreviousTrack)
        assertEquals(valid, loaded.modes.single().overrides)
        assertEquals(loaded.defaultRoutes + valid, loaded.routes)

        settings.putString("ring_button_active_mode", "missing")
        val unknownSelection = routing(settings).modeState.value
        assertEquals(DEFAULT_BUTTON_MODE_ID, unknownSelection.activeModeId)
        assertEquals(loaded.modes, unknownSelection.modes)
        assertEquals(loaded.defaultRoutes, unknownSelection.routes)

        settings.putString("ring_button_modes", "{")
        settings.putString("ring_button_active_mode", id)
        val brokenList = routing(settings).modeState.value
        assertEquals(DEFAULT_BUTTON_MODE_ID, brokenList.activeModeId)
        assertTrue(brokenList.modes.isEmpty())
        assertEquals(loaded.defaultRoutes, brokenList.routes)
    }

    @Test
    fun globalRerouteValidatesInactiveOverridesBeforeChangingAnyRoute() {
        val settings = MapSettings()
        val routing = routing(settings)
        routing.setRoute(RingGesture.Click, GestureDestination.Nothing)
        routing.createMode("Inactive")
        val inactive = routing.modeState.value.activeModeId
        routing.setModeRoute(inactive, RingGesture.Hold, GestureDestination.Nothing)
        routing.createMode("Active")
        val before = routing.modeState.value

        assertFailsWith<IllegalArgumentException> {
            routing.rerouteAll(GestureDestination.Nothing, GestureDestination.PlayPause)
        }
        assertEquals(before, routing.modeState.value)
        assertEquals(before, routing(settings).modeState.value)
        assertTrue(routing.rerouteAll(GestureDestination.Nothing, GestureDestination.Nothing))

        val plugin = GestureDestination.AgentPlugin("plugin:former")
        routing.setModeRoute(inactive, RingGesture.Hold, plugin)
        assertTrue(routing.rerouteAll(plugin, GestureDestination.IndexAgent))
        assertFalse(routing.rerouteAll(plugin, GestureDestination.IndexAgent))
        assertTrue(routing.rerouteAll(GestureDestination.IndexAgent, GestureDestination.LocalAgent))
        val reloaded = routing(settings)
        assertEquals(before.activeModeId, reloaded.modeState.value.activeModeId)
        assertEquals(GestureDestination.LocalAgent, reloaded.recordingDestinationFor(RingGesture.Hold))
        assertEquals(
            mapOf(RingGesture.Hold to GestureDestination.LocalAgent),
            reloaded.modeState.value.modes.first().overrides,
        )
        assertTrue(reloaded.modeState.value.modes.last().overrides.isEmpty())
    }

    @Test
    fun switchingAndDeletingModesLeaveSharedCommandsAndWebhooksAlone() {
        val stored = MapSettings()
        val writes = mutableListOf<String>()
        val settings = object : Settings by stored {
            override fun putString(key: String, value: String) {
                writes += key
                stored.putString(key, value)
            }

            override fun remove(key: String) {
                writes += key
                stored.remove(key)
            }
        }
        val click = RingGesture.Click
        val config = IndexWebhookConfig(url = "https://example.test/button", clickPayload = "walk", saved = true)
        val routing = routing(settings)
        IndexWebhookPreferences(settings).setConfig(click, config)
        routing.setRoute(click, GestureDestination.AgentCommand)
        routing.setCommand(click, "Start a walk")
        routing.createMode("Walk")
        val walk = routing.modeState.value.activeModeId
        routing.setModeRoute(walk, click, GestureDestination.Webhook)
        writes.clear()

        routing.selectMode(DEFAULT_BUTTON_MODE_ID)
        assertEquals(ButtonAction.AgentCommand("Start a walk", "short"), routing.buttonActionFor(click.sequence))
        routing.selectMode(walk)
        assertEquals(ButtonAction.Webhook(click), routing.buttonActionFor(click.sequence))
        assertEquals(List(2) { "ring_button_active_mode" }, writes)
        assertEquals("Start a walk", routing(stored).commandFor(click))
        assertEquals(config, IndexWebhookPreferences(stored).configFor(click))

        writes.clear()
        routing.deleteMode(walk)
        assertEquals(setOf("ring_button_modes", "ring_button_active_mode"), writes.toSet())
        val reloaded = routing(stored)
        assertEquals(ButtonAction.AgentCommand("Start a walk", "short"), reloaded.buttonActionFor(click.sequence))
        assertEquals(config, IndexWebhookPreferences(stored).configFor(click))
    }

    private fun routing(settings: Settings): GestureRoutingPreferences =
        GestureRoutingPreferences(settings, PreferencesImpl(settings))
}
