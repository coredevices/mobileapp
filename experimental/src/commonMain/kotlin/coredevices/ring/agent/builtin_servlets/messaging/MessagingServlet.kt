package coredevices.ring.agent.builtin_servlets.messaging

import coredevices.mcp.SessionContext
import coredevices.ring.agent.pebble_plugin.BuiltInServletPlugin
import io.rebble.libpebblecommon.plugin.ActionDeclaration
import io.rebble.libpebblecommon.plugin.ActionResult
import io.rebble.libpebblecommon.plugin.PluginErrors
import io.rebble.libpebblecommon.plugin.PluginPermissions
import coredevices.ring.database.Preferences
import coredevices.ring.isBeeperAvailable
import coredevices.util.Permission
import coredevices.util.PermissionRequester
import io.rebble.libpebblecommon.chat.ChatAvailability
import io.rebble.libpebblecommon.connection.LibPebble
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.JsonObject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.uuid.Uuid

val MESSAGING_PLUGIN_UUID: Uuid = Uuid.parse("00000000-0000-0000-0002-000000000002")

const val MESSAGING_SERVLET_NAME = "builtin_messaging"

object MessagingServlet : BuiltInServletPlugin(
    name = MESSAGING_SERVLET_NAME,
    tools = listOf(
        SendBeeperMessageTool(),
        SendTextMessageTool(),
    ),
    pluginUuid = MESSAGING_PLUGIN_UUID,
    pluginName = "Beeper (Index)",
    description = "Send messages to the user's approved contacts through Beeper, or texts to their Chat contacts.",
    callerPermission = PluginPermissions.SEND_MESSAGES_BEEPER,
), KoinComponent {
    private val prefs: Preferences by inject()
    private val libPebble: LibPebble by inject()

    // Texting is for Index only: the plugin permission only covers Beeper.
    override val actions: List<ActionDeclaration> by lazy {
        super.actions.filter { it.name != SendTextMessageTool.TOOL_NAME }
    }

    override suspend fun invoke(action: String, args: JsonObject): ActionResult =
        if (action == SendTextMessageTool.TOOL_NAME) {
            ActionResult.error(PluginErrors.PERMISSION_DENIED, "$action is only available to Index")
        } else {
            super.invoke(action, args)
        }

    private suspend fun textableContacts() =
        if (libPebble.chatAvailability.value == ChatAvailability.Ready) libPebble.chatFavourites.first() else emptyList()

    override suspend fun getDisabledTools(): List<String> {
        val canMessage = prefs.approvedBeeperContacts.value.isNotEmpty() || prefs.beeperMessageAnyone.value
        return listOfNotNull(
            SendBeeperMessageToolConstants.TOOL_NAME.takeIf { !canMessage },
            SendTextMessageTool.TOOL_NAME.takeIf { textableContacts().isEmpty() },
        )
    }

    override suspend fun getExtraContext(sessionContext: SessionContext?): String? {
        val approved = prefs.approvedBeeperContacts.value
        val messageAnyone = prefs.beeperMessageAnyone.value
        val textable = textableContacts()
        if (approved.isEmpty() && !messageAnyone && textable.isEmpty()) return super.getExtraContext(sessionContext)
        return buildString {
            appendLine(super.getExtraContext(sessionContext))
            if (textable.isNotEmpty()) {
                appendLine("Contacts for ${SendTextMessageTool.TOOL_NAME}:")
                textable.forEach { appendLine("- ${it.name}") }
            }
            if (approved.isNotEmpty()) {
                appendLine("Approved contacts for ${SendBeeperMessageToolConstants.TOOL_NAME}:")
                approved.forEach { contact ->
                    appendLine("- ${contact.name} ${contact.nickname?.let { "(Nickname: $it)" } ?: ""}".trim())
                }
            }
            if (messageAnyone) {
                appendLine("Messages to anyone other than the approved contacts are held for the user to confirm before sending.")
            }
        }
    }
}
/** The agent can text once Chat is set up, or message through Beeper once it's installed and has granted access. */
fun messagingUnavailableReason(permissionRequester: PermissionRequester, chatAvailability: Flow<ChatAvailability>): Flow<String?> =
    combine(permissionRequester.grantedPermissions, chatAvailability) { granted, chat ->
        when {
            chat == ChatAvailability.Ready -> null
            !isBeeperAvailable() && chat == ChatAvailability.Unsupported -> "Needs iOS 27 or later"
            !isBeeperAvailable() -> "Set up Chat in Pebble settings"
            Permission.Beeper !in granted -> "Allow access to Beeper in your phone's settings"
            else -> null
        }
    }
