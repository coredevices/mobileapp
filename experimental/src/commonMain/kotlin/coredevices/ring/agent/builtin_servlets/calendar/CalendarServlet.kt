package coredevices.ring.agent.builtin_servlets.calendar

import coredevices.mcp.client.BuiltInMcpIntegration
import coredevices.ring.database.Preferences
import coredevices.util.Permission
import coredevices.util.PermissionRequester
import io.rebble.libpebblecommon.connection.Calendar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

class CalendarServlet(
    private val connected: Flow<Boolean>,
    calendar: Calendar,
) : BuiltInMcpIntegration(
    name = NAME,
    tools = listOf(
        CreateCalendarEventTool(
            calendar = calendar,
            connected = connected,
        ),
    ),
) {
    companion object {
        const val NAME = "builtin_calendar"
    }

    override suspend fun getDisabledTools(): List<String> {
        // Phone Calendar is opt-in: the tool only exists once the user has connected the
        // integration in Accounts → Add integration AND calendar permission is granted. Gate on
        // the same flow the settings UI uses so the dot and tool availability stay in sync
        // (notably on iOS, where EKAuthorizationStatus can lag a fresh in-session grant).
        return if (connected.first()) {
            emptyList()
        } else {
            listOf(CreateCalendarEventTool.TOOL_NAME)
        }
    }
}

/** Phone Calendar is connected only once the user has linked it AND the OS permission is live. */
fun phoneCalendarConnected(
    preferences: Preferences,
    permissionRequester: PermissionRequester,
): Flow<Boolean> = combine(
    preferences.phoneCalendarEnabled,
    permissionRequester.grantedPermissions,
) { enabled, granted -> enabled && Permission.Calendar in granted }
