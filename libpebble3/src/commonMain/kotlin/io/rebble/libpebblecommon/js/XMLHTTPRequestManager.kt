package io.rebble.libpebblecommon.js

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.basicAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.authority
import io.ktor.http.charset
import io.ktor.http.isSecure
import io.ktor.http.takeFrom
import io.ktor.util.decodeBase64Bytes
import io.ktor.util.encodeBase64
import io.ktor.util.flattenEntries
import io.ktor.utils.io.charsets.Charsets
import io.ktor.utils.io.charsets.MalformedInputException
import io.ktor.utils.io.charsets.decode
import io.rebble.libpebblecommon.permissions.DataUsageRecorder
import io.rebble.libpebblecommon.permissions.NetworkAccess
import io.rebble.libpebblecommon.permissions.requestBytes
import io.rebble.libpebblecommon.plugin.PluginNetworkVerdict
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.Buffer as KotlinxBuffer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.Buffer
import okio.GzipSource
import okio.buffer
import kotlin.uuid.Uuid

private const val UNSENT = 0
private const val OPENED = 1
private const val HEADERS = 2
private const val LOADING = 3
private const val DONE = 4

internal class XMLHTTPRequestManager(
    private val scope: CoroutineScope,
    private val eval: (String) -> Unit,
    private val httpInterceptorManager: HttpInterceptorManager,
    private val appUuid: Uuid,
    private val client: HttpClient,
    private val networkAccess: NetworkAccess,
    private val dataUsage: DataUsageRecorder,
    /**
     * The JS object responses are delivered into: `<jsTarget>._instances.get(id)`. PKJS gets the
     * `XMLHttpRequest` class it writes against; a plugin gets `fetch`'s own registry, so nothing
     * has to hand a plugin an XHR just to carry a reply back.
     */
    private val jsTarget: String = "XMLHttpRequest",
): JsEngineInterface, AutoCloseable {
    // Calls arrive on the engine's bridge thread while requests finish on the scope's.
    private val lock = SynchronizedObject()
    private var lastInstance = 0
    private val instances = mutableMapOf<Int, XHRInstance>()
    private val logger = Logger.withTag("XMLHTTPRequestManager")
    private val noRedirectClientLazy = lazy {
        client.config {
            followRedirects = false
            install(HttpTimeout)
        }
    }
    private val noRedirectClient by noRedirectClientLazy

    override val methods: List<String> = listOf(
        "getXHRInstanceID",
        "open",
        "setRequestHeader",
        "send",
        "abort",
    )

    override val name: String = "_XMLHTTPRequestManager"

    override fun dispatch(method: String, args: List<Any?>): Any? = when (method) {
        "getXHRInstanceID" -> getXHRInstanceID()
        "open" -> {
            open(
                (args[0] as Number).toDouble(),
                args[1].toString(),
                args[2].toString(),
                when (val v = args[3]) {
                    is Boolean -> v
                    is Number -> v.toInt() != 0
                    else -> true
                },
                args[4].toString(),
                args[5].toString()
            )
            null
        }
        "setRequestHeader" -> { setRequestHeader((args[0] as Number).toDouble(), args[1].toString(), args[2] ?: ""); null }
        "send" -> send(
            (args[0] as Number).toDouble(), args[1]?.toString() ?: "", args.getOrNull(2),
            args.getOrNull(3) == true, (args.getOrNull(4) as? Number)?.toLong()
        )
        "abort" -> { abort((args[0] as Number).toDouble()); null }
        else -> error("Unknown method: $method")
    }

    private fun getXHRInstanceID(): Int = synchronized(lock) {
        val id = ++lastInstance
        instances[id] = XHRInstance(id)
        id
    }

    private fun instance(id: Double): XHRInstance? = synchronized(lock) { instances[id.toInt()] }

    // JSC uses double for numbers
    private fun open(instanceId: Double, method: String, url: String, async: Boolean, user: String, password: String) {
        logger.d { "Instance $instanceId open()" }
        val userNullable = user.ifEmpty { null }
        val passwordNullable = password.ifEmpty { null }
        // Reopening silently supersedes any pending request, including a queued timeout.
        val id = instanceId.toInt()
        val next = XHRInstance(id)
        next.open(method, url, async, userNullable, passwordNullable)
        synchronized(lock) { instances.put(id, next) }?.supersede()
    }

    private fun setRequestHeader(instanceId: Double, header: String, value: Any) {
        instance(instanceId)?.setRequestHeader(header, value)
    }

    /** [binary]: [data] is a binary body, as base64. */
    private fun send(instanceId: Double, responseType: String, data: Any?, binary: Boolean, timeoutMs: Long?): String? {
        logger.d { "Instance $instanceId send()" }
        val responseTypeNullable = responseType.ifEmpty { null }
        val bytes = when (data) {
            is ByteArray -> data
            is String -> if (binary) data.decodeBase64Bytes() else data.encodeToByteArray()
            null -> null
            else -> {
                logger.e { "Invalid data type for send: ${data::class.simpleName}" }
                null
            }
        }
        return instance(instanceId)?.send(bytes, responseTypeNullable, timeoutMs)
    }

    private fun abort(instanceId: Double) {
        instance(instanceId)?.abort()
    }

    inner class XHRInstance(val id: Int) {
        private var async: Boolean = true
        private var url: String? = null
        private var method: HttpMethod? = null
        private var user: String? = null
        private var password: String? = null
        private val headers = mutableMapOf<String, Any>()
        var requestJob: Job? = null
        /** Answered, or aborted: whichever comes first is all the script hears. */
        private val settled = atomic(false)

        private val jsInstance = "$jsTarget._instances.get($id)"

        private fun changeReadyState(newState: Int) {
            eval("$jsInstance.readyState = $newState")
            dispatchEvent(XHREvent.ReadyStateChange)
        }

        private fun dispatchEvent(event: XHREvent) {
            // The fetch shim drops its instance on the resolving event, so a trailing one (load is
            // followed by loadend) would otherwise call a method on undefined.
            eval("$jsInstance && $jsInstance._dispatchEvent(${Json.encodeToString(event.toJsName())}, {type: ${Json.encodeToString(event.toJsName())}})")
        }

        fun open(method: String, url: String, async: Boolean?, user: String?, password: String?) {
            this.async = async ?: true
            this.url = url
            this.method = HttpMethod.parse(method)
            this.user = user
            this.password = password
            this.headers.clear()
            if (!this.async) {
                logger.w { "Synchronous XHR opened" }
            }
        }

        fun setRequestHeader(header: String, value: Any) {
            // Ktor skips Content-Type by exact name before adding it separately for OkHttp.
            val name = if (header.equals(HttpHeaders.ContentType, ignoreCase = true)) HttpHeaders.ContentType else header
            headers[name] = value
        }

        /**
         * Checks network access against both the host in the URL and the host in the headers
         */
        private suspend fun checkAccess(url: String, headers: Map<String, Any>): PluginNetworkVerdict {
            val verdict = networkAccess.check(url, wait = false)
            if (verdict is PluginNetworkVerdict.Denied) return verdict
            val hostUrl = hostHeaderUrl(url, headers) ?: return verdict
            return networkAccess.check(hostUrl, wait = false)
        }

        private fun dispatchError(notAllowed: Boolean = false) {
            if (notAllowed) eval("$jsInstance && ($jsInstance._notAllowed = true)")
            changeReadyState(DONE)
            dispatchEvent(XHREvent.Error)
        }

        /** For a synchronous request, the outcome for the shim to apply before `send()` returns. */
        fun send(data: ByteArray?, responseType: String?, timeoutMs: Long?): String? {
            // What was checked is what's sent, whatever open()/setRequestHeader() do meanwhile.
            val url = url!!
            val method = method!!
            val user = user
            val password = password
            val headers = headers.toMap()
            val sentBytes = requestBytes(method.value, url, headers, data?.size?.toLong() ?: 0)
            // Asking for gzip ourselves stops OkHttp unzipping transparently, so the compressed size can be counted.
            val askGzip = headers.keys.none {
                it.equals(HttpHeaders.AcceptEncoding, ignoreCase = true) || it.equals(HttpHeaders.Range, ignoreCase = true)
            }
            // On iOS the system unzips anyway and Ktor drops Content-Encoding, so this measures it there.
            val wireBytes = WireBytes()
            suspend fun execute(): Outcome {
                // Served on the phone, so no network check; interceptors check their own permissions.
                if (httpInterceptorManager.shouldIntercept(url)) {
                    val response = httpInterceptorManager.onIntercepted(url, method.value, data?.decodeToString(), appUuid)
                    return Outcome.Response(
                        headersJson = Json.encodeToString<Map<String, String>>(emptyMap()),
                        status = response.status,
                        statusText = if (response.status == 200) "OK" else "Error",
                        bodyJson = Json.encodeToString(response.result),
                    )
                }
                val verdict = checkAccess(url, headers)
                if (verdict is PluginNetworkVerdict.Denied) {
                    logger.w { "$appUuid blocked: ${verdict.reason}" }
                    return Outcome.Error(notAllowed = true)
                }
                val response = try {
                    noRedirectClient.requestCheckingRedirects(url, method, headers, ::checkAccess) {
                        // Fetch omits the argument. XHR zero disables even OkHttp's default read timeout.
                        if (timeoutMs != null) timeout {
                            // OkHttp only accepts signed Int milliseconds. Larger JS values
                            // still have the coroutine deadline around the entire request.
                            val limit = timeoutMs.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
                                ?: HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                            requestTimeoutMillis = limit
                            connectTimeoutMillis = limit
                            socketTimeoutMillis = limit
                        }
                        this.method = method
                        if (user != null && password != null) {
                            basicAuth(user, password)
                        }
                        if (data != null) {
                            setBody(data)
                        }
                        headers.entries.forEach {
                            header(it.key, it.value)
                        }
                        if (askGzip) header(HttpHeaders.AcceptEncoding, "gzip")
                        wireBytes.tag(this)
                    }
                } catch (e: RedirectDeniedException) {
                    logger.w { "$appUuid blocked redirect: ${e.message}" }
                    return Outcome.Error(notAllowed = true)
                } catch (e: TimeoutCancellationException) {
                    dataUsage.record(appUuid, url, sentBytes, 0, requests = 1)
                    currentCoroutineContext().ensureActive()
                    return Outcome.Timeout
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    dataUsage.record(appUuid, url, sentBytes, 0, requests = 1)
                    if (timeoutMs != null && e.isNetworkTimeout()) return Outcome.Timeout
                    logger.e(e) { "Request (size ${data?.size}) failed: ${e.message}" }
                    return Outcome.Error(notAllowed = false)
                }
                val gzipped = askGzip && response.headers[HttpHeaders.ContentEncoding].equals("gzip", ignoreCase = true)
                val responseHeaders = try {
                    Json.encodeToString(
                        response.headers
                            .flattenEntries()
                            .filter {
                                !gzipped || !(it.first.equals(HttpHeaders.ContentEncoding, ignoreCase = true) ||
                                    it.first.equals(HttpHeaders.ContentLength, ignoreCase = true))
                            }
                            .groupBy({ it.first.lowercase() }, { it.second })
                            .mapValues { (_, values) -> values.joinToString(", ") }
                    )
                } catch (e: Throwable) {
                    logger.e(e) { "Failed to serialize response headers: ${e.message}" }
                    return Outcome.Error(notAllowed = false)
                }
                var receivedBytes = 0L
                val body = try {
                    val raw = response.bodyAsBytes()
                    receivedBytes = wireBytes.take() ?: raw.size.toLong()
                    val bytes = if (gzipped && raw.isNotEmpty()) gunzip(raw) else raw
                    when (responseType) {
                        "arraybuffer" -> Json.encodeToString(bytes.encodeBase64())
                        "text", "", "json", null -> {
                            val text = try {
                                (response.charset() ?: Charsets.UTF_8).newDecoder()
                                    .decode(KotlinxBuffer().apply { write(bytes) })
                            } catch (e: MalformedInputException) {
                                logger.e(e) { "Response has charset errors: ${e.message}. Decoding as UTF-8 with replacements" }
                                bytes.decodeToString(throwOnInvalidSequence = false)
                            }
                            Json.encodeToString(text)
                        }
                        else -> {
                            logger.e { "Invalid response type: $responseType" }
                            "null"
                        }
                    }
                } catch (e: Throwable) {
                    currentCoroutineContext().ensureActive()
                    if (e is CancellationException) throw e
                    if (timeoutMs != null && e.isNetworkTimeout()) return Outcome.Timeout
                    logger.e(e) { "Failed to read response body (type $responseType): ${e.message}" }
                    return Outcome.Error(notAllowed = false)
                } finally {
                    dataUsage.record(appUuid, url, sentBytes, receivedBytes, requests = 1)
                }
                logger.v { "XHR Response: ${response.status.value} ${response.status.description}" }
                return Outcome.Response(responseHeaders, response.status.value, response.status.description, body)
            }
            // Drops a measured size that a failed request never read.
            suspend fun executeAndForgetSize(): Outcome = try {
                // One deadline includes interception, redirects and reading the response.
                if (timeoutMs != null && timeoutMs > 0) {
                    withTimeoutOrNull(timeoutMs) { execute() } ?: Outcome.Timeout
                } else {
                    execute()
                }
            } finally {
                wireBytes.take()
            }
            if (!async) {
                val outcome = runBlocking(Dispatchers.IO) { executeAndForgetSize() }
                if (!settled.compareAndSet(expect = false, update = true)) return null
                forget()
                return outcome.toSyncResult()
            }
            requestJob = scope.launch(Dispatchers.IO) {
                dispatchEvent(XHREvent.LoadStart)
                val outcome = executeAndForgetSize()
                scope.launch { deliver(outcome) }
            }
            return null
        }

        private fun deliver(outcome: Outcome) {
            if (!settled.compareAndSet(expect = false, update = true)) return
            forget()
            when (outcome) {
                is Outcome.Response -> {
                    eval("$jsInstance._onResponseComplete(${outcome.headersJson}, ${outcome.status}, ${Json.encodeToString(outcome.statusText)}, ${outcome.bodyJson})")
                    changeReadyState(DONE)
                    dispatchEvent(XHREvent.Load)
                    dispatchEvent(XHREvent.LoadEnd)
                }
                is Outcome.Error -> dispatchError(outcome.notAllowed)
                Outcome.Timeout -> {
                    changeReadyState(DONE)
                    dispatchEvent(XHREvent.Timeout)
                }
            }
        }

        fun supersede() {
            settled.value = true
            requestJob?.cancel("Reopened by JS")
        }

        fun abort() {
            if (!settled.compareAndSet(expect = false, update = true)) return
            forget()
            requestJob?.cancel("Aborted by JS")
            requestJob = null
            changeReadyState(DONE)
            dispatchEvent(XHREvent.Abort)
        }
    }

    private fun XHRInstance.forget() = synchronized(lock) {
        if (instances[id] === this) instances.remove(id)
    }

    override fun close() {
        val open = synchronized(lock) { instances.values.toList().also { instances.clear() } }
        open.forEach { it.requestJob?.cancel("Closing") }
        if (noRedirectClientLazy.isInitialized()) noRedirectClient.close()
    }
}

