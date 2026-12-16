package coredevices.pebble.config

import co.touchlab.kermit.Logger
import coredevices.pebble.RealPebbleDeepLinkHandler
import io.ktor.http.Url
import io.rebble.libpebblecommon.plugin.PluginNativeException
import io.rebble.libpebblecommon.plugin.files.FileHandleInfo
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The native half of a config page's `Pebble` API.
 *
 * Installed when the WebView is built rather than after it loads: a page's own `<script>` runs
 * while the document is still parsing, so anything injected on page-finished arrives too late
 * for it to use.
 */
class ConfigPageBridge(
    private val scope: CoroutineScope,
) {
    private val logger = Logger.withTag("ConfigPageBridge")

    /** Set as the page's scripts are resolved; the bridge itself outlives them. */
    var scripts: Map<String, ConfigScript> = emptyMap()

    /** Runs a full-screen web sign-in; null (the default) means this app isn't allowed one. */
    // Written on the main thread, read on the WebView's JS-interface thread in onCall.
    @Volatile
    var webSignIn: (suspend (WebSignInRequest) -> Map<String, String>?)? = null

    /** File pickers and grants for the plugin behind this page; null when there is no plugin. */
    @Volatile
    var fileAccess: ConfigPageFileAccess? = null

    /** Asks the user before opening a url in the browser; resolves whether it was opened. */
    @Volatile
    var openUrl: (suspend (String) -> Boolean)? = null

    private val readyTargets = mutableSetOf<String>()

    /**
     * Set when the WebView is built. Evaluating straight into it rather than through
     * [com.multiplatform.webview.web.WebViewNavigator] keeps ordering: the navigator's event
     * flow only replays one event, so a burst sent before the page is up loses all but the last.
     */
    private var eval: ((String) -> Unit)? = null

    fun attach(eval: (String) -> Unit) {
        this.eval = eval
    }

    /** Everything the page sends, as one JSON string. */
    fun onCall(json: String) {
        val call = try {
            Json.decodeFromString(Call.serializer(), json)
        } catch (e: Exception) {
            logger.w(e) { "malformed call from config page" }
            return
        }
        // Payloads can carry API keys, so only the shape of the call is logged.
        logger.d { "page -> ${call.method} ${call.target}" }
        when (call.method) {
            // Sent by the shim as the page starts parsing. The answer carries whatever is
            // already up, so a script that became ready before the page existed isn't missed.
            "hello" -> reply(call.id, Json.encodeToString(HELLO, Hello(readyTargets.toList())))
            "targets" -> reply(call.id, Json.encodeToString(TARGETS, scripts.map { (id, script) ->
                Target(id, script.name)
            }))
            "sendMessage" -> {
                val script = scripts[call.target]
                if (script == null) {
                    reply(call.id, error("no script called '${call.target}' (have: ${scripts.keys.joinToString()})"))
                    return
                }
                scope.launch {
                    val answer = script.target.onConfigMessage(call.message.toString())
                        ?: error("${script.name} did not answer")
                    reply(call.id, answer)
                }
            }
            "webSignIn" -> {
                val handler = webSignIn
                if (handler == null) {
                    reply(call.id, error("web sign-in is not available for this app"))
                    return
                }
                val request = try {
                    LENIENT.decodeFromJsonElement(WebSignInRequest.serializer(), call.message)
                } catch (e: Exception) {
                    reply(call.id, error("webSignIn needs { url, cookies, domain }"))
                    return
                }
                if (request.url.isBlank() || request.domain.isBlank() || request.cookies.isEmpty()) {
                    reply(call.id, error("webSignIn needs a url, a domain, and at least one cookie name"))
                    return
                }
                // A non-http(s) url or a domain that isn't a bare host never yields a cookie match,
                // so reject up front instead of leaving the sign-in hanging until the user cancels.
                if (!request.url.startsWith("https://") && !request.url.startsWith("http://")) {
                    reply(call.id, error("webSignIn url must be http(s)"))
                    return
                }
                if (request.domain.any { it == '/' || it == ':' || it.isWhitespace() }) {
                    reply(call.id, error("webSignIn domain must be a bare host, e.g. 'example.com'"))
                    return
                }
                if (request.userAgent != null && (request.userAgent.isBlank() || request.userAgent.any { it !in ' '..'~' })) {
                    reply(call.id, error("webSignIn userAgent must be printable ASCII"))
                    return
                }
                scope.launch {
                    val cookies = try {
                        handler(request)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.w(e) { "web sign-in failed" }
                        reply(call.id, error("sign-in failed"))
                        return@launch
                    }
                    // Cancel resolves the page's promise to null; a bare map would collide with the
                    // {error} envelope, so success is wrapped.
                    if (cookies == null) reply(call.id, "null")
                    else reply(call.id, Json.encodeToString(JsonObject.serializer(), buildJsonObject {
                        put("cookies", buildJsonObject { cookies.forEach { (name, value) -> put(name, value) } })
                    }))
                }
            }
            "showFilePicker" -> {
                val access = fileAccess
                if (access == null) {
                    reply(call.id, error("file access is not available for this app"))
                    return
                }
                val request = try {
                    LENIENT.decodeFromJsonElement(FilePickRequest.serializer(), call.message)
                } catch (e: Exception) {
                    reply(call.id, error("showFilePicker needs { kind, mode, accept }"))
                    return
                }
                scope.launch {
                    reply(call.id, fileAccessResult("file picker") {
                        // Cancel resolves the page's promise to null.
                        access.pick(request)?.let { Json.encodeToString(FileHandleInfo.serializer(), it) } ?: "null"
                    })
                }
            }
            "fileGrants" -> {
                val access = fileAccess
                if (access == null) {
                    reply(call.id, error("file access is not available for this app"))
                    return
                }
                scope.launch {
                    reply(call.id, fileAccessResult("listing file access") {
                        Json.encodeToString(FILE_HANDLES, access.handles())
                    })
                }
            }
            "revokeFileGrant" -> {
                val access = fileAccess
                if (access == null) {
                    reply(call.id, error("file access is not available for this app"))
                    return
                }
                val id = (call.message as? JsonObject)?.get("id")?.let { it as? JsonPrimitive }?.content
                if (id.isNullOrBlank()) {
                    reply(call.id, error("revokeFileGrant needs { id }"))
                    return
                }
                scope.launch {
                    reply(call.id, fileAccessResult("revoking file access") {
                        access.revoke(id)
                        "null"
                    })
                }
            }
            "openUrl" -> {
                val handler = openUrl
                if (handler == null) {
                    reply(call.id, error("opening links is not available here"))
                    return
                }
                val url = (call.message as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (url == null || (!isWebUrl(url) && RealPebbleDeepLinkHandler.storeAppLink(url) == null)) {
                    reply(call.id, error("openUrl needs an http(s) url"))
                    return
                }
                scope.launch { reply(call.id, handler(url).toString()) }
            }
            else -> reply(call.id, error("unknown method '${call.method}'"))
        }
    }

    private suspend fun fileAccessResult(what: String, block: suspend () -> String): String = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: PluginNativeException) {
        Json.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("error", e.message ?: "$what failed")
            put("code", e.code)
        })
    } catch (e: Exception) {
        logger.w(e) { "$what failed" }
        error("$what failed")
    }

    /** A script pushed something at the page. */
    fun push(target: String, json: String) =
        evaluate("window.__pebbleConfig.message(${quote(target)}, ${quote(json)})")

    /** A script is up and will answer messages. */
    fun ready(target: String) {
        logger.d { "ready: $target" }
        readyTargets += target
        evaluate("window.__pebbleConfig.ready(${quote(target)})")
    }

    fun forget(target: String) {
        readyTargets -= target
    }

    private fun reply(id: Int, json: String) =
        evaluate("window.__pebbleConfig.reply($id, ${quote(json)})")

    private fun evaluate(js: String) {
        val eval = eval
        if (eval == null) {
            logger.w { "no webview attached; dropped $js" }
            return
        }
        // A page that hasn't started parsing has no shim to call into, and a bare call would
        // throw inside someone else's config page. Whatever is missed, `hello` replays.
        eval("if (window.__pebbleConfig) { $js; }")
    }

    // The user judges the url by reading it, so nothing that can disguise its host gets through:
    // userinfo (https://trusted.com@evil.com), whitespace, control or bidi characters, or a
    // non-ASCII host (lookalike letters such as Cyrillic 'а').
    private fun isWebUrl(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return false
        if (url.any { it.isWhitespace() || it.isISOControl() || it in '\u200E'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }) return false
        val parsed = runCatching { Url(url) }.getOrNull() ?: return false
        return parsed.host.isNotEmpty() && parsed.user == null &&
            parsed.host.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '-' }
    }

    private fun error(message: String) =
        Json.encodeToString(JsonObject.serializer(), buildJsonObject { put("error", message) })

    private fun quote(value: String) = Json.encodeToString(STRING, value)

    @Serializable
    private data class Call(
        val id: Int,
        val method: String,
        val target: String = "",
        val message: JsonElement = JsonNull,
    )

    @Serializable
    private data class Target(val id: String, val name: String)

    @Serializable
    private data class Hello(val ready: List<String>)

    private companion object {
        val TARGETS = ListSerializer(Target.serializer())
        val HELLO = Hello.serializer()
        val STRING = String.serializer()
        val FILE_HANDLES = ListSerializer(FileHandleInfo.serializer())
        // A config page may pass extra options; tolerate them rather than reject the call.
        val LENIENT = Json { ignoreUnknownKeys = true }
    }
}

