package io.rebble.libpebblecommon.calendar

import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.SystemAppIDs.CALENDAR_APP_UUID
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import io.rebble.libpebblecommon.database.entity.TimelinePin
import io.rebble.libpebblecommon.database.entity.TimelineReminder
import io.rebble.libpebblecommon.database.entity.buildTimelinePin
import io.rebble.libpebblecommon.database.entity.buildTimelineReminder
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemLayout
import io.rebble.libpebblecommon.util.legibleTextColor
import io.rebble.libpebblecommon.util.toPebbleColor
import io.rebble.libpebblecommon.util.trimWithEllipsis
import kotlinx.datetime.DayOfWeek
import kotlin.time.Instant
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.uuid.Uuid

internal data class CalendarEvent(
    val id: String,
    val calendarId: String,
    val title: String,
    val description: String,
    val location: String?,
    val startTime: Instant,
    val endTime: Instant,
    val allDay: Boolean,
    val attendees: List<EventAttendee>,
    val recurs: Boolean,
    val reminders: List<EventReminder>,
    val availability: Availability,
    val status: Status,
    val baseEventId: String,
) {
    val declinedByCurrentUser: Boolean
        get() = attendees.find { it.isCurrentUser }?.attendanceStatus ==
            EventAttendee.AttendanceStatus.Declined

    enum class Availability {
        Free,
        Busy,
        Tentative,
        Unavailable,
    }

    enum class Status {
        None,
        Confirmed,
        Cancelled,
        Tentative,
    }
}

/**
 * Parameters for creating a new event in the device's primary/default calendar.
 * Minimal v1 field set; all-day/attendees/recurrence intentionally omitted (see RING-84).
 */
public data class NewCalendarEvent(
    val title: String,
    val startTime: Instant,
    val endTime: Instant,
    val location: String? = null,
    val description: String? = null,
)

private fun CalendarEvent.generateCompositeBackingId() = "${calendarId}T${baseEventId}T${startTime}"

internal fun transformDescription(rawDescription: String): String {
    val regex = Regex("<[^>]*>", setOf(RegexOption.MULTILINE))
    return rawDescription.replace(regex, "").trimWithEllipsis(300)
}

internal fun CalendarEvent.toTimelineReminder(timestamp: Instant, pinUuid: Uuid, strings: LibPebbleStrings, vibePattern: List<UInt>? = null): TimelineReminder =
    buildTimelineReminder(
        parentId = pinUuid,
        timestamp = timestamp,
    ) {
        attributes {
            title { title }
            if (!location.isNullOrBlank()) {
                location { location }
            }
            tinyIcon { TimelineIcon.NotificationReminder }
            vibePattern?.let { vibrationPattern { it } }
            // TODO attendees
        }
        flags {
            if (allDay) {
                isAllDay()
            }
        }
        actions {
            // The watch's notification popup hides its action button entirely when an
            // item carries no actions of its own (prv_should_provide_action_menu_for_item
            // in notification_window.c), and the firmware only offers its own Snooze
            // inside that menu. Without at least one action here, a calendar reminder
            // buzzes but can be neither dismissed nor snoozed.
            action(TimelineActionType.Dismiss) {
                attributes { title { strings.actionDismiss } }
            }
        }
    }

/**
 * Phone-only dispatch tags written to [io.rebble.libpebblecommon.database.entity.BaseAction.internalType].
 * Used on action-invocation replay to route to the right handler without depending on
 * the user-visible (and localizable) action title. Never sent to the watch.
 */
internal object CalendarPinInternalType {
    const val ACCEPT: String = "calendar_accept"
    const val MAYBE: String = "calendar_maybe"
    const val DECLINE: String = "calendar_decline"
    const val CANCEL: String = "calendar_cancel"
}


