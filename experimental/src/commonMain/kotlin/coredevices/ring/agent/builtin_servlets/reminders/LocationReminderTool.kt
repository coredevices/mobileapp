package coredevices.ring.agent.builtin_servlets.reminders

import co.touchlab.kermit.Logger
import coredevices.indexai.util.JsonSnake
import coredevices.mcp.BuiltInMcpTool
import coredevices.mcp.SessionContext
import coredevices.mcp.data.SemanticResult
import coredevices.mcp.data.ToolCallResult
import coredevices.ring.agent.integrations.itemSource
import coredevices.ring.agent.toolschema.builtinToolDefinitions
import coredevices.ring.database.room.repository.GeofenceLocationRepository
import coredevices.toolschema.ToolDefinition
import coredevices.toolschema.ToolParam
import coredevices.util.capitalizeFirstWord
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class LocationReminderTool(
    private val geofenceLocationRepository: GeofenceLocationRepository
): BuiltInMcpTool(
    definition = builtinToolDefinitions.getValue(TOOL_NAME),
), KoinComponent {
    private val reminders: BuiltInReminderIntegration by inject()

    @ToolDefinition(servlet = ReminderServlet.NAME, name = LocationReminderTool.TOOL_NAME, description = TOOL_DESCRIPTION)
    @Serializable
    private data class RemindArgs(
        @ToolParam("Exactly one of the saved place names, or 'computer' for the user's computer.")
        val place: String,
        @ToolParam("The message to remind the user e.g. 'Buy more milk'")
        val message: String,
    )

    @Serializable
    data class RemindResult(
        val success: Boolean,
        val errorMessage: String? = null,
        val reminderId: String? = null,
    )

    override suspend fun getExtraContext(): String = buildString {
        appendLine("When the user wants to be reminded at a place rather than a time, create a location reminder. Valid places are the saved places below (notify on arrival) and 'computer' (shown on the user's computer).")
        appendLine("<valid_reminder_places>")
        val locations = geofenceLocationRepository.getAllFlow().first()
        if (locations.isNotEmpty()) {
            locations.forEach {
                appendLine("<place>${it.name}</place>")
            }
        } else {
            appendLine("No places set up")
        }
        append("</valid_reminder_places>")
    }


    override suspend fun call(jsonInput: String, context: SessionContext): ToolCallResult {
        val args = JsonSnake.decodeFromString<RemindArgs>(jsonInput)
            .let { it.copy(message = it.message.capitalizeFirstWord()) }
        val locations = geofenceLocationRepository.getAllFlow().first()
        val place = args.place.trim()
        val isComputer = place.equals(COMPUTER, ignoreCase = true)
        val location = if (isComputer) null else locations.firstOrNull { it.name.trim().equals(place, ignoreCase = true) }
        if (location == null && !isComputer) {
            val error = "Unknown place '${args.place}'. Valid places: " +
                (locations.map { it.name } + COMPUTER).joinToString { "'$it'" } + "."
            return ToolCallResult(
                JsonSnake.encodeToString(RemindResult(success = false, errorMessage = error)),
                SemanticResult.GenericFailure(error, llmRecoverable = true)
            )
        }

        return try {
            val reminderId = location?.let { reminders.createGeofenceReminder(args.message, it, context.itemSource()) }
                ?: reminders.createReminder(args.message, deadline = null, listId = null, notifyBefore = null, source = context.itemSource(), place = COMPUTER)
            ToolCallResult(
                JsonSnake.encodeToString(RemindResult(success = true, reminderId = reminderId)),
                SemanticResult.TaskCreation(title = args.message, deadline = null)
            )
        } catch (e: Exception) {
            logger.e(e) { "Failed to create location reminder" }
            ToolCallResult(
                JsonSnake.encodeToString(RemindResult(success = false, errorMessage = e.message)),
                SemanticResult.GenericFailure(e.message)
            )
        }
    }

    companion object {
        const val TOOL_NAME = "create_location_reminder"
        const val TOOL_DESCRIPTION = "Set a reminder for when the user is at a place instead of at a time: one of their saved places (notifies on arrival) or their computer."
        private val logger = Logger.withTag("LocationReminderTool")
    }
}

private const val COMPUTER = "computer"
