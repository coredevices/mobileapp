@file:OptIn(ExperimentalTime::class)

package coredevices.ring.agent.builtin_servlets.calendar

import coredevices.mcp.SessionContext
import coredevices.mcp.data.SemanticResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class CreateCalendarEventToolTest {

    private val tz = TimeZone.UTC
    // Fixed reference "now" so relative phrases resolve deterministically.
    private val now = Instant.parse("2026-06-17T12:00:00Z")

    private fun tool(
        calendar: RecordingCalendar = RecordingCalendar(target = 2),
        connected: Boolean = true,
    ) = CreateCalendarEventTool(
        calendar = calendar,
        connected = flowOf(connected),
    )

    private fun context(message: String?, directInvocation: Boolean) = SessionContext(
        timeBase = now,
        userMessageText = CompletableDeferred(message),
        directInvocation = directInvocation,
    )

    private val createEventArgs = """{"title": "Lunch", "start_date_time_human": "tomorrow at 3pm"}"""

    @Test
    fun defaultsEndToOneHourAfterStartWhenEndOmitted() {
        val (start, end) = CreateCalendarEventTool.resolveEventTimes("in 2 hours", null, null, tz, now)!!
        assertEquals(now + 2.hours, start)
        assertEquals(start + CreateCalendarEventTool.DEFAULT_DURATION, end)
    }

    @Test
    fun durationHumanResolvesRelativeToStart() {
        val (start, end) = CreateCalendarEventTool.resolveEventTimes("in 2 hours", null, "in 30 minutes", tz, now)!!
        assertEquals(now + 2.hours, start)
        assertEquals(start + 30.minutes, end)
    }

    @Test
    fun explicitEndTimeResolvesRelativeToStartDay() {
        // Start 2pm UTC today; end "at 5pm" must land on the start's day (relative to start, not now).
        val (start, end) = CreateCalendarEventTool.resolveEventTimes("at 2pm", "at 5pm", null, tz, now)!!
        assertEquals(Instant.parse("2026-06-17T14:00:00Z"), start)
        assertEquals(Instant.parse("2026-06-17T17:00:00Z"), end)
    }

    @Test
    fun durationTakesPrecedenceOverEndTime() {
        val (start, end) = CreateCalendarEventTool.resolveEventTimes("at 2pm", "at 5pm", "in 15 minutes", tz, now)!!
        assertEquals(start + 15.minutes, end)
    }

    @Test
    fun clampsEndNotAfterStartToDefaultDuration() {
        // end "at 2pm" relative to a 2pm start lands exactly on start -> clamp to default duration.
        val (start, end) = CreateCalendarEventTool.resolveEventTimes("at 2pm", "at 2pm", null, tz, now)!!
        assertTrue(end > start)
        assertEquals(start + CreateCalendarEventTool.DEFAULT_DURATION, end)
    }

    @Test
    fun returnsNullWhenStartUnparseable() {
        assertNull(CreateCalendarEventTool.resolveEventTimes("asdfqwer zzz", null, null, tz, now))
    }

    @Test
    fun dateOnlyStartsAreFlaggedAmbiguousButTimedOnesAreNot() {
        // Date with no time of day -> ambiguous (agent should make a note instead).
        assertTrue(CreateCalendarEventTool.isDateOnly("tomorrow", tz))
        assertTrue(CreateCalendarEventTool.isDateOnly("next Friday", tz))
        // A specific time of day -> not ambiguous.
        assertFalse(CreateCalendarEventTool.isDateOnly("tomorrow at 3pm", tz))
        assertFalse(CreateCalendarEventTool.isDateOnly("at 3pm", tz))
        assertFalse(CreateCalendarEventTool.isDateOnly("in 2 hours", tz))
    }

    @Test
    fun triggerGuardRequiresCalendarOrEventWord() {
        // Explicit mentions pass, in any case, singular or plural.
        assertTrue(CreateCalendarEventTool.mentionsCalendarOrEvent("add an event to my calendar for 3pm"))
        assertTrue(CreateCalendarEventTool.mentionsCalendarOrEvent("Create a CALENDAR entry"))
        assertTrue(CreateCalendarEventTool.mentionsCalendarOrEvent("put two events on Friday"))
        // MOB-8701: "schedule"/"create"/"time" phrasings must NOT trigger the tool.
        assertFalse(CreateCalendarEventTool.mentionsCalendarOrEvent("schedule time with Lincoln"))
        assertFalse(CreateCalendarEventTool.mentionsCalendarOrEvent("time at Lincoln"))
        assertFalse(CreateCalendarEventTool.mentionsCalendarOrEvent("schedule a meeting with Sam tomorrow"))
        assertFalse(CreateCalendarEventTool.mentionsCalendarOrEvent("create an appointment at 3pm"))
        // Substrings don't count ("eventually" is not "event").
        assertFalse(CreateCalendarEventTool.mentionsCalendarOrEvent("I'll eventually get to it"))
    }

    @Test
    fun triggerGuardFailsClosedWhenTranscriptUnavailable() {
        // A request we can't verify must not write to the calendar (agent falls back to a note).
        assertFalse(CreateCalendarEventTool.mentionsCalendarOrEvent(null))
        assertFalse(CreateCalendarEventTool.mentionsCalendarOrEvent(""))
        assertFalse(CreateCalendarEventTool.mentionsCalendarOrEvent("   "))
    }

    @Test
    fun triggerGuardAppliesToAgentCallsButNotDirectInvocations() {
        assertTrue(
            CreateCalendarEventTool.triggerGuardAllows("add an event to my calendar", directInvocation = false)
        )
        assertFalse(CreateCalendarEventTool.triggerGuardAllows(null, directInvocation = false))
        assertFalse(
            CreateCalendarEventTool.triggerGuardAllows("schedule a meeting", directInvocation = false)
        )
        // A plugin action is an explicit call from the user, so the wording isn't needed.
        assertTrue(CreateCalendarEventTool.triggerGuardAllows(null, directInvocation = true))
        assertTrue(
            CreateCalendarEventTool.triggerGuardAllows("schedule a meeting", directInvocation = true)
        )
    }

    @Test
    fun aPluginCallWithoutATranscriptCreatesTheEvent() = runTest {
        val calendar = RecordingCalendar(target = 2)

        val result = tool(calendar).call(
            createEventArgs,
            context(message = null, directInvocation = true),
        )

        val (calendarId, event) = calendar.created.single()
        assertEquals(2, calendarId)
        assertEquals("Lunch", event.title)
        assertEquals(1.hours, event.endTime - event.startTime)
        assertIs<SemanticResult.CalendarEventCreation>(result.semanticResult)
    }

    @Test
    fun anAgentCallWithoutTheWordCalendarWritesNothing() = runTest {
        val calendar = RecordingCalendar()

        val result = tool(calendar).call(
            createEventArgs,
            context(message = "schedule a meeting with Sam", directInvocation = false),
        )

        assertTrue(calendar.created.isEmpty())
        assertIs<SemanticResult.GenericFailure>(result.semanticResult)
    }

    @Test
    fun aDisconnectedCalendarWritesNothing() = runTest {
        val calendar = RecordingCalendar()

        val result = tool(calendar, connected = false).call(
            createEventArgs,
            context(message = null, directInvocation = true),
        )

        assertTrue(calendar.created.isEmpty())
        assertIs<SemanticResult.GenericFailure>(result.semanticResult)
    }

    @Test
    fun anUnsetTargetCalendarWritesNothing() = runTest {
        val calendar = RecordingCalendar(target = null)

        val result = tool(calendar).call(
            createEventArgs,
            context(message = null, directInvocation = true),
        )

        assertTrue(calendar.created.isEmpty())
        assertIs<SemanticResult.GenericFailure>(result.semanticResult)
    }

    @Test
    fun anAgentCallWithoutATargetIsRefusedEvenWhenADefaultExists() = runTest {
        val calendar = RecordingCalendar(target = null, default = calendarEntity(9))

        val result = tool(calendar).call(
            createEventArgs,
            context(message = null, directInvocation = true),
        )

        assertTrue(calendar.created.isEmpty())
        assertIs<SemanticResult.GenericFailure>(result.semanticResult)
    }

    @Test
    fun anAgentCallWithAStaleTargetRefuses() = runTest {
        val calendar = RecordingCalendar(target = 5, calendars = listOf(calendarEntity(3)))

        val result = tool(calendar).call(
            createEventArgs,
            context(message = null, directInvocation = true),
        )

        assertTrue(calendar.created.isEmpty())
        assertIs<SemanticResult.GenericFailure>(result.semanticResult)
    }
}
