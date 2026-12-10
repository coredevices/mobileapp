package coredevices.ring.agent.builtin_servlets.messaging

import coredevices.indexai.util.JsonSnake
import coredevices.mcp.BuiltInMcpTool
import coredevices.mcp.SessionContext
import coredevices.mcp.data.SemanticResult
import coredevices.mcp.data.ToolCallResult
import coredevices.ring.agent.toolschema.builtinToolDefinitions
import coredevices.toolschema.ToolDefinition
import coredevices.toolschema.ToolParam
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.database.entity.ChatContact
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Sends an SMS (Android) or iMessage (iOS) to one of the user's Chat contacts. */
class SendTextMessageTool : BuiltInMcpTool(
    definition = builtinToolDefinitions.getValue(TOOL_NAME),
), KoinComponent {
    private val libPebble: LibPebble by inject()

    companion object {
        const val TOOL_NAME = "send_text_message"
        const val TOOL_DESCRIPTION =
            "Sends a text message to one of the user's Chat contacts. Use when the user asks you to 'text' or 'send a message to' one of them."
    }

    @ToolDefinition(servlet = MESSAGING_SERVLET_NAME, name = TOOL_NAME, description = TOOL_DESCRIPTION)
    @Serializable
    private data class SendTextArgs(
        @ToolParam("The name of the Chat contact to text.")
        val contactName: String,
        @ToolParam("The message to send.")
        val text: String,
    )

    override suspend fun call(jsonInput: String, context: SessionContext): ToolCallResult {
        val args = JsonSnake.decodeFromString<SendTextArgs>(jsonInput)
        val text = args.text.trim()
        if (text.isEmpty()) return failure("Nothing to send", llmRecoverable = true)
        val matches = libPebble.chatFavourites.first().bestMatches(args.contactName)
        val contact = when (matches.size) {
            0 -> return failure("No Chat contact matches '${args.contactName}'", forceFallbackTool = true)
            1 -> matches.single()
            else -> return failure("'${args.contactName}' matches ${matches.joinToString { it.name }}", llmRecoverable = true)
        }
        return if (libPebble.sendChatMessage(contact.number, text)) {
            ToolCallResult("{\"success\": true}", SemanticResult.MessageSent(recipientName = contact.name, text = text))
        } else {
            failure("Failed to send the message to ${contact.name}")
        }
    }

    private fun failure(message: String, llmRecoverable: Boolean = false, forceFallbackTool: Boolean = false) = ToolCallResult(
        buildJsonObject {
            put("success", false)
            put("error_message", message)
        }.toString(),
        SemanticResult.GenericFailure(message, llmRecoverable = llmRecoverable, forceFallbackTool = forceFallbackTool),
    )
}

internal fun List<ChatContact>.bestMatches(query: String): List<ChatContact> {
    val scored = map { it to nameMatch(query, it.name) }
    val best = scored.maxOfOrNull { it.second }?.takeIf { it != NameMatch.None } ?: return emptyList()
    return scored.filter { it.second == best }.map { it.first }
}
