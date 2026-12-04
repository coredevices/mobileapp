package io.rebble.libpebblecommon.plugin

import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.calendar.CalendarEvent
import io.rebble.libpebblecommon.calendar.NewCalendarEvent
import io.rebble.libpebblecommon.calendar.SystemCalendar
import io.rebble.libpebblecommon.calendar.transformDescription
import io.rebble.libpebblecommon.connection.Calendar
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.TimeProvider
import io.rebble.libpebblecommon.database.dao.CalendarDao
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.sample
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** The calendar plugin's add-event action; the agent has its own servlet tool for this. */
public const val CREATE_CALENDAR_EVENT_ACTION: String = "create_calendar_event"

/**
 * Built-in calendar plugin. One instance per upcoming event across the user's enabled calendars,
 * soonest first, so a watchface binding `instanceId` "0" always has the next event.
 */
internal class CalendarPlugin(
    private val systemCalendar: SystemCalendar,
    private val calendarDao: CalendarDao,
    private val timeProvider: TimeProvider,
    private val calendar: Calendar,
    private val strings: LibPebbleStringsFlow,
) : NativePlugin {
    override val pluginUuid: Uuid = BuiltInPlugins.CALENDAR
    override val name: String = "Calendar"
    override val description: String = "Upcoming events from the phone's calendars, soonest first."

    private val logger = Logger.withTag("CalendarPlugin")
    private val json = Json { ignoreUnknownKeys = true }

    override val actions: List<ActionDeclaration> = listOf(
        ActionDeclaration(
            name = CREATE_EVENT_ACTION,
            description = "Add an event to the calendar chosen in the app.",
            parameters = createEventParameters(),
            callerPermissions = listOf(PluginPermission(PluginPermissions.WRITE_CALENDAR)),
        ),
    )

    override val sources: List<SourceDeclaration> = listOf(
        SourceDeclaration(
            category = CATEGORY,
            items = listOf(ITEM_EVENT),
            properties = mapOf(
                SourceInstance.PROPERTY_NAME to TEXT_SHAPES,
                PROPERTY_LOCATION to TEXT_SHAPES,
                PROPERTY_DESCRIPTION to listOf(SourceShapeNames.LONG_TEXT),
                PROPERTY_STARTS_AT to TEXT_SHAPES + SourceShapeNames.TIMESTAMP,
                PROPERTY_ENDS_AT to
                    listOf(SourceShapeNames.SHORT_TEXT, SourceShapeNames.TIMESTAMP),
                PROPERTY_ALL_DAY to listOf(SourceShapeNames.BOOLEAN),
                PROPERTY_CALENDAR to listOf(SourceShapeNames.SHORT_TEXT),
            ),
            supportsMultiple = true,
            // Nobody grants the calendar to the calendar: this plugin is the root of the data,
            // so the permission it is named after is what it asks of whoever reads it.
            callerPermissions = listOf(PluginPermission(PluginPermissions.CALENDAR)),
            suggestedRefreshIntervalSec = 300,
        ),
    )

    override fun observe(
        category: String,
        item: String,
        properties: List<String>?,
        iconPixelSize: IconPixelSize?,
        limit: Int?,
    ): Flow<SourceEnvelope> {
        if (!serves(category, item)) return emptyFlow()
        val withDescription = properties == null || PROPERTY_DESCRIPTION in properties
        val changes = systemCalendar.registerForCalendarChanges()?.sample(CHANGE_DEBOUNCE)
            ?: emptyFlow()
        // Events fall out of the window with the passage of time alone, so a change signal isn't
        // enough on its own to keep "the next event" true.
        return combine(calendarDao.getFlow(), merge(tick(REFRESH_INTERVAL), changes)) { cals, _ ->
            toEnvelope(load(cals, limit ?: MAX_EVENTS), withDescription)
        }.distinctUntilChanged()
    }

    override suspend fun invoke(action: String, args: JsonObject): ActionResult {
        if (action != CREATE_EVENT_ACTION) {
            return ActionResult.error(PluginErrors.PLUGIN_UNAVAILABLE, "$name has no action $action")
        }
        // Never let a plugin action trigger the OS prompt: on iOS createEvent() asks EventKit for
        // access. The app's permission screen or the calendar screen grants it.
        if (!systemCalendar.hasPermission()) {
            return ActionResult.error(
                PluginErrors.PERMISSION_DENIED,
                strings.value.calendarAccessOff,
            )
        }
        val request = try {
            json.decodeFromJsonElement(CreateEventArgs.serializer(), args)
        } catch (e: Exception) {
            return ActionResult.error(PluginErrors.INVALID_ARGS, e.message ?: "Invalid arguments")
        }
        if (request.title.isBlank()) {
            return ActionResult.error(PluginErrors.INVALID_ARGS, strings.value.calendarTitleRequired)
        }
        val start = runCatching { Instant.parse(request.start) }.getOrNull()
            ?: return ActionResult.error(PluginErrors.INVALID_ARGS, strings.value.calendarInvalidStart)
        val end = request.end?.let { raw ->
            runCatching { Instant.parse(raw) }.getOrNull()
                ?: return ActionResult.error(PluginErrors.INVALID_ARGS, strings.value.calendarInvalidEnd)
        } ?: (start + DEFAULT_DURATION)
        if (end <= start) {
            return ActionResult.error(PluginErrors.INVALID_ARGS, strings.value.calendarEndBeforeStart)
        }
        val target = calendar.configuredTargetCalendar()
            ?: return ActionResult.error(
                PluginErrors.UNKNOWN,
                strings.value.calendarNoTarget,
            )
        val eventId = calendar.createEvent(
            target.id,
            NewCalendarEvent(
                title = request.title,
                startTime = start,
                endTime = end,
                location = request.location,
                description = request.description,
            ),
        ) ?: return ActionResult.error(PluginErrors.UNKNOWN, strings.value.calendarEventFailed)
        logger.d { "Added calendar event $eventId to calendar ${target.id}" }
        return ActionResult(
            ok = true,
            text = strings.value.calendarEventAdded,
            refreshed = listOf("$CATEGORY/$ITEM_EVENT"),
        )
    }

    private suspend fun load(calendars: List<CalendarEntity>, limit: Int): List<EventInCalendar> {
        if (!systemCalendar.hasPermission()) return emptyList()
        val now = timeProvider.now()
        return calendars
            .filter { it.enabled }
            .flatMap { calendar ->
                systemCalendar.getCalendarEvents(calendar, now, now + WINDOW)
                    .map { EventInCalendar(it, calendar.name) }
            }
            .upcoming(now, limit)
    }

    private fun toEnvelope(events: List<EventInCalendar>, withDescription: Boolean) =
        SourceEnvelope(
            pluginUuid = pluginUuid.toString(),
            validUntilMs = null,
            instances = events.mapIndexed { index, event ->
                toInstance(index, event, withDescription)
            },
        )

    private fun toInstance(
        index: Int,
        entry: EventInCalendar,
        withDescription: Boolean,
    ): SourceInstance {
        val event = entry.event
        val startsAt = if (event.allDay) ALL_DAY_LABEL else event.startTime.localTime()
        return SourceInstance(
            instanceId = index.toString(),
            properties = buildMap {
                put(SourceInstance.PROPERTY_NAME, textShapes(event.title))
                event.location?.takeIf { it.isNotBlank() }?.let {
                    put(PROPERTY_LOCATION, textShapes(it))
                }
                if (withDescription) {
                    transformDescription(event.description).takeIf { it.isNotBlank() }?.let {
                        put(
                            PROPERTY_DESCRIPTION,
                            mapOf(SourceShapeNames.LONG_TEXT to encode(LongTextShape(it))),
                        )
                    }
                }
                // The rendered time reads on any tile; the timestamp lets a watchface count
                // down to it, which it can only do with the raw moment.
                put(
                    PROPERTY_STARTS_AT,
                    textShapes(startsAt) +
                        (SourceShapeNames.TIMESTAMP to
                            encode(TimestampShape(event.startTime.epochSeconds))),
                )
                put(
                    PROPERTY_ENDS_AT,
                    mapOf(
                        SourceShapeNames.SHORT_TEXT to encode(
                            ShortTextShape(
                                if (event.allDay) ALL_DAY_LABEL else event.endTime.localTime()
                            )
                        ),
                        SourceShapeNames.TIMESTAMP to
                            encode(TimestampShape(event.endTime.epochSeconds)),
                    ),
                )
                put(
                    PROPERTY_ALL_DAY,
                    mapOf(
                        SourceShapeNames.BOOLEAN to encode(BooleanShape(event.allDay)),
                    ),
                )
                put(
                    PROPERTY_CALENDAR,
                    mapOf(
                        SourceShapeNames.SHORT_TEXT to encode(ShortTextShape(entry.calendarName)),
                    ),
                )
            },
        )
    }

    private fun textShapes(reading: String) = mapOf(
        SourceShapeNames.SHORT_TEXT to encode(ShortTextShape(reading)),
        SourceShapeNames.LONG_TEXT to encode(LongTextShape(reading)),
    )

    private fun tick(interval: Duration) = flow {
        while (true) {
            emit(Unit)
            delay(interval)
        }
    }

    private inline fun <reified T> encode(value: T): JsonElement = Json.encodeToJsonElement(value)

    companion object {
        const val CATEGORY: String = "calendar"
        const val ITEM_EVENT: String = "event"
        const val CREATE_EVENT_ACTION: String = CREATE_CALENDAR_EVENT_ACTION
        const val PROPERTY_LOCATION: String = "location"
        const val PROPERTY_DESCRIPTION: String = "description"
        const val PROPERTY_STARTS_AT: String = "starts_at"
        const val PROPERTY_ENDS_AT: String = "ends_at"
        const val PROPERTY_ALL_DAY: String = "all_day"
        const val PROPERTY_CALENDAR: String = "calendar"

        private const val ALL_DAY_LABEL = "All day"
        private const val MAX_EVENTS = 10
        private val DEFAULT_DURATION = 1.hours
        private val WINDOW = 7.days
        private val REFRESH_INTERVAL = 1.minutes
        private val CHANGE_DEBOUNCE = 5.seconds
        private val TEXT_SHAPES =
            listOf(SourceShapeNames.SHORT_TEXT, SourceShapeNames.LONG_TEXT)
    }
}

