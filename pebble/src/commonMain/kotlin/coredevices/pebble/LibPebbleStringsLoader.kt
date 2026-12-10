package coredevices.pebble

import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.find_phone_notification_body
import coreapp.pebble.generated.resources.find_phone_notification_stop
import coreapp.pebble.generated.resources.find_phone_notification_title
import coreapp.pebble.generated.resources.watch_action_accept
import coreapp.pebble.generated.resources.watch_action_cancel
import coreapp.pebble.generated.resources.watch_action_decline
import coreapp.pebble.generated.resources.watch_action_dismiss
import coreapp.pebble.generated.resources.watch_action_maybe
import coreapp.pebble.generated.resources.watch_action_more
import coreapp.pebble.generated.resources.watch_action_mute_app
import coreapp.pebble.generated.resources.watch_action_mute_channel
import coreapp.pebble.generated.resources.watch_action_open_on_phone
import coreapp.pebble.generated.resources.watch_action_remove
import coreapp.pebble.generated.resources.watch_attendance_accepted
import coreapp.pebble.generated.resources.watch_attendance_declined
import coreapp.pebble.generated.resources.watch_attendance_invited
import coreapp.pebble.generated.resources.watch_attendance_none
import coreapp.pebble.generated.resources.watch_attendance_tentative
import coreapp.pebble.generated.resources.watch_calendar_access_off
import coreapp.pebble.generated.resources.watch_calendar_attendees
import coreapp.pebble.generated.resources.watch_calendar_calendar
import coreapp.pebble.generated.resources.watch_calendar_end_before_start
import coreapp.pebble.generated.resources.watch_calendar_event_added
import coreapp.pebble.generated.resources.watch_calendar_event_failed
import coreapp.pebble.generated.resources.watch_calendar_invalid_end
import coreapp.pebble.generated.resources.watch_calendar_invalid_start
import coreapp.pebble.generated.resources.watch_calendar_no_target
import coreapp.pebble.generated.resources.watch_calendar_recurrence
import coreapp.pebble.generated.resources.watch_calendar_recurs
import coreapp.pebble.generated.resources.watch_calendar_status
import coreapp.pebble.generated.resources.watch_calendar_title_required
import coreapp.pebble.generated.resources.watch_calendar_untitled_event
import coreapp.pebble.generated.resources.watch_call_unknown_number
import coreapp.pebble.generated.resources.watch_missed_call_body
import coreapp.pebble.generated.resources.watch_missed_call_title
import coreapp.pebble.generated.resources.watch_result_accepted
import coreapp.pebble.generated.resources.watch_result_archived
import coreapp.pebble.generated.resources.watch_result_calling
import coreapp.pebble.generated.resources.watch_result_canceled
import coreapp.pebble.generated.resources.watch_result_complete
import coreapp.pebble.generated.resources.watch_result_declined
import coreapp.pebble.generated.resources.watch_result_deleted
import coreapp.pebble.generated.resources.watch_result_dismissed
import coreapp.pebble.generated.resources.watch_result_disliked
import coreapp.pebble.generated.resources.watch_result_failed
import coreapp.pebble.generated.resources.watch_result_sent
import coreapp.pebble.generated.resources.watch_action_reply
import coreapp.pebble.generated.resources.watch_chat_cant_reply
import coreapp.pebble.generated.resources.watch_chat_message_not_sent
import coreapp.pebble.generated.resources.watch_chat_message_sent
import coreapp.pebble.generated.resources.watch_chat_sending
import coreapp.pebble.generated.resources.watch_chat_not_set_up
import coreapp.pebble.generated.resources.chat_shortcut_broken_body
import coreapp.pebble.generated.resources.chat_shortcut_broken_title
import coreapp.pebble.generated.resources.chat_shortcut_trigger
import coreapp.pebble.generated.resources.watch_result_liked
import coreapp.pebble.generated.resources.watch_result_marked_read
import coreapp.pebble.generated.resources.watch_result_marked_unread
import coreapp.pebble.generated.resources.watch_result_maybe
import coreapp.pebble.generated.resources.watch_result_muted
import coreapp.pebble.generated.resources.watch_result_removed
import coreapp.pebble.generated.resources.watch_result_replied
import coreapp.pebble.generated.resources.watch_result_unsupported
import coreapp.pebble.generated.resources.watch_result_unmuted
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.connection.AppContext
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

expect fun localeChanges(appContext: AppContext): Flow<Unit>

class LibPebbleStringsLoader(private val appContext: AppContext) {
    private val _strings = MutableStateFlow(LibPebbleStrings())
    val strings: StateFlow<LibPebbleStrings> = _strings.asStateFlow()

