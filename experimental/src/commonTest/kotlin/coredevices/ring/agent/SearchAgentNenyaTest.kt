package coredevices.ring.agent

import coredevices.indexai.data.entity.AnswerSource
import coredevices.ring.api.SearchResponse
import coredevices.ring.api.SearchResult
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SearchAgentNenyaTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun result(status: HttpStatusCode, body: String?) =
        SearchResult(status, body?.let { json.decodeFromString(SearchResponse.serializer(), it) })

    private fun failure(code: String, retryable: Boolean) =
        """{"success": false, "message": "Failed.", "language_model_used": null,
            "error": {"code": "$code", "retryable": $retryable, "request_id": "abc123"}}"""

    @Test
    fun answerIsBothSummaryPartsWithItsSources() {
        val answer = result(
            HttpStatusCode.OK,
            """{"success": true,
                "summary": {"cliffsnotes": "Pogačar won.", "detail": "It was his fifth title."},
                "queries": ["Who won the Tour?"],
                "sources": [
                    {"title": "Tour results", "url": "https://pages.example/tour", "site_name": "Pages",
                     "favicon": "https://imgs.example/favicon", "thumbnail": null, "description": "All about it."},
                    {"title": "Tour de France", "url": "https://encyclopedia.example/tour", "site_name": null,
                     "favicon": null, "thumbnail": null, "description": null}
                ],
                "language_model_used": "provider/model"}""",
        ).answerOrThrow()

        assertEquals("Pogačar won.\n\nIt was his fifth title.", answer.text)
        assertEquals("Pogačar won.", answer.cliffsnotes)
        assertEquals(
            listOf(
                AnswerSource("Tour results", "Pages", "https://pages.example/tour", "https://imgs.example/favicon"),
                AnswerSource("Tour de France", null, "https://encyclopedia.example/tour", null),
            ),
            answer.sources,
        )
        assertEquals("provider/model", answer.model)
    }

    @Test
    fun oneLineAnswerStandsAlone() {
        val answer = result(
            HttpStatusCode.OK,
            """{"success": true, "summary": {"cliffsnotes": "Pogačar won.", "detail": ""}, "sources": []}""",
        ).answerOrThrow()
        assertEquals("Pogačar won.", answer.text)
    }

    @Test
    fun insufficientInformationIsAnAnswerWithoutSources() {
        val answer = result(
            HttpStatusCode.OK,
            """{"success": false, "message": "Search did not find enough information to answer.",
                "language_model_used": "provider/model",
                "error": {"code": "insufficient_information", "retryable": false, "request_id": "abc123",
                          "queries": ["q"], "sources": [{"title": "T", "url": "https://pages.example"}]}}""",
        ).answerOrThrow()
        assertEquals("No results", answer.text)
        assertNull(answer.cliffsnotes)
        assertEquals(emptyList(), answer.sources)
    }

    @Test
    fun failuresNenyaCallsRetryableAreNetworkErrors() {
        assertFailsWith<AgentNetworkException> {
            result(HttpStatusCode.BadGateway, failure("upstream_unavailable", retryable = true)).answerOrThrow()
        }
        assertFailsWith<AgentNetworkException> {
            result(HttpStatusCode.ServiceUnavailable, failure("auth_unavailable", retryable = true)).answerOrThrow()
        }
    }

    @Test
    fun otherFailuresAreNotRetried() {
        for ((status, code) in listOf(
            HttpStatusCode.BadGateway to "upstream_rejected",
            HttpStatusCode.ServiceUnavailable to "search_unconfigured",
            HttpStatusCode.Unauthorized to "invalid_token",
            HttpStatusCode.OK to "model_refused",
        )) {
            val thrown = assertFailsWith<NenyaFailureException>(code) {
                result(status, failure(code, retryable = false)).answerOrThrow()
            }
            assertEquals(code, thrown.error?.code)
        }
    }

    @Test
    fun gatewayErrorsWithoutANenyaBodyAreNetworkErrors() {
        assertFailsWith<AgentNetworkException> {
            result(HttpStatusCode.GatewayTimeout, null).answerOrThrow()
        }
        assertFailsWith<NenyaFailureException> {
            result(HttpStatusCode.NotFound, null).answerOrThrow()
        }
    }
}