@Serializable
private data class CreateEventArgs(
    val title: String,
    val start: String,
    val end: String? = null,
    val location: String? = null,
    val description: String? = null,
)

private fun createEventParameters(): JsonObject = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") {
        putJsonObject("title") {
            put("type", "string")
            put("description", "The title of the event")
        }
        putJsonObject("start") {
            put("type", "string")
            put("description", "Start time as an ISO 8601 instant, e.g. 2026-07-05T14:30:00Z")
        }
        putJsonObject("end") {
            put("type", "string")
            put("description", "End time as an ISO 8601 instant; defaults to one hour after start")
        }
        putJsonObject("location") {
            put("type", "string")
        }
        putJsonObject("description") {
            put("type", "string")
        }
    }
    putJsonArray("required") {
        add("title")
        add("start")
    }
}

internal data class EventInCalendar(val event: CalendarEvent, val calendarName: String)

/** Ordered by start, but selected on end: an event you are in the middle of is still upcoming. */
internal fun List<EventInCalendar>.upcoming(now: Instant, limit: Int): List<EventInCalendar> =
    filter { it.event.endTime > now }
        .sortedBy { it.event.startTime }
        .take(limit)

private fun Instant.localTime(): String {
    val local = toLocalDateTime(TimeZone.currentSystemDefault())
    return "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
}

private fun Instant.localDay(): String =
    toLocalDateTime(TimeZone.currentSystemDefault()).dayOfWeek.name
        .lowercase()
        .replaceFirstChar { it.uppercase() }
        .take(3)