private fun Throwable.isNetworkTimeout() =
    this is HttpRequestTimeoutException || this is ConnectTimeoutException || this is SocketTimeoutException

private fun gunzip(bytes: ByteArray): ByteArray = GzipSource(Buffer().write(bytes)).buffer().readByteArray()

private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
private const val MAX_REDIRECTS = 20

internal class RedirectDeniedException(reason: String) : Exception(reason)

/**
 * Follows redirects the way Ktor's own redirect handling does (GET/HEAD only, no https->http,
 * Authorization dropped on a host change), but checks each hop as if it were the first request.
 * The client must not follow redirects itself.
 */
internal suspend fun HttpClient.requestCheckingRedirects(
    url: String,
    method: HttpMethod,
    headers: Map<String, Any>,
    checkAccess: suspend (url: String, headers: Map<String, Any>) -> PluginNetworkVerdict,
    block: HttpRequestBuilder.() -> Unit,
): HttpResponse {
    val origin = Url(url)
    var target = origin
    var redirects = 0
    while (true) {
        val response = request {
            block()
            url(target.toString())
            if (target.authority != origin.authority) this.headers.remove(HttpHeaders.Authorization)
        }
        val location = response.headers[HttpHeaders.Location]
        if (response.status.value !in REDIRECT_STATUSES || location == null ||
            (method != HttpMethod.Get && method != HttpMethod.Head) || redirects++ >= MAX_REDIRECTS
        ) return response
        val next = URLBuilder(target).apply {
            parameters.clear()
            fragment = ""
            takeFrom(location)
        }.build()
        if (target.protocol.isSecure() && !next.protocol.isSecure()) return response
        val verdict = checkAccess(next.toString(), headers)
        if (verdict is PluginNetworkVerdict.Denied) throw RedirectDeniedException(verdict.reason)
        target = next
    }
}

