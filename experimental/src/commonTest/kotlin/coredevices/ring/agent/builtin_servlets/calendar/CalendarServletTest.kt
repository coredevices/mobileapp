package coredevices.ring.agent.builtin_servlets.calendar

import coredevices.ring.agent.pebble_plugin.BuiltInServletPlugin
import io.rebble.libpebblecommon.plugin.PluginPermission
import io.rebble.libpebblecommon.plugin.PluginPermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CalendarServletTest {

    @Test
    fun isAPluginWhoseOnlyActionCreatesAnEventBehindTheCalendarWritePermission() {
        assertIs<BuiltInServletPlugin>(CalendarServlet)
        assertTrue(CalendarServlet.sources.isEmpty())
        assertEquals(
            listOf(CreateCalendarEventTool.TOOL_NAME),
            CalendarServlet.actions.map { it.name },
        )
        assertEquals(
            listOf(PluginPermission(PluginPermissions.WRITE_CALENDAR)),
            CalendarServlet.action(CreateCalendarEventTool.TOOL_NAME)!!.callerPermissions,
        )
    }
}
