package io.rebble.libpebblecommon.plugin

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.js.HttpInterceptorManager
import io.rebble.libpebblecommon.js.JsEngine
import io.rebble.libpebblecommon.js.JsEngineInterface
import io.rebble.libpebblecommon.js.JsEngineLocalStorage
import io.rebble.libpebblecommon.js.RemoteTimelineEmulator
import io.rebble.libpebblecommon.js.WebSocketManager
import io.rebble.libpebblecommon.js.XMLHTTPRequestManager
import io.rebble.libpebblecommon.js.BASE64_JS
import io.rebble.libpebblecommon.js.EngineGeolocation
import io.rebble.libpebblecommon.js.FETCH_JS
import io.rebble.libpebblecommon.js.FETCH_REGISTRY
import io.rebble.libpebblecommon.js.GEOLOCATION_JS
import io.rebble.libpebblecommon.js.WEBSOCKET_JS
import io.rebble.libpebblecommon.permissions.DataUsageRecorder
import io.rebble.libpebblecommon.permissions.NetworkAccess
import io.rebble.libpebblecommon.permissions.PermissionDecision
import io.rebble.libpebblecommon.permissions.RunningApps
import io.rebble.libpebblecommon.plugin.files.PluginFileAccess
import io.rebble.libpebblecommon.plugin.files.PluginFileSystem
import io.rebble.libpebblecommon.plugin.files.PluginFileSystemJsBridge
import io.rebble.libpebblecommon.storage.pluginSecureStorage
import kotlin.concurrent.Volatile
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/**
 * A [Plugin] backed by a JS script. Sources are polled at the declared refresh interval, and
 * re-run when anything they subscribed to changes; actions are one-shot. Sessions are
 * cold-started per request and torn down immediately.
 */
