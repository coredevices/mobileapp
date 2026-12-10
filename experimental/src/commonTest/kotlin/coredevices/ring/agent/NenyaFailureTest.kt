package coredevices.ring.agent

import coredevices.indexai.data.entity.MessageRole
import coredevices.mcp.data.SemanticResult
import coredevices.ring.api.NenyaError
import coredevices.ring.api.RunResponse
import coredevices.ring.api.RunResult
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NenyaFailureTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun result(status: HttpStatusCode, body: String?) =
        RunResult(status, body?.let { json.decodeFromString(RunResponse.serializer(), it) })

    private fun failure(code: String, retryable: Boolean) =
        """{"success": false, "message": "Failed.", "language_model_used": "provider/model",
            "error": {"code": "$code", "retryable": $retryable, "request_id": "abc123"}}"""

    @Test
    fun turnIsTheLastMessageOfTheConversation() {
        val turn = result(
            HttpStatusCode.OK,
            """{"success": true,
                "conversation": [
                    {"role": "user", "content": "Hi"},
                    {"role": "assistant", "content": "Hello", "refusal": null, "tool_calls": null}
                ],
                "language_model_used": "provider/model"}""",
        ).turnOrThrow()

        assertEquals(MessageRole.assistant, turn.role)
        assertEquals("Hello", turn.content)
        assertEquals("provider/model", turn.language_model_used)
    }

    @Test
    fun retryableFailuresAreNetworkErrors() {
        for ((status, code) in listOf(
            HttpStatusCode.BadGateway to "upstream_unavailable",
            HttpStatusCode.BadGateway to "upstream_rate_limited",
            HttpStatusCode.InternalServerError to "upstream_invalid_response",
            HttpStatusCode.ServiceUnavailable to "auth_unavailable",
        )) {
            assertFailsWith<AgentNetworkException>(code) {
                result(status, failure(code, retryable = true)).turnOrThrow()
            }
        }
        assertFailsWith<AgentNetworkException> { result(HttpStatusCode.GatewayTimeout, null).turnOrThrow() }
    }

    @Test
    fun otherFailuresAreNotRetriedAndNameTheRequest() {
        for ((status, code) in listOf(
            HttpStatusCode.BadGateway to "upstream_error",
            HttpStatusCode.BadGateway to "upstream_rejected",
            HttpStatusCode.InternalServerError to "tool_call_validation_failed",
            HttpStatusCode.InternalServerError to "response_truncated",
            HttpStatusCode.UnprocessableEntity to "invalid_request",
        )) {
            val thrown = assertFailsWith<NenyaFailureException>(code) {
                result(status, failure(code, retryable = false)).turnOrThrow()
            }
            assertEquals(code, thrown.error?.code)
            assertNull(thrown.userMessage, code)
            assertTrue("request=abc123" in thrown.message.orEmpty(), code)
        }
    }

    @Test
    fun aDeclinedTurnFailsInsteadOfBeingReadAsAnAnswer() {
        for (code in listOf(NenyaError.MODEL_REFUSED, NenyaError.CONTENT_BLOCKED)) {
            val thrown = assertFailsWith<NenyaFailureException>(code) {
                result(HttpStatusCode.OK, failure(code, retryable = false)).turnOrThrow()
            }
            assertEquals("The assistant declined this request", thrown.userMessage)
        }
    }

    @Test
    fun rejectedTokensAskTheUserToLogIn() {
        for (code in listOf(NenyaError.MISSING_TOKEN, NenyaError.INVALID_TOKEN, NenyaError.EMAIL_REQUIRED)) {
            val thrown = assertFailsWith<NenyaFailureException>(code) {
                result(HttpStatusCode.Unauthorized, failure(code, retryable = false)).turnOrThrow()
            }
            assertEquals("Login required for cloud processing", thrown.userMessage)
        }
    }

    @Test
    fun aSuccessWithoutATurnIsAFailure() {
        assertFailsWith<NenyaFailureException> {
            result(HttpStatusCode.OK, """{"success": true, "conversation": []}""").turnOrThrow()
        }
        assertFailsWith<NenyaFailureException> { result(HttpStatusCode.OK, null).turnOrThrow() }
    }

    @Test
    fun aFailedSearchIsShownAsAFailedAction() {
        val declined = searchFailureMessage(
            NenyaFailureException(NenyaError(NenyaError.MODEL_REFUSED), "Failed when searching")
        )
        assertEquals(MessageRole.tool, declined.role)
        assertEquals(
            SemanticResult.GenericFailure(userErrorMessage = "The assistant declined this request"),
            declined.semantic_result,
        )

        val unconfigured = searchFailureMessage(
            NenyaFailureException(NenyaError("search_unconfigured"), "Failed when searching")
        )
        assertEquals(SemanticResult.GenericFailure(userErrorMessage = "Search failed"), unconfigured.semantic_result)
    }
}
