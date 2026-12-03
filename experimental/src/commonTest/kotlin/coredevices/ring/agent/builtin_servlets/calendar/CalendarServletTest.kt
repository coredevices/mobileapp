package coredevices.ring.agent.builtin_servlets.calendar

import coredevices.ring.agent.pebble_plugin.IndexServletPlugins
import io.rebble.libpebblecommon.plugin.PluginPermission
import io.rebble.libpebblecommon.plugin.PluginPermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CalendarServletTest {
    private val servlet = CalendarServlet(
        preferences = fakePreferences(),
        permissionRequester = fakePermissionRequester(),
        calendar = RecordingCalendar(),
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
        assertTrue(CALENDAR_PLUGIN_UUID in IndexServletPlugins.UUIDS)
    }
}
