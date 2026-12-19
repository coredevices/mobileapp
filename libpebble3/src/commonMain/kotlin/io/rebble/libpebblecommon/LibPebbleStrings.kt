package io.rebble.libpebblecommon

import kotlinx.coroutines.flow.StateFlow

/**
 * User-visible text libpebble3 shows on the watch or phone. `%1$s` is replaced with the argument.
 */
public data class LibPebbleStrings(
    val actionDismiss: String = "Dismiss",
    val actionOpenOnPhone: String = "Open on phone",
    val actionMuteApp: String = "Mute %1\$s",
    val actionMuteChannel: String = "Mute Channel %1\$s",
    val actionMore: String = "More",
    val actionRemove: String = "Remove",
    val actionAccept: String = "Accept",
    val actionMaybe: String = "Maybe",
    val actionDecline: String = "Decline",
    val actionCancel: String = "Cancel",
    val resultReplied: String = "Replied",
    val resultComplete: String = "Complete",
    val resultDismissed: String = "Dismissed",
    val resultMuted: String = "Muted",
    val resultRemoved: String = "Removed",
    val resultFailed: String = "Failed",
    val resultSent: String = "Sent",
    val chatNotSetUp: String = "Set up Chat in the Pebble app",
    val chatCantReply: String = "Can't reply to this conversation",
    val chatSending: String = "Sending…",
    val chatMessageSent: String = "Message sent",
    val chatMessageNotSent: String = "Message not sent",
    val actionReply: String = "Reply",
    /** Body of the silent notification that triggers the iOS Chat shortcut. */
    val chatShortcutTrigger: String = "Pebble Chat",
    val chatShortcutBrokenTitle: String = "Chat stopped working",
    val chatShortcutBrokenBody: String = "Test the Pebble Chat shortcut in the Pebble app's watch settings.",
    val resultUnsupported: String = "Unsupported",
    val resultAccepted: String = "Accepted",
    val resultMaybe: String = "Maybe",
    val resultDeclined: String = "Declined",
    val resultCanceled: String = "Canceled",
    val resultLiked: String = "Liked",
    val resultDisliked: String = "Disliked",
    val resultMarkedRead: String = "Marked as read",
    val resultMarkedUnread: String = "Marked as unread",
    val resultDeleted: String = "Deleted",
    val resultArchived: String = "Archived",
    val resultUnmuted: String = "Unmuted",
    val resultCalling: String = "Calling",
    val calendarAttendees: String = "Attendees",
    val calendarStatus: String = "Status",
    val calendarRecurrence: String = "Recurrence",
    val calendarRecurs: String = "Recurs",
    val calendarCalendar: String = "Calendar",
    val calendarUntitledEvent: String = "Untitled event",
    val calendarEventAdded: String = "Added to calendar",
    val calendarAccessOff: String = "Calendar access is off. Turn it on in the Pebble app's permissions or calendar settings.",
    val calendarNoTarget: String = "No calendar has been chosen. Pick one in the app's Calendar settings.",
    val calendarEventFailed: String = "Could not create the event",
    val calendarTitleRequired: String = "title is required",
    val calendarInvalidStart: String = "start must be an ISO 8601 time",
    val calendarInvalidEnd: String = "end must be an ISO 8601 time",
    val calendarEndBeforeStart: String = "end must be after start",
    val attendanceNone: String = "None",
    val attendanceAccepted: String = "Accepted",
    val attendanceDeclined: String = "Declined",
    val attendanceInvited: String = "Invited",
    val attendanceTentative: String = "Tentative",
    val missedCallTitle: String = "Missed Call",
    val missedCallBody: String = "Missed call from %1\$s",
    val callUnknownNumber: String = "Unknown number",
    val findPhoneTitle: String = "Finding your phone",
    val findPhoneBody: String = "Ringing from your watch",
    val findPhoneStop: String = "Stop",
)

internal class LibPebbleStringsFlow(val flow: StateFlow<LibPebbleStrings>) {
    val value: LibPebbleStrings get() = flow.value
}

internal fun String.withArg(arg: String): String = replace("%1\$s", arg)
