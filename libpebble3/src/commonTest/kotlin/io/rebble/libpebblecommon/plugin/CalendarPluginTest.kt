package io.rebble.libpebblecommon.plugin

import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.calendar.CalendarEvent
import io.rebble.libpebblecommon.calendar.NewCalendarEvent
import io.rebble.libpebblecommon.calendar.SystemCalendar
import io.rebble.libpebblecommon.connection.Calendar
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.TimeProvider
import io.rebble.libpebblecommon.database.dao.CalendarDao
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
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

private fun calendarEntity(id: Int, name: String = "Calendar", writable: Boolean = true) = CalendarEntity(
    id = id,
    platformId = id.toString(),
    name = name,
    ownerName = "owner",
    ownerId = "owner",
    color = 0,
    enabled = true,
    writable = writable,
)

internal class FakeSystemCalendar(private val allowed: Boolean = true) : SystemCalendar {
    override suspend fun getCalendars(): List<CalendarEntity> = emptyList()
    override suspend fun getCalendarEvents(
        calendar: CalendarEntity,
        startDate: Instant,
        endDate: Instant,
    ): List<CalendarEvent> = emptyList()
    override suspend fun enableSyncForCalendar(calendar: CalendarEntity) {}
    override fun registerForCalendarChanges(): Flow<Unit>? = null
    override fun hasPermission(): Boolean = allowed
    override suspend fun createEvent(calendarId: String, event: NewCalendarEvent): String? = null
    override suspend fun defaultCalendarPlatformId(): String? = null
    override fun supportsPinActions(): Boolean = false
}

internal class FakeCalendarDao : CalendarDao {
    override suspend fun insertOrReplace(calendar: CalendarEntity) {}
    override suspend fun getAll(): List<CalendarEntity> = emptyList()
    override suspend fun update(calendar: CalendarEntity) {}
    override suspend fun delete(calendar: CalendarEntity) {}
    override suspend fun setEnabled(calendarId: Int, enabled: Boolean) {}
    override suspend fun setIconCode(calendarId: Int, iconCode: String?) {}
    override fun getFlow(): Flow<List<CalendarEntity>> = flowOf(emptyList())
}

internal class RecordingCalendar(
    target: Int? = null,
    private val default: CalendarEntity? = null,
    private val eventId: String? = "event-1",
    private val calendars: List<CalendarEntity> = emptyList(),
) : Calendar {
    val created = mutableListOf<Pair<Int, NewCalendarEvent>>()
    private val _targetCalendar = MutableStateFlow(target)
    override val targetCalendar: StateFlow<Int?> = _targetCalendar

    override fun setTargetCalendar(calendarId: Int?) {
        _targetCalendar.value = calendarId
    }

    override fun calendars(): Flow<List<CalendarEntity>> =
        flowOf(calendars.ifEmpty { listOfNotNull(_targetCalendar.value?.let(::calendarEntity)) })
    override fun updateCalendarEnabled(calendarId: Int, enabled: Boolean) {}
    override fun updateCalendarIcon(calendarId: Int, iconCode: String?) {}
    override suspend fun defaultCalendar(): CalendarEntity? = default
    override suspend fun createEvent(calendarId: Int, event: NewCalendarEvent): String? {
        created += calendarId to event
        return eventId
    }
}

class CalendarPluginTest {
    private val timeProvider = object : TimeProvider {
        override fun now(): Instant = NOW
    }
    private val strings = LibPebbleStringsFlow(MutableStateFlow(LibPebbleStrings()))

    private fun plugin(
        calendar: RecordingCalendar = RecordingCalendar(),
        allowed: Boolean = true,
    ) = CalendarPlugin(
        systemCalendar = FakeSystemCalendar(allowed),
        calendarDao = FakeCalendarDao(),
        timeProvider = timeProvider,
        calendar = calendar,
        strings = strings,
    )

