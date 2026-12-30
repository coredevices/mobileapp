package io.rebble.libpebblecommon.js

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.rebble.libpebblecommon.permissions.DataUsageRecorder
import io.rebble.libpebblecommon.permissions.NetworkAccess
import io.rebble.libpebblecommon.plugin.PluginNetworkVerdict
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import okio.Buffer
import okio.GzipSink
import okio.buffer
import okio.use
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private val APP = Uuid.parse("00000000-0000-0000-0000-00000000b001")
private const val URL = "https://api.example.com/weather"

private data class Recorded(val url: String, val sent: Long, val received: Long, val requests: Int)

/** The mock engine answers on a real thread, so wait on the request's job rather than virtual time. */
private suspend fun TestScope.awaitRequests() {
    // A finishing request launches another job to deliver its response.
    while (coroutineContext.job.children.any()) coroutineContext.job.children.toList().joinAll()
}

class XMLHTTPRequestManagerTest {
    private val recorded = mutableListOf<Recorded>()
    private val recorder = DataUsageRecorder { _, url, sent, received, requests -> recorded += Recorded(url, sent, received, requests) }
    private val internet = NetworkAccess { _, _ -> PluginNetworkVerdict.Allowed }
    private val nothing = NetworkAccess { _, _ -> PluginNetworkVerdict.Denied("not allowed") }
    private val sentBodies = mutableListOf<ByteArray>()
    private val sentHeaders = mutableListOf<Headers>()
    private var responseBody = "{\"temp\":12}".encodeToByteArray()
    private var responseHeaders = headersOf()
    private var beforeResponse: suspend () -> Unit = {}
    private val client = HttpClient(MockEngine { request ->
        beforeResponse()
        sentBodies += request.body.toByteArray()
        sentHeaders += request.headers
        respond(responseBody, headers = responseHeaders)
    })

    private fun CoroutineScope.manager(
        evals: MutableList<String>,
        access: NetworkAccess = internet,
        interceptor: HttpInterceptor? = null,
    ) = XMLHTTPRequestManager(this, { evals += it }, HttpInterceptorManager(listOfNotNull(interceptor), recorder), APP, client, access, recorder)

    private fun interceptor(servedLocally: Boolean) = object : HttpInterceptor {
        override val servedLocally = servedLocally
        override fun shouldIntercept(url: String) = true
        override suspend fun onIntercepted(url: String, method: String, body: String?, appUuid: Uuid) =
            InterceptResponse("{\"temp\":3}", 200)
    }

    private fun XMLHTTPRequestManager.request(async: Boolean, body: String? = null, binary: Boolean = false): Any? {
        if (dispatch("getXHRInstanceID", emptyList()) != 1) error("one request per test")
        return reopen(async, body, binary)
    }

    private fun XMLHTTPRequestManager.reopen(async: Boolean, body: String? = null, binary: Boolean = false): Any? {
        dispatch("open", listOf(1.0, if (body == null) "GET" else "POST", URL, async, "", ""))
        return dispatch("send", listOf(1.0, "", body, binary))
    }

    private fun XMLHTTPRequestManager.sendWithTimeout(timeoutMs: Double, async: Boolean = true): Any? {
        val id = dispatch("getXHRInstanceID", emptyList())
        dispatch("open", listOf(id, "GET", URL, async, "", ""))
        return dispatch("send", listOf(id, "", null, false, timeoutMs))
    }

    @Test
    fun timeoutFinishesOnceWithoutLoad() = runTest {
        beforeResponse = { delay(500) }
        val evals = mutableListOf<String>()
        assertNull(manager(evals).sendWithTimeout(50.0))
        awaitRequests()

        assertEquals(1, evals.count { "readyState = 4" in it })
        assertEquals(1, evals.count { "_dispatchEvent(\"timeout\"" in it })
        assertFalse(evals.any { "_onResponseComplete" in it || "\"load\"" in it || "\"error\"" in it || "\"abort\"" in it })
    }

    @Test
    fun synchronousTimeoutReturnsToShim() = runTest {
        beforeResponse = { delay(500) }
        val evals = mutableListOf<String>()
        assertEquals("""{"type":"timeout"}""", manager(evals).sendWithTimeout(50.0, async = false))
        assertTrue(evals.isEmpty())
    }

    @Test
    fun longAndZeroTimeoutOverrideEngineDefaults() = runTest {
        val evals = mutableListOf<String>()
        val xhr = manager(evals)
        for (ms in listOf(25000.0, 0.0, 4294967295.0)) {
            xhr.sendWithTimeout(ms)
            awaitRequests()
            val request = (client.engine as MockEngine).requestHistory.last()
            val config = checkNotNull(request.getCapabilityOrNull(HttpTimeoutCapability))
            val expected = if (ms == 25000.0) 25000L else HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            assertEquals(expected, config.requestTimeoutMillis)
            assertEquals(expected, config.socketTimeoutMillis)
        }
        assertEquals(3, evals.count { "_onResponseComplete" in it })
    }

