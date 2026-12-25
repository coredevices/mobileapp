package coredevices.ring.agent.builtin_servlets.reminders

import co.touchlab.kermit.Logger
import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.lists_plugin_write_denied
import coreapp.ring.generated.resources.shopping_add_failed
import coreapp.ring.generated.resources.shopping_plugin_unavailable
import coredevices.indexai.time.HumanDateTimeParser
import coredevices.indexai.time.InterpretedDateTime
import coredevices.indexai.util.JsonSnake
import coredevices.mcp.BuiltInMcpTool
import coredevices.mcp.SessionContext
import coredevices.mcp.asFrozenClock
import coredevices.mcp.data.SemanticResult
import coredevices.mcp.data.ToolCallResult
import coredevices.ring.agent.builtin_servlets.DESTINATION_ARG
import coredevices.ring.agent.builtin_servlets.LIST_ITEM_DESTINATION_DESCRIPTION
import coredevices.ring.agent.integrations.ReminderListEntry
import coredevices.ring.agent.integrations.fuzzyFilter
import coredevices.ring.agent.integrations.itemSource
import coredevices.ring.agent.integrations.providers.IntegrationProviderRepository
import coredevices.ring.agent.integrations.providers.IntegrationSupport
import coredevices.ring.agent.integrations.providers.externalDestination
import coredevices.ring.agent.pebble_plugin.ADD_ITEMS
import coredevices.ring.agent.pebble_plugin.PblPluginIntegrationProvider
import coredevices.ring.agent.toolschema.builtinToolDefinitions
import coredevices.ring.data.entity.room.indexfeed.CachedList
import coredevices.ring.database.room.repository.ListRepository
import coredevices.toolschema.ToolDefinition
import coredevices.toolschema.ToolParam
import coredevices.util.capitalizeFirstWord
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class ListTool(
    private val providers: IntegrationProviderRepository,
    private val errorText: suspend (StringResource) -> String = { getString(it) },
) : BuiltInMcpTool(
    definition = builtinToolDefinitions.getValue(TOOL_NAME),
    extraContext = """
        Never guess 'reminder_date_time_human' — only pass a time the user actually said, otherwise omit it.
    """.trimIndent()
), KoinComponent {
    private val listRepo: ListRepository by inject()

    companion object Companion {
        const val TOOL_NAME = "create_list_item"
        const val TOOL_DESCRIPTION = "Add an item to a shopping list, grocery list, or to-do list. Only use when the user names a list or asks to add or buy something, not for a bare item name like 'tortilla chips'."
        private val logger = Logger.withTag(ReminderTool::class.simpleName!!)

        /**
         * Resolves a list-name hint from the model to a list's firestoreId.
         * Prefers a title match (covers user-renamed and custom lists), then
         * falls back to the stable seed marker so built-in lists keep resolving
         * by their original keyword after a rename. The model is still prompted
         * to use 'todo', which no longer matches the renamed "Reminders" title
         * but does match its unchanged seed ("todos").
         */
        fun matchListIdByHint(lists: List<CachedList>, hint: String): String? {
            if (hint.isBlank()) return null
            return matchLists(lists, hint)
                ?: hintSynonyms.firstNotNullOfOrNull { (word, alternates) ->
                    if (hint.lowercase().contains(word)) {
                        alternates.firstNotNullOfOrNull { matchLists(lists, it) }
                    } else null
                }
        }

        // Spoken names that don't literally match a seeded list title.
        private val hintSynonyms = listOf(
            "groceries" to listOf("grocery", "shopping"),
            "grocery" to listOf("groceries", "shopping"),
        )

        private fun matchLists(lists: List<CachedList>, hint: String): String? {
            fun bestMatchOn(key: (CachedList) -> String?): String? = lists
                .mapNotNull { list -> key(list)?.let { ReminderListEntry(list.firestoreId, it) } }
                .fuzzyFilter(hint)
                .firstOrNull()
                ?.id
            return bestMatchOn { it.title } ?: bestMatchOn { it.seed }
        }
    }

    @ToolDefinition(
        servlet = ListServlet.NAME,
        name = TOOL_NAME,
        description = TOOL_DESCRIPTION,
        localModelServlet = ReminderServlet.NAME,
    )
    @Serializable
    private data class ListItemArgs(
        @ToolParam("The name of the list to add the item to e.g. 'shopping', 'todo'. " + "Use a short search term keyword, e.g. 'shopping' instead of 'my shopping list' to improve matching with existing lists.")
        val list_name: String,
        @ToolParam("The text of the list item to add")
        val message: String,
        @ToolParam("If provided by the user, the date and/or time to remind the user of the list item in human readable format. Must be in English — translate it if the user spoke another language. e.g. 'tomorrow at 13:00'")
        val reminder_date_time_human: String? = null,
        @ToolParam(LIST_ITEM_DESTINATION_DESCRIPTION)
        val destination: String? = null,
    )

    @Serializable
    data class ListAddResult(
        val success: Boolean,
        val errorMessage: String? = null,
        val id: String? = null
    )

    override suspend fun getExtraContext(): String? {
        val base = super.getExtraContext()
        if (!providers.hasShoppingOverride) return base
        return """
            $base
            For shopping or grocery adds without a named destination, custom list or reminder time (e.g. "Add eggs to my shopping list"),
            use only $TOOL_NAME with list_name='shopping' and omit destination. It routes to the user's selected plugin.
            This takes precedence over plugin defaults. Never retry with another destination.
            If the user explicitly names a shopping plugin, use that plugin's add_items instead.
        """.trimIndent()
    }

    override suspend fun call(jsonInput: String, context: SessionContext): ToolCallResult {
        val input = JsonSnake.decodeFromString<ListItemArgs>(jsonInput)
        // Shopping actions cannot carry a reminder time or target an explicitly named provider.
        if (!context.fromPlugin && input.destination == null && input.reminder_date_time_human == null) {
            try {
                providers.shoppingIntegration(input.list_name)?.let { plugin ->
                    val args = buildJsonObject {
                        putJsonArray("items") { addJsonObject { put("name", input.message) } }
                    }
                    val result = plugin.callTool(ADD_ITEMS, args, context)
                    val failure = result.semanticResult as? SemanticResult.GenericFailure ?: return result
                    return result.copy(
                        semanticResult = SemanticResult.GenericFailure(
                            failure.userErrorMessage?.takeIf { it.isNotBlank() }
                                ?: errorText(Res.string.shopping_add_failed)
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (e is IntegrationProviderRepository.ShoppingPluginUnavailable) {
                    errorText(Res.string.shopping_plugin_unavailable)
                } else {
                    logger.w(e) { "Shopping plugin dispatch failed" }
                    errorText(Res.string.shopping_add_failed)
                }
                return ToolCallResult(
                    JsonSnake.encodeToString(ListAddResult(false, message)),
                    SemanticResult.GenericFailure(message),
                )
            }
        }
        val listItemArgs = input.copy(message = input.message.capitalizeFirstWord())
        val instant = listItemArgs.reminder_date_time_human?.let {
            val tz = TimeZone.currentSystemDefault()
            // Anchor time resolution to when the user actually spoke. When that's unknown, only
            // absolute times can fall back to the current clock; relative ones are refused.
            val timeBase = context.timeBase
            val anchor = timeBase ?: Clock.System.now()
            val parser = HumanDateTimeParser(clock = anchor.asFrozenClock(), timeZone = tz)
            val parsed = parser.parse(listItemArgs.reminder_date_time_human)
            if (timeBase == null && parsed is InterpretedDateTime.Relative) {
                return ToolCallResult(
                    JsonSnake.encodeToString(
                        ListAddResult(
                            success = false,
                            errorMessage = "Cannot resolve relative time '$it': the recording's " +
                                    "original time is unknown. Use an absolute time, or create " +
                                    "the item without a reminder time."
                        )
                    ),
                    SemanticResult.GenericFailure(
                        "Couldn't determine when the recording was made",
                        llmRecoverable = true
                    )
                )
            }
            when (parsed) {
                is InterpretedDateTime.AbsoluteDate -> {
                    val resolved = parsed.resolveDefaultTime(Clock.System.now(), tz)
                    logger.d { "Parsed absolute date: $parsed resolved to $resolved" }
                    resolved
                }
                is InterpretedDateTime.AbsoluteDateTime -> {
                    logger.d { "Parsed absolute date time: $parsed" }
                    parsed.dateTime
                }
                is InterpretedDateTime.AbsoluteTime -> {
                    logger.d { "Parsed absolute time: $parsed" }
                    val currentTime = anchor.toLocalDateTime(tz)
                    if (parsed.time < currentTime.time) {
                        // If the time has already passed today, assume it's for tomorrow
                        logger.d { "Parsed time has already passed today, assuming it's for tomorrow" }
                        LocalDateTime(
                            date = currentTime.date.plus(DatePeriod(days = 1)),
                            time = parsed.time
                        )
                    } else {
                        logger.d { "Parsed time has not passed today, assuming it's for today" }
                        LocalDateTime(
                            date = currentTime.date,
                            time = parsed.time
                        )
                    }
                }
                is InterpretedDateTime.Relative -> {
                    logger.d { "Parsed relative date time: $parsed" }
                    (anchor + parsed.duration).toLocalDateTime(tz)
                }
                null -> {
                    logger.e { "Failed to parse date time: '${listItemArgs.reminder_date_time_human}'" }
                    return ToolCallResult(
                        JsonSnake.encodeToString(
                            ListAddResult(
                                success = false,
                                errorMessage = "Failed to parse date time: '${listItemArgs.reminder_date_time_human}'. " +
                                        "Retry with the same date/time rephrased in simple English " +
                                        "like 'on August 20 at 9am' or 'tomorrow at 13:00'. " +
                                        "If it cannot be expressed that way, create the item without a reminder time."
                            )
                        ),
                        SemanticResult.GenericFailure(
                            "Failed to parse time",
                            llmRecoverable = true
                        )
                    )
                }
            }.toInstant(tz)
        }

        val provider = providers.destinationProvider(listItemArgs.destination, IntegrationSupport.List)
            ?: return ToolCallResult(
                JsonSnake.encodeToString(
                    ListAddResult(
                        success = false,
                        errorMessage = "Unknown list destination '${listItemArgs.destination}'. Use a " +
                                "name from the context, or omit $DESTINATION_ARG to use the default."
                    )
                ),
                SemanticResult.GenericFailure("Unknown list destination '${listItemArgs.destination}'", llmRecoverable = true)
            )

        // WriteIndexReminders does not grant permission to invoke another plugin as Host.
        if (context.fromPlugin && provider is PblPluginIntegrationProvider) {
            val message = errorText(Res.string.lists_plugin_write_denied)
            return ToolCallResult(
                JsonSnake.encodeToString(ListAddResult(false, message)),
                SemanticResult.GenericFailure(message),
            )
        }

        return try {
            val integration = providers.listIntegration(provider)
            val list = integration.searchForList(listItemArgs.list_name).firstOrNull()
            val itemId = integration.createListItem(
                listItemArgs.message,
                instant,
                listId = list?.id,
                source = context.itemSource(),
            )
            val resolvedListId = runCatching { resolveListIdByHint(listItemArgs.list_name) }.getOrNull()
            ToolCallResult(
                JsonSnake.encodeToString(ListAddResult(success = true, id = itemId)),
                SemanticResult.ListItemCreation(
                    content = listItemArgs.message,
                    listUsed = list?.title,
                    remindAt = instant,
                    resolvedListId = resolvedListId,
                    destination = provider.externalDestination,
                )
            )
        } catch (e: Exception) {
            logger.e(e) { "Failed to create list item" }
            ToolCallResult(
                JsonSnake.encodeToString(
                    ListAddResult(
                        success = false,
                        errorMessage = e.message
                    )
                ),
                SemanticResult.GenericFailure(e.message)
            )
        }
    }

    private suspend fun resolveListIdByHint(hint: String): String? =
        matchListIdByHint(listRepo.getAllFlow().first(), hint)
}