/** The name the page-side shim calls into. */
const val CONFIG_NATIVE_NAMESPACE = "_PebbleConfigNative"

/**
 * The page-side `Pebble` API, evaluated before any of the page's own script. Pages wait for a
 * `ready` event per script rather than assuming one is up: a plugin is only started when its
 * page opens.
 */
val CONFIG_PAGE_SHIM_JS = """
(function (global) {
  var nextId = 1;
  var pending = {};
  var listeners = { message: [], ready: [] };
  var readyTargets = [];

  // Android exposes the native side as a global object; WebKit as a message handler.
  function post(payload) {
    var android = global.$CONFIG_NATIVE_NAMESPACE;
    if (android && android.call) return android.call(payload);
    var handlers = global.webkit && global.webkit.messageHandlers;
    if (handlers && handlers.$CONFIG_NATIVE_NAMESPACE) {
      return handlers.$CONFIG_NATIVE_NAMESPACE.postMessage(payload);
    }
    throw new Error('no native config bridge');
  }

  function call(method, target, message) {
    var id = nextId++;
    return new Promise(function (resolve) {
      pending[id] = resolve;
      post(JSON.stringify({
        id: id,
        method: method,
        target: target === undefined ? '' : target,
        message: message === undefined ? null : message,
      }));
    });
  }

  function emit(type, event) {
    listeners[type].forEach(function (callback) { callback(event); });
  }

  global.Pebble = global.Pebble || {};

  /** Send to one of this pbw's scripts: 'pkjs' or 'plugin'. */
  global.Pebble.sendMessage = function (target, message) {
    if (typeof target !== 'string') {
      return Promise.reject(new Error('sendMessage(target, message): target is required'));
    }
    return call('sendMessage', target, message);
  };

  /** [{ id, name }] — what this page is allowed to talk to. */
  global.Pebble.targets = function () { return call('targets'); };

  /**
   * Show the provider's real sign-in page full-screen, then resolve with the named cookies for
   * its domain once they all exist: webSignIn({ url, cookies: ['a', 'b'], domain: 'example.com' }).
   */
  global.Pebble.webSignIn = function (options) {
    if (!options || typeof options.url !== 'string' || !Array.isArray(options.cookies) ||
        typeof options.domain !== 'string') {
      return Promise.reject(new Error('webSignIn({ url, cookies, domain })'));
    }
    return call('webSignIn', '', options).then(function (result) {
      if (result && result.error) throw new Error(result.error);
      return result ? result.cookies : null;
    });
  };

  /**
   * Ask the user for a file or directory the plugin may use from then on, as
   * window.showOpenFilePicker / showDirectoryPicker: { mode: 'read' | 'readwrite', types: [{ accept:
   * { 'text/markdown': ['.md'] } }] }. Resolves with { id, kind, name, mode }; hand the id to the
   * plugin, which opens it with Pebble.fileSystem.getHandle(id). Rejects with AbortError on cancel,
   * and NotAllowedError if the user hasn't allowed the plugin ReadFiles / WriteFiles.
   */
  function showPicker(kind, options) {
    options = options || {};
    var accept = [];
    (options.types || []).forEach(function (type) {
      Object.keys((type && type.accept) || {}).forEach(function (mime) { accept.push(mime); });
    });
    var request = { kind: kind, mode: options.mode === 'readwrite' ? 'readwrite' : 'read', accept: accept };
    return call('showFilePicker', '', request).then(function (result) {
      if (result && result.error) {
        var refused = new Error(result.error);
        if (result.code === 'PERMISSION_DENIED') refused.name = 'NotAllowedError';
        throw refused;
      }
      if (!result) {
        var aborted = new Error('The user aborted a request.');
        aborted.name = 'AbortError';
        throw aborted;
      }
      return result;
    });
  }

  global.Pebble.showOpenFilePicker = function (options) {
    return showPicker('file', options).then(function (handle) { return [handle]; });
  };

  global.Pebble.showDirectoryPicker = function (options) { return showPicker('directory', options); };

  global.Pebble.fileSystem = Object.freeze({
    /** [{ id, kind, name, mode }] the plugin currently holds. */
    grants: function () {
      return call('fileGrants').then(function (result) {
        if (result && result.error) throw new Error(result.error);
        return result;
      });
    },
    revoke: function (id) {
      return call('revokeFileGrant', '', { id: String(id) }).then(function (result) {
        if (result && result.error) throw new Error(result.error);
      });
    }
  });

  /**
   * Offer to open an http(s) url in the browser. The user sees the full url first; resolves
   * true if they opened it.
   */
  global.Pebble.openUrl = function (url) {
    return call('openUrl', '', String(url)).then(function (result) {
      if (result && result.error) throw new Error(result.error);
      return result === true;
    });
  };

  /** Scripts that have already reported ready, for a page that listens late. */
  global.Pebble.readyTargets = function () { return readyTargets.slice(); };

  global.Pebble.addEventListener = function (type, callback) {
    if (!listeners[type] || typeof callback !== 'function') return;
    listeners[type].push(callback);
    if (type === 'ready') {
      readyTargets.forEach(function (target) { callback({ type: 'ready', target: target }); });
    }
  };

  global.Pebble.removeEventListener = function (type, callback) {
    if (!listeners[type]) return;
    var index = listeners[type].indexOf(callback);
    if (index !== -1) listeners[type].splice(index, 1);
  };

  global.__pebbleConfig = {
    reply: function (id, json) {
      var resolve = pending[id];
      if (!resolve) return;
      delete pending[id];
      try { resolve(JSON.parse(json)); } catch (e) { resolve({ error: 'bad reply' }); }
    },
    message: function (target, json) {
      var data = null;
      try { data = JSON.parse(json); } catch (e) { /* leave null */ }
      emit('message', { type: 'message', target: target, data: data });
    },
    ready: function (target) {
      if (readyTargets.indexOf(target) === -1) readyTargets.push(target);
      emit('ready', { type: 'ready', target: target });
    },
  };
  // Announce ourselves the moment the document starts parsing, and pick up anything that was
  // already running before the page existed.
  call('hello').then(function (hello) {
    (hello && hello.ready ? hello.ready : []).forEach(function (target) {
      global.__pebbleConfig.ready(target);
    });
  });

})(window);
""".trimIndent()
