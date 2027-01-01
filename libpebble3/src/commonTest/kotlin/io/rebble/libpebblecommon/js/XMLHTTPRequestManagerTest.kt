package io.rebble.libpebblecommon.js

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.rebble.libpebblecommon.permissions.DataUsageRecorder
import io.rebble.libpebblecommon.permissions.NetworkAccess
import io.rebble.libpebblecommon.plugin.PluginNetworkVerdict
import kotlinx.coroutines.CoroutineScope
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
    private val client = HttpClient(MockEngine { request ->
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
    fun mixedCaseHeadersOverwriteEarlierValues() = runTest {
        val xhr = manager(mutableListOf())
        val id = xhr.dispatch("getXHRInstanceID", emptyList())
        xhr.dispatch("open", listOf(id, "GET", URL, false, "", ""))
        xhr.dispatch("setRequestHeader", listOf(id, "authorization", "Bearer old"))
        xhr.dispatch("setRequestHeader", listOf(id, "Authorization", "Bearer new"))
        xhr.dispatch("setRequestHeader", listOf(id, "content-type", "text/plain"))
        xhr.dispatch("setRequestHeader", listOf(id, "Content-Type", "application/json; charset=UTF-8"))
        xhr.dispatch("setRequestHeader", listOf(id, "x-token", "old"))
        xhr.dispatch("setRequestHeader", listOf(id, "X-Token", "new"))
        val result = Json.decodeFromString<JsonObject>(xhr.dispatch("send", listOf(id, "", null)) as String)

        assertEquals("load", result["type"]!!.jsonPrimitive.content)
        val headers = sentHeaders.single()
        assertEquals(listOf("Bearer new"), headers.getAll(HttpHeaders.Authorization))
        assertEquals(listOf("application/json; charset=UTF-8"), headers.getAll(HttpHeaders.ContentType))
        assertEquals(listOf("new"), headers.getAll("X-Token"))

        val expectedHeaders = mapOf(
            "authorization" to "Bearer new",
            "content-type" to "application/json; charset=UTF-8",
            "x-token" to "new",
        )
        val expectedSent = "GET".length + URL.length +
            expectedHeaders.entries.sumOf { (name, value) -> name.length + value.length }.toLong()
        assertEquals(expectedSent, recorded.single().sent)
    }

    @Test
    fun mixedCaseHostHeaderReplacesEarlierInAccessCheck() = runTest {
        val checkedUrls = mutableListOf<String>()
        val access = NetworkAccess { url, _ ->
            checkedUrls += url
            if (url == "https://denied.example.com/") PluginNetworkVerdict.Denied("blocked")
            else PluginNetworkVerdict.Allowed
        }
        val xhr = manager(mutableListOf(), access)
        val id = xhr.dispatch("getXHRInstanceID", emptyList())
        xhr.dispatch("open", listOf(id, "GET", URL, false, "", ""))
        xhr.dispatch("setRequestHeader", listOf(id, "Host", "allowed.example.com"))
        xhr.dispatch("setRequestHeader", listOf(id, "host", "denied.example.com"))
        val result = xhr.dispatch("send", listOf(id, "", null)) as String

        assertEquals("""{"type":"error","notAllowed":true}""", result)
        assertEquals(listOf(URL, "https://denied.example.com/"), checkedUrls)
        assertEquals(emptyList(), sentHeaders)
        assertEquals(emptyList(), recorded)
    }

    @Test
    fun reopeningBeforeSendClearsPreviousHeaders() = runTest {
        val xhr = manager(mutableListOf())
        val id = xhr.dispatch("getXHRInstanceID", emptyList())
        xhr.dispatch("open", listOf(id, "GET", URL, false, "", ""))
        xhr.dispatch("setRequestHeader", listOf(id, "X-Stale", "old"))
        xhr.dispatch("setRequestHeader", listOf(id, "authorization", "Bearer old"))
        xhr.dispatch("open", listOf(id, "GET", URL, false, "", ""))
        xhr.dispatch("setRequestHeader", listOf(id, "Authorization", "Bearer new"))
        val result = Json.decodeFromString<JsonObject>(xhr.dispatch("send", listOf(id, "", null)) as String)

        assertEquals("load", result["type"]!!.jsonPrimitive.content)
        val headers = sentHeaders.single()
        assertNull(headers["X-Stale"])
        assertEquals(listOf("Bearer new"), headers.getAll(HttpHeaders.Authorization))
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
