package coredevices.ring.agent.builtin_servlets.calendar

import coredevices.ring.agent.pebble_plugin.IndexServletPlugins
import io.rebble.libpebblecommon.plugin.PluginPermission
import io.rebble.libpebblecommon.plugin.PluginPermissions
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CalendarServletTest {
    private val calendar = RecordingCalendar()
    private val servlet = CalendarServlet(
        preferences = fakePreferences(target = 2),
        connected = flowOf(true),
        calendar = calendar,
    )

    @Test
    fun itsOnlyActionCreatesAnEventBehindTheCalendarWritePermission() {
        assertEquals(listOf(CreateCalendarEventTool.TOOL_NAME), servlet.actions.map { it.name })
        assertEquals(
            listOf(PluginPermission(PluginPermissions.WRITE_CALENDAR)),
            servlet.action(CreateCalendarEventTool.TOOL_NAME)!!.callerPermissions,
        )
        assertTrue(servlet.sources.isEmpty())
    }

    @Test
    fun theActionDescriptionIsForPeopleNotTheModel() {
        // The tool's own description is LLM routing rules; this one is shown in App Activity and
        // the plugin's capabilities.
        assertEquals(
            "Add an event to the calendar chosen in the app.",
            servlet.action(CreateCalendarEventTool.TOOL_NAME)!!.description,
        )
    }

    @Test
    fun itIsInBothListsThatRegisterItAndKeepItOutOfTheAgent() {
        assertTrue(CalendarServlet.NAME in IndexServletPlugins.SERVLETS)
        assertTrue(CalendarServlet.PLUGIN_UUID in IndexServletPlugins.UUIDS)
    }

    @Test
    fun aPluginCallRunsTheActionThroughToTheCalendar() = runTest {
        val result = servlet.invoke(
            CreateCalendarEventTool.TOOL_NAME,
            buildJsonObject {
                put("title", "Lunch")
                put("start_date_time_human", "tomorrow at 3pm")
            },
        )

        assertTrue(result.ok)
        assertEquals("Added to calendar", result.text)
        assertEquals("Lunch", calendar.created.single().second.title)
    }
}
