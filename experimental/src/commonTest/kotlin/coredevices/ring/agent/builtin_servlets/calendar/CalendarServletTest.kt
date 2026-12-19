package coredevices.ring.agent.builtin_servlets.calendar

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CalendarServletTest {
    private fun servlet(connected: Boolean) =
        CalendarServlet(connected = flowOf(connected), calendar = RecordingCalendar(target = 2))

    @Test
    fun theCreateToolIsOfferedWhenConnected() = runTest {
        assertEquals(
            listOf(CreateCalendarEventTool.TOOL_NAME),
            servlet(connected = true).listTools().map { it.definition.name },
        )
    }

    @Test
    fun theCreateToolIsHiddenWhenNotConnected() = runTest {
        assertTrue(servlet(connected = false).listTools().isEmpty())
    }
}