/** Internally  */
internal fun hostHeaderUrl(url: String, headers: Map<String, Any>): String? {
    val host = headers.entries
        .firstOrNull { it.key.equals(HttpHeaders.Host, ignoreCase = true) }
        ?.value?.toString()?.trim()
        ?.ifEmpty { null }
        ?: return null
    return "${url.substringBefore("://")}://$host/"
}

private sealed interface Outcome {
    /** [headersJson] and [bodyJson] are already JS literals. */
    data class Response(val headersJson: String, val status: Int, val statusText: String, val bodyJson: String) : Outcome
    data class Error(val notAllowed: Boolean) : Outcome
    data object Timeout : Outcome
}

/** What the shim's `_completeSync` applies. */
private fun Outcome.toSyncResult(): String = when (this) {
    is Outcome.Response -> """{"type":"load","headers":$headersJson,"status":$status,"statusText":${Json.encodeToString(statusText)},"body":$bodyJson}"""
    is Outcome.Error -> """{"type":"error","notAllowed":$notAllowed}"""
    Outcome.Timeout -> """{"type":"timeout"}"""
}

internal enum class XHREvent {
    Abort,
    Error,
    Load,
    LoadEnd,
    LoadStart,
    Progress,
    ReadyStateChange,
    Timeout;
    companion object {
        fun fromString(event: String): XHREvent? {
            return entries.firstOrNull { it.name.equals(event, ignoreCase = true) }
        }
    }

    fun toJsName(): String {
        return name.lowercase()
    }
}

@Serializable
internal data class CompleteXHRResponse(
    val responseHeaders: Map<String, String>,
    val responseData: String,
    val status: Int,
    val contentType: String?
)