internal class JsPlugin(
    override val pluginUuid: Uuid,
    override val name: String,
    private val manifest: PluginManifest,
    /** Read lazily at session start, so bundled/sideloaded scripts aren't all loaded up front. */
    private val script: suspend () -> String,
    private val appContext: AppContext,
    private val scope: CoroutineScope,
    private val httpClient: HttpClient,
    private val httpInterceptorManager: HttpInterceptorManager,
    private val networkAccess: (prompt: Boolean) -> NetworkAccess,
    private val queryPermission: suspend (String) -> PermissionDecision,
    private val runningApps: RunningApps,
    private val fileAccess: PluginFileAccess,
    private val fileSystem: PluginFileSystem,
    private val logs: PluginLogs,
    private val dataUsage: DataUsageRecorder,
    /** Host-side hosted OAuth, when available. Only reachable by plugins that declare a connector. */
    private val oauthApi: PluginOAuthApi? = null,
    private val otherSources: PluginSources,
    private val timeline: RemoteTimelineEmulator,
) : Plugin, ConfigMessageTarget {

    override val description: String = manifest.description
    override val sources: List<SourceDeclaration> = manifest.sources
    override val actions: List<ActionDeclaration> = manifest.actions
    override val scriptPath: String = manifest.script

    private val logger = Logger.withTag("JsPlugin-$name")
    private val lenientJson = Json { ignoreUnknownKeys = true }
    private val pending = mutableMapOf<Int, CompletableDeferred<String>>()

    private val sessionLock = Mutex()
    private var nextRequestId = 0

    /** Each subscriber to one of this plugin's sources, by id: what it asked for, and where to send it. */
    private class Observer(
        val category: String,
        val item: String,
        val properties: List<String>?,
        val iconPixelSize: IconPixelSize?,
        val limit: Int?,
        val prompt: Boolean,
        val send: (SourceUpdate) -> Unit,
    ) {
        /** Set when the source is reported stale, to cut the poll wait short; a set during a request carries over. */
        val refresh = MutableStateFlow(false)
    }

    private val observers = MutableStateFlow<Map<Int, Observer>>(emptyMap())
    private val nextObserverId = atomic(0)

    private val upstreams = PluginUpstreams(scope, { otherSources.observe(metadata, it) }, ::rerun)

    override fun observe(
        category: String,
        item: String,
        properties: List<String>?,
        iconPixelSize: IconPixelSize?,
        limit: Int?,
        prompt: Boolean,
    ): Flow<SourceUpdate> = callbackFlow {
        val declaration = sources.firstOrNull { it.serves(category, item) }
        if (declaration == null) {
            close()
            return@callbackFlow
        }
        val id = nextObserverId.getAndIncrement()
        val observer = Observer(category, item, properties, iconPixelSize, limit, prompt) { update -> trySend(update) }
        observers.update { it + (id to observer) }
        val job = launch {
            var firstRequest = true
            while (true) {
                if (retired) {
                    close(IllegalStateException("$name was updated or removed; subscribe again"))
                    break
                }
                observer.refresh.value = false
                val raw = request(sourceRequestJson(category, item, properties, iconPixelSize, limit, null, firstRequest), prompt, setOf(id))
                firstRequest = false
                send(answerOf(raw))
                withTimeoutOrNull(declaration.suggestedRefreshIntervalSec.coerceAtLeast(1).seconds) {
                    observer.refresh.first { it }
                }
            }
        }
        awaitClose {
            job.cancel()
            observers.update { it - id }
            upstreams.ownerGone(id)
        }
    }

    private fun sourceRequestJson(
        category: String,
        item: String,
        properties: List<String>?,
        iconPixelSize: IconPixelSize?,
        limit: Int?,
        trigger: SourceRequest?,
        first: Boolean = false,
    ): String {
        val size = iconPixelSize?.let { ""","iconPixelSize":{"w":${it.w},"h":${it.h}}""" }.orEmpty()
        val wanted = properties?.joinToString(",") { quote(it) }?.let { ""","properties":[$it]""" }.orEmpty()
        val max = limit?.let { ""","limit":$it""" }.orEmpty()
        val triggered = trigger
            ?.let { ""","trigger":{"category":${quote(it.category)},"item":${quote(it.item)}}""" }
            .orEmpty()
        val isFirst = if (first) ""","first":true""" else ""
        return """{"kind":"source","category":${quote(category)},"item":${quote(item)}$wanted$size$max$triggered$isFirst}"""
    }

    private fun answerOf(raw: String?): SourceUpdate =
        raw?.let { parseEnvelope(it) } ?: SourceUpdate.Error(PluginErrors.TIMEOUT, "plugin did not respond")

    /** Something [owners] subscribed to changed: one run per distinct request among them, each answer to all who asked. */
    private suspend fun rerun(owners: Set<Int>, trigger: SourceRequest) {
        val groups = observers.value.filterKeys { it in owners }.entries
            .groupBy { (_, o) -> listOf(o.category, o.item, o.properties, o.iconPixelSize, o.limit) }
        for (group in groups.values) {
            val first = group.first().value
            val raw = request(
                sourceRequestJson(first.category, first.item, first.properties, first.iconPixelSize, first.limit, trigger),
                first.prompt,
                group.map { it.key }.toSet(),
            )
            val answer = answerOf(raw)
            group.forEach { it.value.send(answer) }
        }
    }

    private fun refresh(key: String) {
        observers.value.values.filter { "${it.category}/${it.item}" == key }.forEach { it.refresh.value = true }
    }

    override suspend fun invoke(action: String, args: JsonObject, prompt: Boolean): ActionResult {
        val raw = request("""{"kind":"action","action":${quote(action)},"args":$args}""", prompt)
            ?: return ActionResult.error(PluginErrors.TIMEOUT, "plugin did not respond")
        return try {
            val result = lenientJson.decodeFromString(ActionResult.serializer(), raw)
            if (result.ok) result.refreshed.forEach(::refresh)
            result
        } catch (e: Exception) {
            logger.w(e) { "bad action response: $raw" }
            ActionResult.error(PluginErrors.UNKNOWN, "malformed plugin response")
        }
    }

    private fun parseEnvelope(raw: String): SourceUpdate = try {
        val parsed = lenientJson.decodeFromString(JsEnvelope.serializer(), raw)
        if (parsed.error != null) {
            logger.w { "source error: ${parsed.error}" }
            // PLUGIN_HOST_JS sends "CODE" or "CODE: message".
            SourceUpdate.Error(parsed.error.substringBefore(": "), parsed.error.substringAfter(": ", parsed.error))
        } else {
            SourceUpdate.Data(
                SourceEnvelope(
                    pluginUuid = pluginUuid.toString(),
                    validUntilMs = parsed.validUntilMs,
                    instances = parsed.instances,
                )
            )
        }
    } catch (e: Exception) {
        logger.w(e) { "bad source response: $raw" }
        SourceUpdate.Error(PluginErrors.UNKNOWN, "malformed plugin response")
    }

    /**
     * Cold-start a session, dispatch one request, tear the session down. A source request is a
     * run for [owners]: what it subscribes to replaces what their last run did.
     */
    private suspend fun request(requestJson: String, prompt: Boolean, owners: Set<Int> = emptySet()): String? =
        sessionLock.withLock {
            if (retired) return@withLock null
            val session = newSession(prompt, runsRequests = true)
            upstreams.beginRun(owners.filter { it in observers.value }.toSet())
            try {
                session.start()
                awaitReply { id -> session.engine.eval("globalThis.__pluginDispatch($id, $requestJson)") }
            } catch (e: Exception) {
                logger.w(e) { "plugin session failed" }
                null
            } finally {
                upstreams.endRun()
                // A subscriber that went away mid-run can still have been declared for.
                owners.filterNot { it in observers.value }.forEach(upstreams::ownerGone)
                session.stop()
            }
        }

    private suspend fun awaitReply(timeout: Duration = REQUEST_TIMEOUT, send: suspend (Int) -> Unit): String? {
        val deferred = CompletableDeferred<String>()
        val id = nextRequestId++
        pending[id] = deferred
        return try {
            send(id)
            withTimeoutOrNull(timeout) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }

    /** Wired only when the plugin declares an `oauth` connector and the host has an OAuth API. */
    private val oauth = oauthApi?.takeIf { manifest.oauth.isNotEmpty() }

    private val secureStorage = pluginSecureStorage(appContext, pluginUuid)

    /** Only a session that runs requests can subscribe: a config page's can't. */
    private fun newSession(prompt: Boolean = true, runsRequests: Boolean = false): Session {
        logger.d { "newSession(): $pluginUuid $name" }
        // XHR drives the JS side by evaluating statements that must land in order — readyState
        // before the response body before the events — so callbacks queue rather than race.
        val evals = Channel<String>(Channel.UNLIMITED)
        val xhr = XMLHTTPRequestManager(
            scope = scope,
            eval = { js -> evals.trySend(js) },
            httpInterceptorManager = httpInterceptorManager,
            appUuid = pluginUuid,
            client = httpClient,
            networkAccess = networkAccess(prompt),
            dataUsage = dataUsage,
            jsTarget = FETCH_REGISTRY,
        )
        val webSockets = WebSocketManager(
            scope = scope,
            eval = { js -> evals.trySend(js) },
            client = httpClient,
            appUuid = pluginUuid,
            networkAccess = networkAccess(prompt),
            dataUsage = dataUsage,
        )
        // Same settings scope PKJS uses for this uuid, so a pbw's plugin and its watchapp JS
        // share one set of stored values.
        val localStorage = JsEngineLocalStorage(
            scopedSettingsUuid = pluginUuid.toString(),
            appContext = appContext,
            eval = { js -> evals.trySend(js) },
        )
        val oauthBridge = oauth?.let {
            PluginOAuthJsBridge(scope, { js -> evals.trySend(js) }, pluginUuid.toString(), manifest.oauth.keys, it)
        }
        val secureStorageBridge = PluginSecureStorageJsBridge(scope, { js -> evals.trySend(js) }, secureStorage)
        val fileSystemBridge = PluginFileSystemJsBridge(scope, { js -> evals.trySend(js) }, pluginUuid, fileAccess, fileSystem)
        val geolocation = EngineGeolocation(scope, { js -> evals.trySend(js) }, pluginUuid, prompt)
        val sourcesBridge = PluginSourcesJsBridge(scope, { js -> evals.trySend(js) }) { request ->
            upstreams.latest(request) ?: otherSources.read(metadata, request)
        }
        val permissionsBridge = PluginPermissionsJsBridge(scope, { js -> evals.trySend(js) }, queryPermission)
        val interfaces = listOfNotNull(
            Bridge(runsRequests), xhr, webSockets, localStorage, geolocation, oauthBridge, secureStorageBridge, fileSystemBridge,
            sourcesBridge, permissionsBridge,
        )
        val engine = JsEngine(appContext, scope, name, interfaces)
        return Session(
            engine, xhr, webSockets, localStorage, geolocation, oauthBridge, secureStorageBridge, fileSystemBridge,
            sourcesBridge, permissionsBridge, evals, scope.launch { for (js in evals) engine.eval(js) },
        )
    }

    private inner class Session(
        val engine: JsEngine,
        private val xhr: XMLHTTPRequestManager,
        private val webSockets: WebSocketManager,
        private val localStorage: JsEngineLocalStorage,
        private val geolocation: EngineGeolocation,
        private val oauthBridge: PluginOAuthJsBridge?,
        private val secureStorageBridge: PluginSecureStorageJsBridge,
        private val fileSystemBridge: PluginFileSystemJsBridge,
        private val sourcesBridge: PluginSourcesJsBridge,
        private val permissionsBridge: PluginPermissionsJsBridge,
        private val evals: Channel<String>,
        private val pump: Job,
    ) {
        suspend fun start() {
            logger.d { "Starting session for: $pluginUuid $name" }
            engine.start()
            engine.eval(localStorage.installJs)
            engine.eval(BASE64_JS)
            engine.eval(FETCH_JS)
            engine.eval(WEBSOCKET_JS)
            engine.eval(GEOLOCATION_JS)
            engine.eval(PLUGIN_HOST_JS)
            oauthBridge?.let { engine.eval(PluginOAuthJsBridge.INSTALL_JS) }
            engine.eval(PluginSecureStorageJsBridge.INSTALL_JS)
            engine.eval(PluginFileSystemJsBridge.INSTALL_JS)
            engine.eval(PluginSourcesJsBridge.INSTALL_JS)
            engine.eval(PluginPermissionsJsBridge.INSTALL_JS)
            engine.eval(script())
        }

        suspend fun stop() {
            logger.d { "Stopping session for: $pluginUuid $name" }
            evals.close()
            xhr.close()
            webSockets.close()
            geolocation.close()
            oauthBridge?.close()
            secureStorageBridge.close()
            fileSystemBridge.close()
            sourcesBridge.close()
            permissionsBridge.close()
            pump.cancelAndJoin()
            engine.stop()
        }
    }

    // ------------------------------------------------------------------ config page

    private val _configMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    override val configMessages: Flow<String> = _configMessages
    private val configLock = Mutex()
    private var configSession: Session? = null

    override suspend fun openConfigSession(): Unit = configLock.withLock {
        closeConfigSessionLocked()
        openConfigSessionLocked()
        Unit
    }

    override suspend fun closeConfigSession(): Unit = configLock.withLock { closeConfigSessionLocked() }

    @Volatile private var retired = false

    suspend fun retire(): Unit = configLock.withLock {
        retired = true
        upstreams.close()
        closeConfigSessionLocked()
    }

    private suspend fun closeConfigSessionLocked() {
        val session = configSession ?: return
        configSession = null
        try {
            session.stop()
        } finally {
            runningApps.stopped(pluginUuid)
        }
    }

    /** Starting takes long enough that a page's first message can beat [openConfigSession]. */
    private suspend fun openConfigSessionLocked(): Session? {
        if (retired) return null
        configSession?.let { return it }
        val session = newSession()
        return try {
            session.start()
            runningApps.started(pluginUuid)
            session.also { configSession = it }
        } catch (e: Exception) {
            logger.w(e) { "config session failed to start" }
            session.stop()
            null
        }
    }

    override suspend fun onConfigMessage(json: String): String? = configLock.withLock {
        val session = openConfigSessionLocked() ?: return@withLock null
        try {
            awaitReply(CONFIG_REQUEST_TIMEOUT) { id -> session.engine.eval("globalThis.__pluginConfigMessage($id, $json)") }
        } catch (e: Exception) {
            logger.w(e) { "config message failed" }
            null
        }
    }

    /** What plugin JS calls back into: settling a request, and console output. */
    private inner class Bridge(private val runsRequests: Boolean) : JsEngineInterface {
        override val name = "_JsBridge"
        override val methods = listOf("respond", "log", "configMessage", "refreshSources", "subscribeSource", "showNotification", "insertTimelinePin", "deleteTimelinePin")

        override fun dispatch(method: String, args: List<Any?>): Any? = when (method) {
            "respond" -> {
                pending[(args[0] as Number).toInt()]?.complete(args[1].toString())
                null
            }
            "log" -> {
                logger.i { "[${args[0]}] ${args[1]}" }
                logs.log(this@JsPlugin, "[${args[0]}] ${args[1]}")
                null
            }
            "subscribeSource" -> {
                val request = lenientJson.decodeFromString(SourceRequest.serializer(), args[0].toString())
                if (!runsRequests || !upstreams.declare(request)) {
                    logs.log(this@JsPlugin, "subscribeSource(${request.key}) not kept: only from a source handler with subscribers, at most ${PluginUpstreams.MAX_SUBSCRIPTIONS}")
                }
                null
            }
            "configMessage" -> {
                _configMessages.tryEmit(args[0].toString())
                null
            }
            "showNotification" -> {
                val notification = args[0].toString()
                scope.launch { timeline.showNotification(pluginUuid, notification) }
                null
            }
            "insertTimelinePin" -> {
                val pin = args[0].toString()
                scope.launch { if (timeline.mayAddPins(pluginUuid)) timeline.insertPin(pin, pluginUuid) }
                null
            }
            "deleteTimelinePin" -> {
                val id = args[0].toString()
                scope.launch { timeline.deletePin(pluginUuid, id) }
                null
            }
            "refreshSources" -> {
                lenientJson.decodeFromString(ListSerializer(String.serializer()), args[0].toString())
                    .forEach(::refresh)
                null
            }
            else -> error("Unknown method: $method")
        }
    }

    /** JSON-quote so the value can be embedded in an eval'd string literal. */
    private fun quote(value: String) = Json.encodeToString(String.serializer(), value)

    @Serializable
    private data class JsEnvelope(
        val validUntilMs: Long? = null,
        val instances: List<SourceInstance> = emptyList(),
        val error: String? = null,
    )

    internal companion object {
        val REQUEST_TIMEOUT = 20.seconds

        // An interactive OAuth sign-in (browser round-trip) outlasts a data-read timeout; the UI
        // closes the config session anyway, so this only bounds a wedged plugin.
        val CONFIG_REQUEST_TIMEOUT = 5.minutes
    }
}
