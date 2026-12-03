package coredevices.ring.agent.builtin_servlets.calendar

import PlatformUiContext
import com.russhwolf.settings.MapSettings
import coredevices.ring.database.PreferencesImpl
import coredevices.util.AppResumed
import coredevices.util.Permission
import coredevices.util.PermissionRequester
import coredevices.util.PermissionResult
import coredevices.util.RequiredPermissions
import io.rebble.libpebblecommon.calendar.NewCalendarEvent
import io.rebble.libpebblecommon.connection.Calendar
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

internal fun calendarEntity(id: Int, writable: Boolean = true) = CalendarEntity(
    id = id,
    platformId = id.toString(),
    name = "Calendar $id",
    ownerName = "owner",
    ownerId = "owner",
    color = 0,
    enabled = true,
    writable = writable,
)

internal class RecordingCalendar(
    private val calendars: List<CalendarEntity> = emptyList(),
    private val default: CalendarEntity? = null,
    private val eventId: String? = "event-1",
    target: Int? = null,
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

/** [allows] answers [PermissionRequester.hasPermission]; `grantedPermissions` only fills via init(). */
internal fun fakePermissionRequester(allows: Boolean = true): PermissionRequester =
    object : PermissionRequester(
        RequiredPermissions(flowOf(emptySet())),
        AppResumed(),
    ) {
        override suspend fun requestPlatformPermission(
            permission: Permission,
            uiContext: PlatformUiContext,
        ): PermissionResult = PermissionResult.Granted

        override suspend fun hasPermission(permission: Permission): Boolean = allows
        override fun openPermissionsScreen(uiContext: PlatformUiContext) {}
    }

internal fun fakePreferences(enabled: Boolean = true): PreferencesImpl =
    PreferencesImpl(MapSettings()).apply {
        setPhoneCalendarEnabled(enabled)
    }