    @Test
    fun omittedTimeoutKeepsFetchDefaults() = runTest {
        val xhr = manager(mutableListOf())
        val id = xhr.dispatch("getXHRInstanceID", emptyList())
        xhr.dispatch("open", listOf(id, "GET", URL, true, "", ""))
        xhr.dispatch("send", listOf(id, "", null))
        awaitRequests()
        val request = (client.engine as MockEngine).requestHistory.single()
        val config = request.getCapabilityOrNull(HttpTimeoutCapability)
        assertNull(config?.requestTimeoutMillis)
        assertNull(config?.socketTimeoutMillis)
    }

    @Test
    fun reopeningSilentlyCancelsPendingRequest() = runTest {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        beforeResponse = {
            if (started.complete(Unit)) {
                try {
                    delay(500)
                } finally {
                    cancelled.complete(Unit)
                }
            }
        }
        val evals = mutableListOf<String>()
        val xhr = manager(evals)
        xhr.sendWithTimeout(30000.0)
        started.await()
        xhr.reopen(async = true)
        awaitRequests()

        assertTrue(cancelled.isCompleted)
        assertEquals(1, sentHeaders.size)
        assertEquals(1, evals.count { "_onResponseComplete" in it })
        assertFalse(evals.any { "\"timeout\"" in it || "\"abort\"" in it || "\"error\"" in it })
    }

    @Test
    fun abortWinsOverPendingTimeout() = runTest {
        val started = CompletableDeferred<Unit>()
        beforeResponse = {
            started.complete(Unit)
            delay(500)
        }
        val evals = mutableListOf<String>()
        val xhr = manager(evals)
        xhr.sendWithTimeout(30000.0)
        started.await()
        xhr.dispatch("abort", listOf(1.0))
        awaitRequests()

        assertEquals(1, evals.count { "\"abort\"" in it })
        assertFalse(evals.any { "\"timeout\"" in it || "\"error\"" in it || "_onResponseComplete" in it })
    }

    @Test
    fun ordinaryFailureIsNotATimeout() = runTest {
        beforeResponse = { error("network failed") }
        val evals = mutableListOf<String>()
        manager(evals).sendWithTimeout(30000.0)
        awaitRequests()

        assertEquals(1, evals.count { "\"error\"" in it })
        assertFalse(evals.any { "\"timeout\"" in it || "_onResponseComplete" in it })
    }

    @Test
    fun bodylessGetPassesCanonicalContentTypeToKtor() = runTest {
        val xhr = manager(mutableListOf())
        val id = xhr.dispatch("getXHRInstanceID", emptyList())
        xhr.dispatch("open", listOf(id, "GET", URL, true, "", ""))
        xhr.dispatch("setRequestHeader", listOf(id, "content-type", "application/json; charset=UTF-8"))
        xhr.dispatch("setRequestHeader", listOf(id, "x-token", "AbC"))
        xhr.dispatch("send", listOf(id, "", null))
        awaitRequests()

        val headers = sentHeaders.single()
        // Ktor's header lookup ignores case, but the engine's merge checks the actual key.
        assertEquals("Content-Type", headers.names().single { it.equals("Content-Type", ignoreCase = true) })
        assertEquals(listOf("application/json; charset=UTF-8"), headers.getAll(HttpHeaders.ContentType))
        assertEquals("AbC", headers["x-token"])
    }

    @Test
    fun postKeepsBodyAndLastContentTypeAcrossCaseVariants() = runTest {
        val xhr = manager(mutableListOf())
        val id = xhr.dispatch("getXHRInstanceID", emptyList())
        xhr.dispatch("open", listOf(id, "POST", URL, true, "", ""))
        xhr.dispatch("setRequestHeader", listOf(id, "Content-Type", "text/plain"))
        xhr.dispatch("setRequestHeader", listOf(id, "CoNtEnT-TyPe", "application/json"))
        xhr.dispatch("send", listOf(id, "", "{}"))
        awaitRequests()

        val request = (client.engine as MockEngine).requestHistory.single()
        assertEquals("application/json", request.body.contentType.toString())
        assertContentEquals("{}".encodeToByteArray(), sentBodies.single())
    }

    @Test
    fun anAsyncRequestsBytesAreRecorded() = runTest {
        val evals = mutableListOf<String>()
        assertNull(manager(evals).request(async = true, body = "city=Oslo"))
        awaitRequests()

        assertEquals(listOf(Recorded(URL, "POST".length + URL.length + 9L, 11, 1)), recorded)
        assertTrue(evals.any { it.contains("_onResponseComplete") })
    }