    fun init() {
        GlobalScope.launch {
            localeChanges(appContext).onStart { emit(Unit) }.collect { load() }
        }
    }

    private suspend fun load() {
        _strings.value = LibPebbleStrings(
            actionDismiss = getString(Res.string.watch_action_dismiss),
            actionOpenOnPhone = getString(Res.string.watch_action_open_on_phone),
            actionMuteApp = getString(Res.string.watch_action_mute_app),
            actionMuteChannel = getString(Res.string.watch_action_mute_channel),
            actionMore = getString(Res.string.watch_action_more),
            actionRemove = getString(Res.string.watch_action_remove),
            actionAccept = getString(Res.string.watch_action_accept),
            actionMaybe = getString(Res.string.watch_action_maybe),
            actionDecline = getString(Res.string.watch_action_decline),
            actionCancel = getString(Res.string.watch_action_cancel),
            resultReplied = getString(Res.string.watch_result_replied),
            resultComplete = getString(Res.string.watch_result_complete),
            resultDismissed = getString(Res.string.watch_result_dismissed),
            resultMuted = getString(Res.string.watch_result_muted),
            resultRemoved = getString(Res.string.watch_result_removed),
            resultFailed = getString(Res.string.watch_result_failed),
            resultSent = getString(Res.string.watch_result_sent),
            chatNotSetUp = getString(Res.string.watch_chat_not_set_up),
            chatCantReply = getString(Res.string.watch_chat_cant_reply),
            chatSending = getString(Res.string.watch_chat_sending),
            chatMessageSent = getString(Res.string.watch_chat_message_sent),
            chatMessageNotSent = getString(Res.string.watch_chat_message_not_sent),
            actionReply = getString(Res.string.watch_action_reply),
            chatShortcutTrigger = getString(Res.string.chat_shortcut_trigger),
            chatShortcutBrokenTitle = getString(Res.string.chat_shortcut_broken_title),
            chatShortcutBrokenBody = getString(Res.string.chat_shortcut_broken_body),
            resultUnsupported = getString(Res.string.watch_result_unsupported),
            resultAccepted = getString(Res.string.watch_result_accepted),
            resultMaybe = getString(Res.string.watch_result_maybe),
            resultDeclined = getString(Res.string.watch_result_declined),
            resultCanceled = getString(Res.string.watch_result_canceled),
            resultLiked = getString(Res.string.watch_result_liked),
            resultDisliked = getString(Res.string.watch_result_disliked),
            resultMarkedRead = getString(Res.string.watch_result_marked_read),
            resultMarkedUnread = getString(Res.string.watch_result_marked_unread),
            resultDeleted = getString(Res.string.watch_result_deleted),
            resultArchived = getString(Res.string.watch_result_archived),
            resultUnmuted = getString(Res.string.watch_result_unmuted),
            resultCalling = getString(Res.string.watch_result_calling),
            calendarAttendees = getString(Res.string.watch_calendar_attendees),
            calendarStatus = getString(Res.string.watch_calendar_status),
            calendarRecurrence = getString(Res.string.watch_calendar_recurrence),
            calendarRecurs = getString(Res.string.watch_calendar_recurs),
            calendarCalendar = getString(Res.string.watch_calendar_calendar),
            calendarUntitledEvent = getString(Res.string.watch_calendar_untitled_event),
            calendarEventAdded = getString(Res.string.watch_calendar_event_added),
            calendarAccessOff = getString(Res.string.watch_calendar_access_off),
            calendarNoTarget = getString(Res.string.watch_calendar_no_target),
            calendarEventFailed = getString(Res.string.watch_calendar_event_failed),
            calendarTitleRequired = getString(Res.string.watch_calendar_title_required),
            calendarInvalidStart = getString(Res.string.watch_calendar_invalid_start),
            calendarInvalidEnd = getString(Res.string.watch_calendar_invalid_end),
            calendarEndBeforeStart = getString(Res.string.watch_calendar_end_before_start),
            attendanceNone = getString(Res.string.watch_attendance_none),
            attendanceAccepted = getString(Res.string.watch_attendance_accepted),
            attendanceDeclined = getString(Res.string.watch_attendance_declined),
            attendanceInvited = getString(Res.string.watch_attendance_invited),
            attendanceTentative = getString(Res.string.watch_attendance_tentative),
            missedCallTitle = getString(Res.string.watch_missed_call_title),
            missedCallBody = getString(Res.string.watch_missed_call_body),
            callUnknownNumber = getString(Res.string.watch_call_unknown_number),
            findPhoneTitle = getString(Res.string.find_phone_notification_title),
            findPhoneBody = getString(Res.string.find_phone_notification_body),
            findPhoneStop = getString(Res.string.find_phone_notification_stop),
        )
    }
}
