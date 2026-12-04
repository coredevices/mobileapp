package coredevices.ui

import io.rebble.libpebblecommon.database.entity.CalendarEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TargetCalendarDialogTest {
    private fun calendar(id: Int, name: String, writable: Boolean) = CalendarEntity(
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
    fun writableCalendarsComeFirstThenAlphabetical() {
        val ordered = orderCalendarsForPicker(
            listOf(
                calendar(1, "Holidays", writable = false),
                calendar(2, "work", writable = true),
                calendar(3, "Birthdays", writable = false),
                calendar(4, "Family", writable = true),
            )
        )
        assertEquals(listOf(4, 2, 3, 1), ordered.map { it.id })
    }

    @Test
    fun aValidWritableTargetStaysSelected() {
        val calendars = listOf(calendar(1, "Work", writable = true), calendar(2, "Personal", writable = true))

        assertEquals(2, validTargetSelection(2, calendars))
    }

    @Test
    fun aStaleTargetIsNotSelected() {
        assertNull(validTargetSelection(2, listOf(calendar(1, "Work", writable = true))))
    }

    @Test
    fun aReadOnlyTargetIsNotSelected() {
        assertNull(validTargetSelection(2, listOf(calendar(2, "Holidays", writable = false))))
    }

    @Test
    fun noTargetIsNotSelected() {
        assertNull(validTargetSelection(null, listOf(calendar(2, "Personal", writable = true))))
    }
}
