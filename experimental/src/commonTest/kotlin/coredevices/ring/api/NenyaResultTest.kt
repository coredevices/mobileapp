package coredevices.ring.api

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class NenyaResultTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun run(status: HttpStatusCode, body: String?) =
        RunResult(status, body?.let { json.decodeFromString(RunResponse.serializer(), it) })

    private fun failure(code: String, retryable: Boolean, retryAfter: Int? = null): String {
        val wait = retryAfter?.let { ", \"retry_after\": $it" }.orEmpty()
        return """{"success": false, "message": "Failed.", "language_model_used": null,
            "error": {"code": "$code", "retryable": $retryable, "request_id": "abc123"$wait}}"""
    }

    @Test
    fun everyEndpointsFailureCarriesTheErrorObject() {
        val error = NenyaError("upstream_rate_limited", retryable = true, requestId = "abc123", retryAfterSeconds = 2)
        val body = failure("upstream_rate_limited", retryable = true, retryAfter = 2)

        assertEquals(error, json.decodeFromString(RunResponse.serializer(), body).error)
        assertEquals(error, json.decodeFromString(DecisionResponse.serializer(), body).error)
        assertEquals(error, json.decodeFromString(SearchResponse.serializer(), body).error)
        assertEquals(2.seconds, error.retryAfter)
    }

    @Test
    fun validationFailureDecodesBesideItsDetail() {
        val response = json.decodeFromString(
            RunResponse.serializer(),
            """{"detail": [{"type": "missing", "loc": ["body", "conversation_history"], "msg": "Field required"}],
                "success": false, "message": "Invalid request body.",
                "error": {"code": "invalid_request", "retryable": false, "request_id": "abc123"}}""",
        )
        assertEquals("invalid_request", response.error?.code)
    }

    @Test
    fun aRefusalIsAFailureDespiteIts200() {
        val result = run(HttpStatusCode.OK, failure(NenyaError.MODEL_REFUSED, retryable = false))
        assertFalse(result.succeeded)
        assertFalse(result.retryable)
        assertNull(result.retryDelay)
    }

    @Test
    fun retryableFailuresAreRetriedAfterTheWaitNenyaNames() {
        val unavailable = run(HttpStatusCode.BadGateway, failure("upstream_unavailable", retryable = true))
        assertTrue(unavailable.retryable)
        assertEquals(1.seconds, unavailable.retryDelay)

        val limited = run(HttpStatusCode.BadGateway, failure("upstream_rate_limited", retryable = true, retryAfter = 3))
        assertEquals(3.seconds, limited.retryDelay)
    }

    @Test
    fun aLongWaitIsLeftToTheCaller() {
        val limited = run(HttpStatusCode.BadGateway, failure("upstream_rate_limited", retryable = true, retryAfter = 60))
        assertTrue(limited.retryable)
        assertNull(limited.retryDelay)
    }

    @Test
    fun nenyasVerdictOverridesTheStatus() {
        val rejected = run(HttpStatusCode.BadGateway, failure("upstream_rejected", retryable = false))
        assertFalse(rejected.retryable)
        assertNull(rejected.retryDelay)

        val unusable = run(HttpStatusCode.InternalServerError, failure("upstream_invalid_response", retryable = true))
        assertTrue(unusable.retryable)
    }

    @Test
    fun repliesWithoutAnErrorObjectGoByTheirStatus() {
        assertTrue(run(HttpStatusCode.GatewayTimeout, null).retryable)
        assertTrue(run(HttpStatusCode.BadGateway, """{"success": false, "message": "Failed."}""").retryable)
        assertFalse(run(HttpStatusCode.InternalServerError, """{"success": false, "message": "Failed."}""").retryable)
        assertFalse(run(HttpStatusCode.NotFound, null).retryable)
    }
}
