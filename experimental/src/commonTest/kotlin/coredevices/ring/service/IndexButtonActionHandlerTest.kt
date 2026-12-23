package coredevices.ring.service

import com.russhwolf.settings.MapSettings
import coredevices.ring.agent.pebble_plugin.FakePlugin
import coredevices.ring.agent.pebble_plugin.FakePlugins
import coredevices.ring.database.PreferencesImpl
import coredevices.ring.service.button.GestureDestination
import coredevices.ring.service.button.GestureRoutingPreferences
import coredevices.ring.service.button.RingGesture
import io.rebble.libpebblecommon.plugin.BuiltInPlugins
import io.rebble.libpebblecommon.plugin.SourceDeclaration
import io.rebble.libpebblecommon.plugin.SourceEnvelope
import io.rebble.libpebblecommon.plugin.SourceInstance
import io.rebble.libpebblecommon.plugin.SourceShapeNames
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IndexButtonActionHandlerTest {

    private val routing = GestureRoutingPreferences(MapSettings(), PreferencesImpl(MapSettings()))

    private val click = listOf(ButtonPress.Short)
    private val doubleClick = listOf(ButtonPress.Short, ButtonPress.Short)

    @Test
    fun musicRoutesMapToMediaActions() {
        routing.setRoute(RingGesture.Click, GestureDestination.PlayPause)
        routing.setRoute(RingGesture.DoubleClick, GestureDestination.NextTrack)

        assertEquals(ButtonAction.PlayPause, routing.buttonActionFor(click))
        assertEquals(ButtonAction.NextTrack, routing.buttonActionFor(doubleClick))
    }

    @Test
    fun webhookRouteCarriesTheGesture() {
        routing.setRoute(RingGesture.DoubleClick, GestureDestination.Webhook)

        assertEquals(ButtonAction.Webhook(RingGesture.DoubleClick), routing.buttonActionFor(doubleClick))
    }

    @Test
    fun agentCommandRouteCarriesTheTrimmedCommandAndSequence() {
        routing.setRoute(RingGesture.DoubleClick, GestureDestination.AgentCommand)
        routing.setCommand(RingGesture.DoubleClick, "  Unlock front door ")

        assertEquals(
            ButtonAction.AgentCommand(command = "Unlock front door", buttonSequence = "short short"),
            routing.buttonActionFor(doubleClick),
        )
    }

    @Test
    fun agentCommandRouteWithoutACommandDoesNothing() {
        routing.setRoute(RingGesture.Click, GestureDestination.AgentCommand)
        routing.setCommand(RingGesture.Click, "   ")

        assertNull(routing.buttonActionFor(click))
    }

    @Test
    fun nothingAndUnknownSequencesDoNothing() {
        routing.setRoute(RingGesture.Click, GestureDestination.Nothing)

        assertNull(routing.buttonActionFor(click))
        assertNull(routing.buttonActionFor(listOf(ButtonPress.Long, ButtonPress.Long)))
    }

    @Test
    fun recordingGesturesAreNotButtonActions() {
        routing.setRoute(RingGesture.Hold, GestureDestination.IndexAgent)

        assertNull(routing.buttonActionFor(listOf(ButtonPress.Long)))
    }

    @Test
    fun musicActionsFallBackWithoutTheMusicPlugin() = runTest {
        assertFalse(FakePlugins().controlMusic(ButtonAction.PlayPause))
    }

    @Test
    fun musicActionsFallBackWhenNoPlayerIsTargeted() = runTest {
        val music = musicPlugin(instances = emptyList())

        assertFalse(FakePlugins(music).controlMusic(ButtonAction.NextTrack))
        assertTrue(music.invoked.isEmpty())
    }

    @Test
    fun playPauseFallsBackOnAMalformedPlayingShape() = runTest {
        val music = musicPlugin(
            listOf(SourceInstance("track", mapOf("playing" to mapOf(SourceShapeNames.BOOLEAN to JsonPrimitive(true))))),
        )

        assertFalse(FakePlugins(music).controlMusic(ButtonAction.PlayPause))
        assertTrue(music.invoked.isEmpty())
    }

    @Test
    fun playPauseTogglesTheTargetedPlayer() = runTest {
        val playing = musicPlugin(listOf(track(playing = true)))
        val paused = musicPlugin(listOf(track(playing = false)))

        assertTrue(FakePlugins(playing).controlMusic(ButtonAction.PlayPause))
        assertTrue(FakePlugins(paused).controlMusic(ButtonAction.PlayPause))
        assertEquals(listOf("set_playing" to buildJsonObject { put("on", false) }), playing.invoked)
        assertEquals(listOf("set_playing" to buildJsonObject { put("on", true) }), paused.invoked)
    }

    @Test
    fun skipsGoToTheTargetedPlayer() = runTest {
        val music = musicPlugin(listOf(track(playing = true)))
        val plugins = FakePlugins(music)

        assertTrue(plugins.controlMusic(ButtonAction.NextTrack))
        assertTrue(plugins.controlMusic(ButtonAction.PreviousTrack))
        assertEquals(
            listOf("next_track" to JsonObject(emptyMap()), "previous_track" to JsonObject(emptyMap())),
            music.invoked,
        )
    }

    private fun musicPlugin(instances: List<SourceInstance>) = FakePlugin(
        pluginUuid = BuiltInPlugins.MUSIC,
        sources = listOf(SourceDeclaration("music", listOf("track"), mapOf("playing" to listOf(SourceShapeNames.BOOLEAN)))),
        envelope = SourceEnvelope(BuiltInPlugins.MUSIC.toString(), instances = instances),
    )

    private fun track(playing: Boolean) = SourceInstance(
        instanceId = "track",
        properties = mapOf("playing" to mapOf(SourceShapeNames.BOOLEAN to buildJsonObject { put("value", playing) })),
    )
}