    private fun eventArgs(start: String, end: String? = null): JsonObject = buildJsonObject {
        put("title", "Lunch")
        put("start", start)
        end?.let { put("end", it) }
        put("location", "Cafe")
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

    @Test
    fun theCreateActionAsksCallersForCalendarWrite() {
        val action = plugin().action(CalendarPlugin.CREATE_EVENT_ACTION)!!

        assertEquals(
            listOf(PluginPermission(PluginPermissions.WRITE_CALENDAR)),
            action.callerPermissions,
        )
        assertEquals(listOf("title", "start"), action.requiredParams)
        assertFalse(action.requiresConfirmation)
    }

    @Test
    fun creatingAnEventWritesItToTheTargetCalendar() = runTest {
        val calendar = RecordingCalendar(target = 2)

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z", end = "2026-07-05T15:00:00Z"),
        )

        assertTrue(result.ok)
        assertEquals("Added to calendar", result.text)
        assertEquals(listOf("calendar/event"), result.refreshed)
        val (calendarId, event) = calendar.created.single()
        assertEquals(2, calendarId)
        assertEquals("Lunch", event.title)
        assertEquals(Instant.parse("2026-07-05T14:30:00Z"), event.startTime)
        assertEquals(Instant.parse("2026-07-05T15:00:00Z"), event.endTime)
        assertEquals("Cafe", event.location)
        assertNull(event.description)
    }

    @Test
    fun anEventWithoutAnEndLastsAnHour() = runTest {
        val calendar = RecordingCalendar(target = 2)

        plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z"),
        )

        val (_, event) = calendar.created.single()
        assertEquals(1.hours, event.endTime - event.startTime)
    }

    @Test
    fun withNoTargetItRefusesEvenWhenADefaultExists() = runTest {
        val default = calendarEntity(9, "Personal")
        val calendar = RecordingCalendar(target = null, default = default)

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.UNKNOWN, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun rejectsAnEndThatIsNotAfterTheStart() = runTest {
        val calendar = RecordingCalendar(target = 2)

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T15:00:00Z", end = "2026-07-05T15:00:00Z"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.INVALID_ARGS, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun anUnknownActionIsUnavailable() = runTest {
        val calendar = RecordingCalendar(target = 2)

        val result = plugin(calendar).invoke("delete_calendar_event", JsonObject(emptyMap()))

        assertFalse(result.ok)
        assertEquals(PluginErrors.PLUGIN_UNAVAILABLE, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun aMissingCalendarPermissionIsRefusedWithoutTouchingTheCalendar() = runTest {
        val calendar = RecordingCalendar(target = 2)

        val result = plugin(calendar, allowed = false).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.PERMISSION_DENIED, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun anUnparseableStartIsRejected() = runTest {
        val calendar = RecordingCalendar(target = 2)

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "tomorrow afternoon"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.INVALID_ARGS, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun anUnparseableEndIsRejected() = runTest {
        val calendar = RecordingCalendar(target = 2)

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z", end = "later"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.INVALID_ARGS, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun aMissingTitleIsRejected() = runTest {
        val calendar = RecordingCalendar(target = 2)
        val args = buildJsonObject {
            put("start", "2026-07-05T14:30:00Z")
        }

        val result = plugin(calendar).invoke(CalendarPlugin.CREATE_EVENT_ACTION, args)

        assertFalse(result.ok)
        assertEquals(PluginErrors.INVALID_ARGS, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun aBlankTitleIsRejected() = runTest {
        val calendar = RecordingCalendar(target = 2)
        val args = buildJsonObject {
            put("title", "   ")
            put("start", "2026-07-05T14:30:00Z")
        }

        val result = plugin(calendar).invoke(CalendarPlugin.CREATE_EVENT_ACTION, args)

        assertFalse(result.ok)
        assertEquals(PluginErrors.INVALID_ARGS, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun aWriteThatReturnsNoIdIsAnError() = runTest {
        val calendar = RecordingCalendar(target = 2, eventId = null)

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.UNKNOWN, result.code)
    }

    @Test
    fun withNoCalendarAtAllItRefuses() = runTest {
        val calendar = RecordingCalendar(target = null, default = null)

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.UNKNOWN, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun aTargetThatNoLongerExistsIsRefused() = runTest {
        val calendar = RecordingCalendar(target = 5, calendars = listOf(calendarEntity(3)))

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.UNKNOWN, result.code)
        assertTrue(calendar.created.isEmpty())
    }

    @Test
    fun aReadOnlyTargetIsRefused() = runTest {
        val calendar = RecordingCalendar(
            target = 5,
            calendars = listOf(calendarEntity(5, writable = false)),
        )

        val result = plugin(calendar).invoke(
            CalendarPlugin.CREATE_EVENT_ACTION,
            eventArgs(start = "2026-07-05T14:30:00Z"),
        )

        assertFalse(result.ok)
        assertEquals(PluginErrors.UNKNOWN, result.code)
        assertTrue(calendar.created.isEmpty())
    }
}
