package coredevices.ring.agent.pebble_plugin

import coredevices.ring.agent.builtin_servlets.clock.CLOCK_PLUGIN_UUID
import io.rebble.libpebblecommon.plugin.ActionDeclaration
import io.rebble.libpebblecommon.plugin.BuiltInPlugins
import io.rebble.libpebblecommon.plugin.CREATE_CALENDAR_EVENT_ACTION
import io.rebble.libpebblecommon.plugin.SourceDeclaration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class PluginActionsTest {
    private val things = FakePlugin(
        actions = listOf(ActionDeclaration(name = "create_todo"), ActionDeclaration(name = "create_note")),
        name = "Things",
        pluginUuid = Uuid.parse("00000000-0000-0000-0003-CAFE00000001"),
    ).metadata
    private val notes = FakePlugin(
        actions = listOf(ActionDeclaration(name = "create_note"), ActionDeclaration(name = "create_reminder")),
        name = "Notes",
        pluginUuid = Uuid.parse("00000000-0000-0000-0003-CAFE00000002"),
    ).metadata
    private val claude = FakePlugin(
        actions = listOf(ActionDeclaration(name = "send_to_agent")),
        name = "Claude",
        pluginUuid = Uuid.parse("00000000-0000-0000-0003-CAFE00000005"),
    ).metadata
    private val music = FakePlugin(
        actions = listOf(ActionDeclaration(name = "next")),
        name = "Music",
        pluginUuid = Uuid.parse("00000000-0000-0000-0003-CAFE00000003"),
    ).metadata
    private val weather = FakePlugin(
        name = "Weather",
        pluginUuid = Uuid.parse("00000000-0000-0000-0003-CAFE00000004"),
        sources = listOf(
            SourceDeclaration(category = "weather", items = listOf("current", "forecast")),
            SourceDeclaration(category = "air", items = listOf("quality")),
        ),
    ).metadata
    private val empty = FakePlugin(name = "Empty").metadata
    private val watchSettings = FakePlugin(
        actions = listOf(ActionDeclaration(name = "set_on")),
        name = "Watch Settings",
        pluginUuid = BuiltInPlugins.WATCH_SETTINGS,
    ).metadata
    private val watchState = FakePlugin(
        actions = listOf(ActionDeclaration(name = "launch_app")),
        name = "Watch State",
        pluginUuid = BuiltInPlugins.WATCH_STATE,
    ).metadata
    private val notifications = FakePlugin(
        actions = listOf(ActionDeclaration(name = "reply")),
        name = "Notifications",
        pluginUuid = BuiltInPlugins.NOTIFICATIONS,
    ).metadata
    private val clock = FakePlugin(
        actions = listOf(ActionDeclaration(name = "set_alarm")),
        name = "Timers & Alarms",
        pluginUuid = CLOCK_PLUGIN_UUID,
    ).metadata

    @Test
    fun `destination actions are not agent actions, but send_to_agent is`() {
        assertEquals(listOf("create_todo"), things.agentActions().map { it.name })
        assertEquals(emptyList(), notes.agentActions())
        assertEquals(listOf("send_to_agent"), claude.agentActions().map { it.name })
    }

    @Test
    fun `sources are listed as category slash item paths`() {
        assertEquals(listOf("weather/current", "weather/forecast", "air/quality"), weather.agentSources())
        assertEquals(emptyList(), things.agentSources())
    }

    @Test
    fun `a plugin offers a grant only when it declares something for it`() {
        assertTrue(things.offers(PluginGrant.Actions))
        assertFalse(things.offers(PluginGrant.Sources))
        assertTrue(weather.offers(PluginGrant.Sources))
        assertFalse(weather.offers(PluginGrant.Actions))
        assertFalse(notes.offers(PluginGrant.Actions))
    }

    @Test
    fun `only plugins with actions or sources reach the agent list`() {
        assertEquals(listOf(things, weather, music), listOf(things, weather, notes, music, empty).forAgent())
    }

    @Test
    fun `the servlet plugins never reach the agent list, which has them as servlets`() {
        assertTrue(clock.offers(PluginGrant.Actions))
        assertEquals(listOf(things), listOf(clock, things).forAgent())
    }

    @Test
    fun `each grant only includes plugins that offer it`() {
        val all = listOf(things, weather, notes, music)
        assertEquals(listOf(things, music), all.withGrant(PluginGrant.Actions, emptySet()))
        assertEquals(listOf(weather), all.withGrant(PluginGrant.Sources, emptySet()))
    }

    @Test
    fun `plugins the user switched off are left out of that grant only`() {
        val all = listOf(things, weather, notes, music)
        val disabled = setOf(things.pluginUuid, weather.pluginUuid)
        assertEquals(listOf(music), all.withGrant(PluginGrant.Actions, disabled))
        assertEquals(emptyList(), all.withGrant(PluginGrant.Sources, disabled))
        assertEquals(listOf(weather), all.withGrant(PluginGrant.Sources, setOf(things.pluginUuid)))
    }

    @Test
    fun `watch plugins drop out while no watch is paired`() {
        val all = listOf(things, watchSettings, music, watchState, notifications)
        assertTrue(watchSettings.needsWatch())
        assertTrue(notifications.needsWatch())
        assertFalse(things.needsWatch())
        assertEquals(listOf(things, music), all.forWatchPaired(watchPaired = false))
        assertEquals(all, all.forWatchPaired(watchPaired = true))
    }

    @Test
    fun `the calendar plugin keeps its sources but not its write action for the agent`() {
        val calendar = FakePlugin(
            actions = listOf(ActionDeclaration(name = CREATE_CALENDAR_EVENT_ACTION)),
            name = "Calendar",
            pluginUuid = BuiltInPlugins.CALENDAR,
            sources = listOf(SourceDeclaration(category = "calendar", items = listOf("event"))),
        ).metadata

        assertEquals(emptyList(), calendar.agentActions())
        assertFalse(calendar.offers(PluginGrant.Actions))
        assertTrue(calendar.offers(PluginGrant.Sources))
        assertEquals(listOf("calendar/event"), calendar.agentSources())
    }

    @Test
    fun `only the calendar action the servlet replaces is hidden from the agent`() {
        val calendar = FakePlugin(
            actions = listOf(
                ActionDeclaration(name = CREATE_CALENDAR_EVENT_ACTION),
                ActionDeclaration(name = "list_calendar_events"),
            ),
            name = "Calendar",
            pluginUuid = BuiltInPlugins.CALENDAR,
            sources = listOf(SourceDeclaration(category = "calendar", items = listOf("event"))),
        ).metadata

        assertEquals(listOf("list_calendar_events"), calendar.agentActions().map { it.name })
        assertTrue(calendar.offers(PluginGrant.Actions))
        assertTrue(calendar.offers(PluginGrant.Sources))
    }
}
