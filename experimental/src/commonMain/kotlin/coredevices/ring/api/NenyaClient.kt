package coredevices.ring.api

import co.touchlab.kermit.Logger
import coredevices.api.ApiClient
import coredevices.indexai.data.MessageContentPartListSerializer
import coredevices.indexai.data.entity.ContentPartType
import coredevices.indexai.data.entity.ConversationMessageDocument
import coredevices.indexai.data.entity.MessageContentPart
import coredevices.indexai.data.entity.MessageRole
import coredevices.indexai.data.entity.ToolCall
import coredevices.ring.BuildKonfig
import coredevices.ring.agent.CoarseLocation
import coredevices.ring.agent.ToolDeclaration
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.io.IOException
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The `error` object of a nenya failure; [code] is what to branch on. */
@Serializable
data class NenyaError(
    val code: String,
    val retryable: Boolean = false,
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("retry_after") val retryAfterSeconds: Long? = null,
) {
    val retryAfter: Duration? get() = retryAfterSeconds?.seconds

    companion object {
        const val INSUFFICIENT_INFORMATION = "insufficient_information"
        const val MODEL_REFUSED = "model_refused"
        const val CONTENT_BLOCKED = "content_blocked"
        const val MISSING_TOKEN = "missing_token"
        const val INVALID_TOKEN = "invalid_token"
        const val EMAIL_REQUIRED = "email_required"
    }
}

/** What every nenya reply carries, whether it succeeded or failed. */
sealed interface NenyaResponse {
    val success: Boolean
    val message: String?
    val error: NenyaError?
}

/** [response] is null when the reply was not nenya's own, e.g. a gateway error. */
data class NenyaResult<T : NenyaResponse>(val statusCode: HttpStatusCode, val response: T?) {
    val error: NenyaError? get() = response?.error

    /** A 200 can still be a failure, e.g. a model refusal. */
    val succeeded: Boolean get() = statusCode.isSuccess() && response?.success == true

    val retryable: Boolean get() = error?.retryable ?: (statusCode.value in 501..504)

    /** How long to wait before sending the request again, or null when the caller should give up. */
    internal val retryDelay: Duration? get() =
        (error?.retryAfter ?: RETRY_DELAY).takeIf { retryable && it <= MAX_RETRY_DELAY }

    fun describeFailure(): String =
        "$statusCode (code=${error?.code}, request=${error?.requestId}): ${response?.message}"

    private companion object {
        val RETRY_DELAY = 1.seconds
        val MAX_RETRY_DELAY = 10.seconds
    }
}

typealias RunResult = NenyaResult<RunResponse>
typealias DecisionResult = NenyaResult<DecisionResponse>
typealias SearchResult = NenyaResult<SearchResponse>

@Serializable
data class RunResponse(
    override val success: Boolean,
    override val message: String? = null,
    val conversation: List<OpenAIConversationMessage> = emptyList(),
    val language_model_used: String? = null,
    override val error: NenyaError? = null,
) : NenyaResponse

@Serializable
data class OpenAIConversationMessage(
    val role: MessageRole,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    @Serializable(with = MessageContentPartListSerializer::class)
    val content: List<MessageContentPart>? = null,
    @SerialName("tool_calls")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val tool_calls: List<ToolCall>? = emptyList(),
    @SerialName("tool_call_id")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val tool_call_id: String? = null
) {
    fun toConversationMessage(model: String? = null) = ConversationMessageDocument(
        role = role,
        content = content
            ?.filter { it.type == ContentPartType.text }
            ?.ifEmpty { null }
            ?.joinToString("\n") { it.text ?: "" },
        tool_calls = tool_calls,
        tool_call_id = tool_call_id,
        language_model_used = model,
    )
}

/** Language model selection, mirrors nenya's `model_type` values. */
@Serializable
enum class NenyaModel {
    @SerialName("default") Default,
    @SerialName("search") Search,
    //@SerialName("high_capability") HighCapability,
}

