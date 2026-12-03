package coredevices.ring.agent.builtin_servlets.calendar

import io.rebble.libpebblecommon.database.entity.CalendarEntity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TargetCalendarSeederTest {
    private fun calendar(id: Int, name: String, writable: Boolean = true) = CalendarEntity(
        id = id,
        platformId = id.toString(),
        name = name,
        ownerName = "owner",
        ownerId = "owner",
        color = 0,
        enabled = true,
        writable = writable,
    )

    @Test
    fun seedsPlatformDefaultWhenWritable() = runTest {
        val calendars = listOf(calendar(1, "Work"), calendar(2, "Personal"))
        val calendar = RecordingCalendar(calendars, calendars[1])
        TargetCalendarSeeder(fakePreferences(), calendar, fakePermissionRequester())
            .seedIfNeeded()
        assertEquals(2, calendar.targetCalendar.value)
    }

    @Test
    fun fallsBackToFirstWritableCalendar() = runTest {
        val calendars = listOf(
            calendar(1, "Holidays", writable = false),
            calendar(2, "Personal"),
        )
        val calendar = RecordingCalendar(calendars, calendars[0])
        TargetCalendarSeeder(fakePreferences(), calendar, fakePermissionRequester())
            .seedIfNeeded()
        assertEquals(2, calendar.targetCalendar.value)
    }

    @Test
    fun leavesAValidTargetAlone() = runTest {
        val calendars = listOf(calendar(7, "Work"))
        val calendar = RecordingCalendar(calendars, calendars[0], target = 7)
        TargetCalendarSeeder(fakePreferences(), calendar, fakePermissionRequester())
            .seedIfNeeded()
        assertEquals(7, calendar.targetCalendar.value)
    }

    @Test
    fun leavesAnExistingTargetAloneEvenIfStale() = runTest {
        // Silently writing to another calendar would be worse; the picker shows it as unset.
        val calendars = listOf(calendar(1, "Work"))
        val calendar = RecordingCalendar(calendars, calendars[0], target = 7)
        TargetCalendarSeeder(fakePreferences(), calendar, fakePermissionRequester())
            .seedIfNeeded()
        assertEquals(7, calendar.targetCalendar.value)
    }

    @Test
    fun skipsWhenNotConnected() = runTest {
        val calendars = listOf(calendar(1, "Work"))
        val disabled = RecordingCalendar(calendars, calendars[0])
        TargetCalendarSeeder(fakePreferences(enabled = false), disabled, fakePermissionRequester())
            .seedIfNeeded()
        assertNull(disabled.targetCalendar.value)

        val noPermission = RecordingCalendar(calendars, calendars[0])
        TargetCalendarSeeder(fakePreferences(), noPermission, fakePermissionRequester(allows = false))
            .seedIfNeeded()
        assertNull(noPermission.targetCalendar.value)
    }

    @Test
    fun skipsWhenNothingIsWritable() = runTest {
        val calendars = listOf(calendar(1, "Holidays", writable = false))
        val calendar = RecordingCalendar(calendars, calendars[0])
        TargetCalendarSeeder(fakePreferences(), calendar, fakePermissionRequester())
            .seedIfNeeded()
        assertNull(calendar.targetCalendar.value)
    }
}
