package coredevices.ring.agent.builtin_servlets.calendar

import co.touchlab.kermit.Logger
import coredevices.mcp.McpTool
import coredevices.ring.agent.pebble_plugin.BuiltInServletPlugin
import coredevices.ring.database.Preferences
import coredevices.util.Permission
import coredevices.util.PermissionRequester
import io.rebble.libpebblecommon.plugin.ActionDeclaration
import io.rebble.libpebblecommon.plugin.PluginPermissions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.uuid.Uuid

/** Index prefix 00000000-0000-0000-0002- */
val CALENDAR_PLUGIN_UUID: Uuid = Uuid.parse("00000000-0000-0000-0002-000000000006")

const val CALENDAR_SERVLET_NAME = "builtin_calendar"

object CalendarServlet : BuiltInServletPlugin(
    name = CALENDAR_SERVLET_NAME,
    tools = listOf(
        CreateCalendarEventTool(),
    ),
    pluginUuid = CALENDAR_PLUGIN_UUID,
    pluginName = "Phone Calendar (Index)",
    description = "Add events to the calendar chosen in the app.",
    callerPermission = PluginPermissions.WRITE_CALENDAR,
), KoinComponent {
    const val NAME = CALENDAR_SERVLET_NAME

    /** Shown in App Activity and the plugin's capabilities; the tool's own description steers the model. */
    private const val ACTION_DESCRIPTION = "Add an event to the calendar chosen in the app."

    private val logger by lazy { Logger.withTag("CalendarServlet") }
    private val permissionRequester: PermissionRequester by inject()
    private val preferences: Preferences by inject()

    override fun declareAction(tool: McpTool): ActionDeclaration =
        super.declareAction(tool).copy(description = ACTION_DESCRIPTION)

    override suspend fun getDisabledTools(): List<String> {
        // Phone Calendar is opt-in: the tool only exists once the user has connected the
        // integration in Accounts → Add integration AND calendar permission is granted. Gate on
        // the same PermissionRequester the settings UI uses so the dot and tool availability stay
        // in sync (notably on iOS, where EKAuthorizationStatus can lag a fresh in-session grant).
        val connected = phoneCalendarConnected(preferences, permissionRequester).first()
        return if (connected) {
            emptyList()
        } else {
            logger.d {
                "Phone Calendar not connected (enabled=${preferences.phoneCalendarEnabled.value}), disabling calendar tools."
            }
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