@Serializable
private data class RunRequestData(
    val device_tool_specifications: List<ToolDeclaration>,
    val conversation_history: List<ConversationMessageDocument>,
    val additional_context: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val model_type: NenyaModel? = null,
)

/** A question for nenya's `/v2/decision`, in Jev wire form. */
@Serializable
sealed interface DecisionQuestion {
    /** Yes/no question; [yes] and [no] optionally describe what counts as each outcome. */
    @Serializable
    @SerialName("noul")
    data class Noul(
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val instructions: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val criteria: Criteria? = null,
    ) : DecisionQuestion {
        @Serializable
        data class Criteria(
            @SerialName("true")
            @EncodeDefault(EncodeDefault.Mode.NEVER)
            val yes: String? = null,
            @SerialName("false")
            @EncodeDefault(EncodeDefault.Mode.NEVER)
            val no: String? = null,
        )
    }

    /** Picks one of the [criteria] keys; each value optionally describes when that choice applies. */
    @Serializable
    @SerialName("choice")
    data class Choice(
        val criteria: Map<String, String?>,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val instructions: String? = null,
    ) : DecisionQuestion

    /** Rates against ordered level descriptions; a level's index is its score. */
    @Serializable
    @SerialName("score")
    data class Score(
        val criteria: List<String>,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val instructions: String? = null,
    ) : DecisionQuestion
}

@Serializable
sealed interface DecisionAnswer {
    /** [probability] of a yes answer, 0 to 1. */
    @Serializable
    @SerialName("noul")
    data class Noul(@SerialName("noul") val probability: Double) : DecisionAnswer

    @Serializable
    @SerialName("choice")
    data class Choice(
        val choice: String,
        val confidence: Double,
        val probabilities: Map<String, Double>,
    ) : DecisionAnswer

    /** [score] is the probability-weighted average level, so it can fall between levels. */
    @Serializable
    @SerialName("score")
    data class Score(
        val score: Double,
        val confidence: Double,
        val legend: Map<Int, String>,
        val probabilities: Map<Int, Double>,
    ) : DecisionAnswer
}

@Serializable
data class DecisionUsage(
    @SerialName("input_tokens") val inputTokens: Int? = null,
    @SerialName("output_tokens") val outputTokens: Int? = null,
)

@Serializable
data class DecisionResponse(
    override val success: Boolean,
    override val message: String? = null,
    val answers: Map<String, DecisionAnswer> = emptyMap(),
    val model: String? = null,
    val usage: DecisionUsage? = null,
    override val error: NenyaError? = null,
) : NenyaResponse

@Serializable
internal data class DecisionRequestData(
    val state: JsonElement,
    val questions: Map<String, DecisionQuestion>,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val model: String? = null,
)

@Serializable
data class SearchSummary(
    val cliffsnotes: String,
    val detail: String = "",
)

@Serializable
data class SearchSource(
    val title: String,
    val url: String,
    @SerialName("site_name") val siteName: String? = null,
    val favicon: String? = null,
)

@Serializable
data class SearchResponse(
    override val success: Boolean,
    override val message: String? = null,
    val summary: SearchSummary? = null,
    val sources: List<SearchSource> = emptyList(),
    @SerialName("language_model_used") val languageModelUsed: String? = null,
    override val error: NenyaError? = null,
) : NenyaResponse

@Serializable
private data class SearchRequestData(
    val query: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val latitude: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val longitude: Double? = null,
)

interface NenyaClient {
    companion object {
        const val RETRY_COUNT = 3
    }
    /**
     * Run an iteration of the agent.
     * @param input The input to the agent, or null to run the agent without input.
     * @param recordingId The ID of the recording feed entry to which this conversation belongs.
     * @param toolSpecs The specifications of the available tools to run.
     * @param timezone The timezone of the user.
     * @param model The language model to use for the run.
     * @return The result of the run.
     */
    suspend fun run(
        conversationHistory: List<ConversationMessageDocument> = emptyList(),
        toolSpecs: List<ToolDeclaration> = emptyList(),
        additionalContext: String = "",
        timezone: TimeZone = TimeZone.currentSystemDefault(),
        model: NenyaModel = NenyaModel.Default,
    ): RunResult

