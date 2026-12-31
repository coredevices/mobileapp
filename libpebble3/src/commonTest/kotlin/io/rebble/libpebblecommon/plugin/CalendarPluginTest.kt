package io.rebble.libpebblecommon.plugin

import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.calendar.CalendarEvent
import io.rebble.libpebblecommon.calendar.NewCalendarEvent
import io.rebble.libpebblecommon.calendar.SystemCalendar
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.TimeProvider
import io.rebble.libpebblecommon.database.dao.CalendarDao
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

private val NOW = Instant.fromEpochSeconds(1_700_000_000)

private fun entry(
    title: String,
    startsInHours: Long,
    durationHours: Long = 1,
    calendarName: String = "Work",
) = EventInCalendar(
    event = CalendarEvent(
        id = title,
        calendarId = "cal",
        title = title,
        description = "",
        location = null,
        startTime = NOW + startsInHours.hours,
        endTime = NOW + (startsInHours + durationHours).hours,
        allDay = false,
        attendees = emptyList(),
        recurs = false,
        reminders = emptyList(),
        availability = CalendarEvent.Availability.Busy,
        status = CalendarEvent.Status.Confirmed,
        baseEventId = title,
    ),
    calendarName = calendarName,
)

private class TestCalendar(private val events: List<CalendarEvent>) : SystemCalendar, CalendarDao {
    private val calendars = listOf(
        CalendarEntity(platformId = "cal", name = "Work", ownerName = "", ownerId = "", color = 0, enabled = true)
    )

    override fun getFlow() = flowOf(calendars)
    override suspend fun getAll() = calendars
    override suspend fun getCalendars() = calendars
    override suspend fun getCalendarEvents(calendar: CalendarEntity, startDate: Instant, endDate: Instant) = events
    override fun hasPermission() = true
    override fun registerForCalendarChanges() = null
    override fun supportsPinActions() = false
    override suspend fun defaultCalendarPlatformId() = null
    override suspend fun createEvent(calendarId: String, event: NewCalendarEvent): String? =
        error("Unexpected write")
    override suspend fun enableSyncForCalendar(calendar: CalendarEntity): Unit = error("Unexpected write")
    override suspend fun insertOrReplace(calendar: CalendarEntity): Unit = error("Unexpected write")
    override suspend fun update(calendar: CalendarEntity): Unit = error("Unexpected write")
    override suspend fun delete(calendar: CalendarEntity): Unit = error("Unexpected write")
    override suspend fun setEnabled(calendarId: Int, enabled: Boolean): Unit = error("Unexpected write")
    override suspend fun setIconCode(calendarId: Int, iconCode: String?): Unit = error("Unexpected write")
}

class CalendarPluginTest {

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun liveSubscriptionSkipsAllDayEventsBeforeLimitingOnlyWhenEnabled() = runTest {
        val calendar = TestCalendar(listOf(
            entry("Holiday", startsInHours = -2, durationHours = 24).event.copy(allDay = true),
            entry("Standup", startsInHours = 1).event,
        ))
        val defaults = LibPebbleConfig()
        val config = MutableStateFlow(defaults)
        val plugin = CalendarPlugin(
            systemCalendar = calendar,
            calendarDao = calendar,
            timeProvider = object : TimeProvider { override fun now() = NOW },
            watchConfig = WatchConfigFlow(config),
        )
        val names = mutableListOf<String>()
        plugin.observe(CalendarPlugin.CATEGORY, CalendarPlugin.ITEM_EVENT, null, null, limit = 1)
            .onEach { envelope ->
                val instance = envelope.instances.single()
                assertEquals("0", instance.instanceId)
                val name = instance.properties.getValue(SourceInstance.PROPERTY_NAME)
                names += name.getValue(SourceShapeNames.SHORT_TEXT)
                    .jsonObject.getValue("text").jsonPrimitive.content
            }.launchIn(backgroundScope)

        runCurrent()
        assertEquals(listOf("Holiday"), names)
        config.value = defaults.copy(
            watchConfig = defaults.watchConfig.copy(calendarPluginHideAllDayEvents = true)
        )
        runCurrent()
        assertEquals(listOf("Holiday", "Standup"), names)
        config.value = defaults
        runCurrent()
        assertEquals(listOf("Holiday", "Standup", "Holiday"), names)
    }

    @Test
    fun eventsAreOrderedByStartTimeAcrossCalendars() {
        val ordered = listOf(
            entry("Standup", startsInHours = 3, calendarName = "Work"),
            entry("Dentist", startsInHours = 1, calendarName = "Personal"),
        ).upcoming(NOW, limit = 10)

        assertEquals(listOf("Dentist", "Standup"), ordered.map { it.event.title })
    }

    @Test
    fun anEventInProgressIsStillUpcoming() {
        val ordered = listOf(
            entry("Later", startsInHours = 2),
            entry("In progress", startsInHours = -1, durationHours = 2),
        ).upcoming(NOW, limit = 10)

        assertEquals(listOf("In progress", "Later"), ordered.map { it.event.title })
    }

    @Test
    fun finishedEventsAreDropped() {
        val ordered = listOf(
            entry("Finished", startsInHours = -5, durationHours = 1),
            entry("Later", startsInHours = 2),
        ).upcoming(NOW, limit = 10)

        assertEquals(listOf("Later"), ordered.map { it.event.title })
    }

    @Test
    fun theLimitKeepsTheSoonestEvents() {
        val ordered = listOf(
            entry("Third", startsInHours = 5),
            entry("First", startsInHours = 1),
            entry("Second", startsInHours = 3),
        ).upcoming(NOW, limit = 2)

        assertEquals(listOf("First", "Second"), ordered.map { it.event.title })
    }
}
