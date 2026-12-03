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
        val preferences = fakePreferences(enabled = true)
        val calendars = listOf(calendar(1, "Work"), calendar(2, "Personal"))
        TargetCalendarSeeder(
            preferences,
            RecordingCalendar(calendars, calendars[1]),
            fakePermissionRequester(allows = true),
        ).seedIfNeeded()
        assertEquals(2, preferences.targetCalendar.value)
    }

    @Test
    fun fallsBackToFirstWritableCalendar() = runTest {
        val preferences = fakePreferences(enabled = true)
        val calendars = listOf(
            calendar(1, "Holidays", writable = false),
            calendar(2, "Personal"),
        )
        TargetCalendarSeeder(
            preferences,
            RecordingCalendar(calendars, calendars[0]),
            fakePermissionRequester(allows = true),
        ).seedIfNeeded()
        assertEquals(2, preferences.targetCalendar.value)
    }

    @Test
    fun leavesExistingTargetAlone() = runTest {
        val preferences = fakePreferences(enabled = true, target = 7)
        val calendars = listOf(calendar(1, "Work"))
        TargetCalendarSeeder(
            preferences,
            RecordingCalendar(calendars, calendars[0]),
            fakePermissionRequester(allows = true),
        ).seedIfNeeded()
        assertEquals(7, preferences.targetCalendar.value)
    }

    @Test
    fun skipsWhenNotConnected() = runTest {
        val calendars = listOf(calendar(1, "Work"))
        val disabled = fakePreferences(enabled = false)
        TargetCalendarSeeder(
            disabled,
            RecordingCalendar(calendars, calendars[0]),
            fakePermissionRequester(allows = true),
        ).seedIfNeeded()
        assertNull(disabled.targetCalendar.value)

        val noPermission = fakePreferences(enabled = true)
        TargetCalendarSeeder(
            noPermission,
            RecordingCalendar(calendars, calendars[0]),
            fakePermissionRequester(allows = false),
        ).seedIfNeeded()
        assertNull(noPermission.targetCalendar.value)
    }

    @Test
    fun skipsWhenNothingIsWritable() = runTest {
        val preferences = fakePreferences(enabled = true)
        val calendars = listOf(calendar(1, "Holidays", writable = false))
        TargetCalendarSeeder(
            preferences,
            RecordingCalendar(calendars, calendars[0]),
            fakePermissionRequester(allows = true),
        ).seedIfNeeded()
        assertNull(preferences.targetCalendar.value)
    }
}
