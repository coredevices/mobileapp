package coredevices.ring.agent

import co.touchlab.kermit.Logger
import coredevices.indexai.agent.AgentToolCall
import coredevices.indexai.agent.ToolCallingAgent
import coredevices.indexai.data.entity.AnswerSource
import coredevices.indexai.data.entity.ConversationMessageDocument
import coredevices.indexai.data.entity.MessageRole
import coredevices.indexai.data.entity.MessageTag
import coredevices.mcp.SessionContext
import coredevices.mcp.client.McpSession
import coredevices.mcp.client.McpSessionTool
import coredevices.mcp.data.SemanticResult
import coredevices.ring.api.NenyaClient
import coredevices.ring.api.NenyaError
import coredevices.ring.api.SearchResult
import coredevices.ring.database.room.repository.ItemRepository
import coredevices.ring.service.indexfeed.ItemFactory
import kotlinx.io.IOException
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

/**
 * Online agent backed by nenya's web search. One request produces an answer that is
 * persisted as an answer item and emitted as an assistant message tagged
 * [MessageTag.AnswerResponse] with its sources. It has no tool-calling loop, so it inherits
 * [ToolCallingAgent] directly rather than [coredevices.indexai.agent.IterativeAgent].
 */
class SearchAgentNenya(
    private val nenyaClient: NenyaClient,
    private val itemFactory: ItemFactory,
    private val itemRepository: ItemRepository,
    conversation: List<ConversationMessageDocument>,
) : KoinComponent, ToolCallingAgent(conversation) {
    override val label = "Nenya"
    override val isCloud = true

    override val logger: Logger = Logger.withTag("SearchAgentNenya")

    private val LLMLocationProvider: LLMLocationProvider by inject()

    override suspend fun send(
        input: String,
        mcpSession: McpSession,
        sessionContext: SessionContext,
        includePromptsFromMcps: Map<String, Set<String>>,
        skipToolExecution: Boolean,
    ) {
        emit(ConversationMessageDocument(role = MessageRole.user, content = input))
        val result = try {
            nenyaClient.search(input, LLMLocationProvider.currentLocation())
        } catch (e: IOException) {
            throw AgentNetworkException("Network error when searching: ${e.message}", e)
        }
        val answer = try {
            result.answerOrThrow()
        } catch (e: NenyaFailureException) {
            logger.e(e) { "Search failed" }
            emit(searchFailureMessage(e))
            return
        }
        val itemId = sessionContext.recordingFirestoreId?.let { recordingId ->
            persistAnswerItem(recordingId, sessionContext.timeBase ?: Clock.System.now(), input, answer.text)
        }
        emit(
            ConversationMessageDocument(
                role = MessageRole.assistant,
                content = answer.text,
                language_model_used = answer.model,
                messageTags = listOf(MessageTag.AnswerResponse(itemId, answer.sources, answer.cliffsnotes)),
            )
        )
    }

    private suspend fun persistAnswerItem(recordingId: String, createdAt: Instant, question: String, answer: String): String? {
        val item = itemFactory.answerItem(recordingId, createdAt, question, answer, toolCallId = null)
        val itemId = itemFactory.simpleUid()
        return runCatching { itemRepository.setItem(itemId, item) }
            .onFailure { logger.e(it) { "Failed to persist answer item" } }
            .map { itemId }
            .getOrNull()
    }

    // Search does not use the iterative tool-calling contract.
    override suspend fun runInference(
        input: String,
        history: List<ConversationMessageDocument>,
        tools: List<McpSessionTool>,
        mcpSession: McpSession,
        sessionContext: SessionContext,
        includePromptsFromMcps: Map<String, Set<String>>
    ): ConversationMessageDocument =
        throw UnsupportedOperationException("SearchAgentNenya does not use the inference loop")

    override fun decodeToolCalls(
        assistantMessage: ConversationMessageDocument
    ): List<AgentToolCall> = emptyList()
}

internal data class SearchAnswer(
    val text: String,
    val sources: List<AnswerSource>,
    val model: String?,
    val cliffsnotes: String? = null,
)

private const val NO_RESULTS = "No results"
private const val SEARCH_FAILED = "Search failed"

/** A failed search as the feed and notifications show a failed action; no tool call issued it. */
internal fun searchFailureMessage(failure: NenyaFailureException): ConversationMessageDocument {
    val text = failure.userMessage ?: SEARCH_FAILED
    return ConversationMessageDocument(
        role = MessageRole.tool,
        content = text,
        tool_call_id = Uuid.random().toString(),
        semantic_result = SemanticResult.GenericFailure(userErrorMessage = text),
        is_forced_tool = true,
    )
}

/** The answer in a search reply. A failure throws, as [AgentNetworkException] when retrying may help. */
internal fun SearchResult.answerOrThrow(): SearchAnswer {
    val summary = response?.summary
    if (succeeded && response != null && summary != null) {
        return SearchAnswer(
            text = listOf(summary.cliffsnotes, summary.detail).filter { it.isNotBlank() }.joinToString("\n\n"),
            sources = response.sources.map { AnswerSource(title = it.title, siteName = it.siteName, url = it.url, favicon = it.favicon) },
            model = response.languageModelUsed,
            cliffsnotes = summary.cliffsnotes,
        )
    }
    val error = response?.error
    if (error?.code == NenyaError.INSUFFICIENT_INFORMATION) {
        return SearchAnswer(NO_RESULTS, emptyList(), response?.languageModelUsed)
    }
    throw toException("searching")
}