internal fun CalendarEvent.toTimelinePin(
    calendar: CalendarEntity,
    supportsRsvpActions: Boolean,
    useCalendarColor: Boolean,
    strings: LibPebbleStrings,
): TimelinePin = buildTimelinePin(
    parentId = CALENDAR_APP_UUID,
    timestamp = startTime,
) {
    backingId = generateCompositeBackingId()
    duration = if (allDay) Duration.ZERO else (endTime - startTime)
    flags {
        if (allDay) {
            isAllDay()
        }
    }
    layout = TimelineItemLayout.CalendarPin
    attributes {
        val headings = mutableListOf<String>()
        val paragraphs = mutableListOf<String>()

        if (description.isNotBlank()) {
            headings.add("")
            paragraphs.add(transformDescription(description))
        }

        if (attendees.isNotEmpty()) {
            val attendeesString = attendees.mapNotNull { attendee ->
                if (!attendee.name.isNullOrBlank()) {
                    attendee.name
                } else if (!attendee.email.isNullOrBlank()) {
                    attendee.email
                } else {
                    null
                }
            }.joinToString(", ")
            if (attendeesString.isNotBlank()) {
                headings.add(strings.calendarAttendees)
                paragraphs.add(attendeesString)
            }

            val selfAttendee = attendees.find { it.isCurrentUser }
            if (selfAttendee?.attendanceStatus != null) {
                headings.add(strings.calendarStatus)
                paragraphs.add(selfAttendee.attendanceStatus.displayName(strings))
            }
        }

        if (recurs) {
            headings.add(strings.calendarRecurrence)
            paragraphs.add(strings.calendarRecurs)
        }

        headings.add(strings.calendarCalendar)
        paragraphs.add(calendar.name)

        tinyIcon { TimelineIcon.fromCode(calendar.iconCode) ?: TimelineIcon.TimelineCalendar }
        if (useCalendarColor && (calendar.color ushr 24) != 0) {
            val color = calendar.color.toPebbleColor()
            backgroundColor { color }
            primaryColor { color.legibleTextColor() }
        }
        title { title }
        if (!location.isNullOrBlank()) {
            location { location }
        }
//        if (recurrenceRule != null) {
//            int(TimelineAttribute.DisplayRecurring) { 1 }
//        }
        stringList(TimelineAttribute.Headings) { headings }
        stringList(TimelineAttribute.Paragraphs) { paragraphs }
    }
    actions {
        if (supportsRsvpActions) {
            val self = attendees.find { it.isCurrentUser }
            val isOrganizer = self?.isOrganizer == true
            if (isOrganizer) {
                action(TimelineActionType.Generic, CalendarPinInternalType.CANCEL) {
                    attributes { title { strings.actionCancel } }
                }
            } else {
                when (self?.attendanceStatus) {
                    EventAttendee.AttendanceStatus.Invited -> {
                        action(TimelineActionType.Generic, CalendarPinInternalType.ACCEPT) {
                            attributes { title { strings.actionAccept } }
                        }
                        action(TimelineActionType.Generic, CalendarPinInternalType.MAYBE) {
                            attributes { title { strings.actionMaybe } }
                        }
                        action(TimelineActionType.Generic, CalendarPinInternalType.DECLINE) {
                            attributes { title { strings.actionDecline } }
                        }
                    }
                    EventAttendee.AttendanceStatus.Tentative -> {
                        action(TimelineActionType.Generic, CalendarPinInternalType.ACCEPT) {
                            attributes { title { strings.actionAccept } }
                        }
                        action(TimelineActionType.Generic, CalendarPinInternalType.DECLINE) {
                            attributes { title { strings.actionDecline } }
                        }
                    }
                    EventAttendee.AttendanceStatus.Accepted -> {
                        action(TimelineActionType.Generic, CalendarPinInternalType.DECLINE) {
                            attributes { title { strings.actionDecline } }
                        }
                    }
                    // No attendee metadata for this event (e.g. single-owner calendar)
                    // or status is Declined/None — don't add RSVP actions.
                    else -> Unit
                }
            }
        }
        // No Remove action: a calendar pin marked deleted locally is re-created by the
        // next PhoneCalendarSyncer pass because the event still exists on the phone. Until
        // we have a dismissal-record that survives across syncs, a Remove button here
        // would be a no-op from the user's perspective.
    }
}

internal data class EventAttendee(
    val name: String?,
    val email: String?,
    val role: Role?,
    val isOrganizer: Boolean = false,
    val isCurrentUser: Boolean = false,
    val attendanceStatus: AttendanceStatus?,
) {
    enum class Role {
        None,
        Required,
        Optional,
        Resource,
    }

    // These are only the android values, other platforms should map specific values to the closest match
    enum class AttendanceStatus {
        None,
        Accepted,
        Declined,
        Invited,
        Tentative,
        ;

        fun displayName(strings: LibPebbleStrings): String = when (this) {
            None -> strings.attendanceNone
            Accepted -> strings.attendanceAccepted
            Declined -> strings.attendanceDeclined
            Invited -> strings.attendanceInvited
            Tentative -> strings.attendanceTentative
        }
    }
}

internal data class EventRecurrenceRule(
    val totalOccurrences: Int?,
    val interval: Int?,
    val endDate: Instant?,
    val recurrenceFrequency: Frequency,
) {
    open class Frequency {
        val name: String
            get() = when (this) {
                is Daily -> "Daily"
                is Weekly -> "Weekly"
                is Monthly -> "Monthly"
                is Yearly -> "Yearly"
                else -> error("Unknown frequency type")
            }

        /**
         * Repeats daily
         */
        object Daily : Frequency()

        /**
         * Repeats weekly
         * @param days Set of days of the week when the event should repeat
         */
        class Weekly(val days: Set<DayOfWeek>) : Frequency()

        /**
         * Repeats monthly
         * @param dayOfMonth Day of the month when the event should repeat
         * @param days Set of days of the week when the event should repeat
         * @param weekOfMonth Week of the month when the event should repeat, if dayOfMonth is null
         */
        class Monthly(val dayOfMonth: Int?, val days: Set<DayOfWeek>?, weekOfMonth: Int?) :
            Frequency()

        /**
         * Repeats yearly
         * @param month Month when the event should repeat
         * @param dayOfMonth Day of the month when the event should repeat
         * @param days Set of days of the week when the event should repeat
         * @param weekOfMonth Week of the month when the event should repeat, if dayOfMonth is null
         */
        class Yearly(
            val month: Month?,
            val dayOfMonth: Int?,
            val days: Set<DayOfWeek>?,
            weekOfMonth: Int?
        ) : Frequency()
    }
}

internal data class EventReminder(
    /**
     * Minutes before the event when the reminder should trigger. Negative fires after the start
     * (e.g. iOS birthday alerts, which are set for 9am on the day of a midnight-start event).
     */
    val minutesBefore: Int,
) {
    companion object {
        /**
         * [offsetSeconds] is seconds from the event start, negative meaning before it (EventKit's
         * `EKAlarm.relativeOffset` convention).
         */
        fun fromStartOffset(offsetSeconds: Double): EventReminder = EventReminder(-(offsetSeconds.toInt() / 60))
    }
}

/**
 * The watch treats all-day timestamps as local wall-clock and applies the timezone offset itself,
 * so all-day items must be anchored to UTC midnight of the local date.
 */
internal fun Instant.anchorAllDayToUtc(timeZone: TimeZone): Instant =
    toLocalDateTime(timeZone).toInstant(TimeZone.UTC)