    @Test
    fun aGzippedResponseIsRecordedCompressedAndHandedOverUnzipped() = runTest {
        val json = "{\"temp\":12,\"pad\":\"" + "x".repeat(200) + "\"}"
        responseBody = Buffer().also { GzipSink(it).buffer().use { sink -> sink.writeUtf8(json) } }.readByteArray()
        responseHeaders = headersOf(
            HttpHeaders.ContentEncoding to listOf("gzip"),
            HttpHeaders.ContentLength to listOf(responseBody.size.toString()),
        )
        val result = Json.decodeFromString<JsonObject>(manager(mutableListOf()).request(async = false) as String)

        assertEquals("gzip", sentHeaders.single()[HttpHeaders.AcceptEncoding])
        assertEquals(json, result["body"]!!.jsonPrimitive.content)
        assertFalse(result.toString().contains("content-encoding", ignoreCase = true))
        assertEquals(responseBody.size.toLong(), recorded.single().received)
    }

    @Test
    fun repeatedResponseHeadersAreJoinedNotOverwritten() = runTest {
        responseHeaders = headersOf(
            HttpHeaders.SetCookie to listOf(
                "A=1; Expires=Thu, 01 Jan 2027 00:00:00 GMT; Path=/",
                "B=2; Path=/; HttpOnly",
            ),
            HttpHeaders.ContentType to listOf("application/json"),
        )
        val result = Json.decodeFromString<JsonObject>(manager(mutableListOf()).request(async = false) as String)
        val headers = result["headers"] as JsonObject

        assertEquals(
            "A=1; Expires=Thu, 01 Jan 2027 00:00:00 GMT; Path=/, B=2; Path=/; HttpOnly",
            headers["set-cookie"]!!.jsonPrimitive.content,
        )
        assertEquals("application/json", headers["content-type"]!!.jsonPrimitive.content)
    }

    @Test
    fun aSyncRequestIsAnsweredByTheSendCall() = runTest {
        val evals = mutableListOf<String>()
        val result = Json.decodeFromString<JsonObject>(manager(evals).request(async = false) as String)

        assertEquals("load", result["type"]!!.jsonPrimitive.content)
        assertEquals(200, result["status"]!!.jsonPrimitive.int)
        assertEquals("{\"temp\":12}", result["body"]!!.jsonPrimitive.content)
        assertTrue(evals.none { it.contains("_onResponseComplete") })
        assertEquals(listOf(Recorded(URL, "GET".length + URL.length.toLong(), 11, 1)), recorded)
    }

    @Test
    fun aBlockedSyncRequestSaysSoAndIsNotCounted() = runTest {
        val result = manager(mutableListOf(), nothing).request(async = false) as String

        assertEquals("""{"type":"error","notAllowed":true}""", result)
        assertEquals(emptyList(), recorded)
    }

    @Test
    fun aBinaryBodyCrossesAsBase64AndIsSentAsBytes() = runTest {
        manager(mutableListOf()).request(async = false, body = "AAEC/w==", binary = true)

        assertContentEquals(byteArrayOf(0, 1, 2, -1), sentBodies.single())
        assertEquals("POST".length + URL.length + 4L, recorded.single().sent)
    }

    @Test
    fun abortingAnAnsweredRequestChangesNothing() = runTest {
        val evals = mutableListOf<String>()
        val manager = manager(evals)
        manager.request(async = true)
        awaitRequests()
        val answered = evals.toList()

        manager.dispatch("abort", listOf(1.0))

        assertEquals(answered, evals)
    }

    @Test
    fun aFinishedRequestCanBeOpenedAgain() = runTest {
        val manager = manager(mutableListOf())
        manager.request(async = false)

        val again = Json.decodeFromString<JsonObject>(manager.reopen(async = false) as String)

        assertEquals("load", again["type"]!!.jsonPrimitive.content)
        assertEquals(2, recorded.size)
    }

    @Test
    fun anInterceptedRequestCountsForTheApp() = runTest {
        manager(mutableListOf(), interceptor = interceptor(servedLocally = false)).request(async = false)

        assertEquals(listOf(Recorded(URL, "GET".length + URL.length.toLong(), 10, 1)), recorded)
        assertEquals(emptyList(), sentBodies)
    }

    @Test
    fun aRequestServedFromThePhoneIsNotCounted() = runTest {
        manager(mutableListOf(), interceptor = interceptor(servedLocally = true)).request(async = false)

        assertEquals(emptyList(), recorded)
    }

    @Test
    fun noHostHeaderMeansNothingExtraToCheck() {
        assertNull(hostHeaderUrl("https://api.example.com/v1", mapOf("Accept" to "application/json")))
        assertNull(hostHeaderUrl("https://api.example.com/v1", mapOf("Host" to " ")))
    }

    @Test
    fun hostHeaderIsCheckedOnTheRequestScheme() {
        assertEquals(
            "https://other.example.org/",
            hostHeaderUrl("https://api.example.com/v1?x=1", mapOf("Host" to "other.example.org")),
        )
        assertEquals(
            "http://192.168.1.10:8080/",
            hostHeaderUrl("http://cdn.example.com/", mapOf("host" to "192.168.1.10:8080")),
        )
    }

    @Test
    fun hostHeaderNameIsCaseInsensitive() {
        assertEquals(
            "https://other.example.org/",
            hostHeaderUrl("https://api.example.com/", mapOf("HOST" to "other.example.org")),
        )
    }
}
