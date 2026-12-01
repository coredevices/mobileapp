package io.rebble.libpebblecommon.calendar

import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.database.entity.BaseAttribute
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.util.toProtocolNumber
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

private val event = CalendarEvent(
    id = "1",
    calendarId = "cal",
    title = "Meeting",
    description = "",
    location = null,
    startTime = Instant.fromEpochSeconds(1_700_000_000),
    endTime = Instant.fromEpochSeconds(1_700_003_600),
    allDay = false,
    attendees = emptyList(),
    recurs = false,
    reminders = emptyList(),
    availability = CalendarEvent.Availability.Busy,
    status = CalendarEvent.Status.Confirmed,
    baseEventId = "1",
)

private fun pinColors(color: Int, useCalendarColor: Boolean = true): Pair<UByte?, UByte?> {
    val calendar = CalendarEntity(
        platformId = "cal",
        name = "Work",
        ownerName = "Owner",
        ownerId = "source-1",
        color = color,
        enabled = true,
    )
    val attrs = event.toTimelinePin(calendar, supportsRsvpActions = false, useCalendarColor = useCalendarColor, strings = LibPebbleStrings())
        .content.attributes.filterIsInstance<BaseAttribute.ColorAttribute>()
    fun find(attr: TimelineAttribute) = attrs.find { it.attribute == attr }?.color?.toProtocolNumber()
    return find(TimelineAttribute.BackgroundColor) to find(TimelineAttribute.ForegroundColor)
}

private const val BLACK: UByte = 0xC0u
private const val WHITE: UByte = 0xFFu

class CalendarPinColorTest {
    @Test
    fun darkCalendarGetsWhiteText() {
        // Google "Blueberry" #3F51B5 -> nearest Pebble colour 0x5555AA (Liberty)
        assertEquals(0xD6u.toUByte() to WHITE, pinColors(0xFF3F51B5.toInt()))
    }

    @Test
    fun lightCalendarGetsBlackText() {
        // Google "Banana" #F6BF26 -> nearest Pebble colour 0xFFAA00 (Chrome Yellow)
        assertEquals(0xF8u.toUByte() to BLACK, pinColors(0xFFF6BF26.toInt()))
    }

    @Test
    fun noColorWhenDisabled() {
        assertEquals(null to null, pinColors(0xFF3F51B5.toInt(), useCalendarColor = false))
    }

    @Test
    fun noColorWhenCalendarColorUnknown() {
        assertNull(pinColors(0).first)
    }
}