    /**
     * Ask fast structured questions about [state] (text, or a JSON object/array).
     * @param questions The questions, keyed by the name their answer is returned under.
     * @param model Jev model override, or null for the server default.
     */
    suspend fun decide(
        state: JsonElement,
        questions: Map<String, DecisionQuestion>,
        model: String? = null,
    ): DecisionResult

    /**
     * Answer [query] from a web search.
     * @param location Where the user is, so that searches for things nearby find them.
     */
    suspend fun search(query: String, location: CoarseLocation? = null): SearchResult
}

suspend fun NenyaClient.decide(
    state: String,
    questions: Map<String, DecisionQuestion>,
    model: String? = null,
): DecisionResult = decide(JsonPrimitive(state), questions, model)

class NenyaClientImpl(config: ApiConfig): NenyaClient, ApiClient(config.version) {
    private val baseUrl = config.nenyaUrl
    private val logger = Logger.withTag("NenyaClientImpl")
    private val responseJson = Json { ignoreUnknownKeys = true }

    override suspend fun run(
        conversationHistory: List<ConversationMessageDocument>,
        toolSpecs: List<ToolDeclaration>,
        additionalContext: String,
        timezone: TimeZone,
        model: NenyaModel
    ): RunResult = post(
        "/v2/run",
        RunRequestData(
            device_tool_specifications = toolSpecs,
            conversation_history = conversationHistory,
            additional_context = additionalContext,
            model_type = model.takeIf { it != NenyaModel.Default }
        ),
        RunResponse.serializer(),
    )

    override suspend fun decide(
        state: JsonElement,
        questions: Map<String, DecisionQuestion>,
        model: String?,
    ): DecisionResult = post("/v2/decision", DecisionRequestData(state, questions, model), DecisionResponse.serializer())

    override suspend fun search(query: String, location: CoarseLocation?): SearchResult = post(
        "/v2/search",
        SearchRequestData(query, location?.latitude, location?.longitude),
        SearchResponse.serializer(),
    )

    /**
     * Posts [body] and decodes the reply, which has one shape whether it succeeded or failed.
     * Failures nenya calls transient are retried; a network error is rethrown once tries run out.
     */
    private suspend inline fun <reified B, T : NenyaResponse> post(
        path: String,
        body: B,
        responseSerializer: DeserializationStrategy<T>,
    ): NenyaResult<T> {
        var result: NenyaResult<T>? = null
        for (attempt in 1..NenyaClient.RETRY_COUNT) {
            val reply = try {
                client.post("$baseUrl$path") {
                    contentType(ContentType.Application.Json)
                    accept(ContentType.Application.Json)
                    if (BuildKonfig.NENYA_DEBUG_TOKEN.isNotEmpty()) {
                        bearerAuth(BuildKonfig.NENYA_DEBUG_TOKEN)
                    } else {
                        firebaseAuth()
                    }
                    setBody(body)
                }
            } catch (e: Exception) {
                logger.w(e) { "Error while requesting $path, try: $attempt" }
                if (attempt == NenyaClient.RETRY_COUNT && e is IOException) { // Rethrow network errors
                    throw e
                }
                delay(1.seconds)
                continue
            }
            val decoded = NenyaResult(reply.status, reply.decodeOrNull(responseSerializer))
            if (decoded.succeeded) {
                return decoded
            }
            logger.w { "Received error response from $path (try $attempt): ${decoded.describeFailure()}" }
            result = decoded
            val retryDelay = decoded.retryDelay
            if (retryDelay == null || attempt == NenyaClient.RETRY_COUNT) {
                break
            }
            delay(retryDelay)
        }
        return result ?: NenyaResult(HttpStatusCode.InternalServerError, null)
    }

    private suspend fun <T> HttpResponse.decodeOrNull(serializer: DeserializationStrategy<T>): T? = try {
        responseJson.decodeFromString(serializer, bodyAsText())
    } catch (e: IllegalArgumentException) {
        null
    }
}
