package coredevices.pebble.config

import PlatformUiContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** A checkbox for the host to click once when rendered and unchecked. */
@Serializable
data class WebSignInCheckbox(val origin: String, val id: String)

/** What a config page asks for when it calls `Pebble.webSignIn`. */
@Serializable
data class WebSignInRequest(
    /** Where the sign-in flow starts. */
    val url: String,
    /** The cookie names that must all be present before sign-in counts as done. */
    val cookies: List<String>,
    /** The domain those cookies belong to. */
    val domain: String,
    /** Return every cookie for [domain] once [cookies] are present, not only the listed names. */
    val allCookies: Boolean = false,
    /** Override the WebView User-Agent for sign-in flows that differ between mobile and desktop. */
    val userAgent: String? = null,
    /** Checkboxes the host clicks once when present and unchecked (page stays unscriptable). */
    val defaultChecked: List<WebSignInCheckbox> = emptyList(),
)

/**
 * Shows [request]'s url full-screen in a throwaway WebView the page can neither see nor script,
 * cleared before and after, and returns the requested cookies once they all exist for the domain,
 * or null if the user backs out.
 */
internal expect suspend fun performWebSignIn(
    uiContext: PlatformUiContext,
    request: WebSignInRequest,
): Map<String, String>?

/**
 * Whether this device can run the sign-in WebView in an isolated cookie jar. When false the feature
 * is disabled rather than falling back to a shared jar (Android needs WebView multi-profile support).
 */
internal expect fun webSignInSupported(): Boolean

/** Standard cookie domain-match: a cookie for `example.com` applies to `www.example.com`. */
internal fun domainMatches(host: String, cookieDomain: String): Boolean {
    val cookie = cookieDomain.removePrefix(".").lowercase()
    val target = host.removePrefix(".").lowercase()
    return target == cookie || target.endsWith(".$cookie")
}

private val RULES_SERIALIZER = MapSerializer(String.serializer(), ListSerializer(String.serializer()))

internal fun buildDefaultCheckedScript(entries: List<WebSignInCheckbox>): String {
    val rules = Json.encodeToString(RULES_SERIALIZER, entries.groupBy({ it.origin }, { it.id }))
    return """
    (function(){
      var rules = $rules;
      var ids = Object.prototype.hasOwnProperty.call(rules, location.origin) ? rules[location.origin] : null;
      if (!ids) return;
      var left = new Set(ids);
      function tick() {
        left.forEach(function(id) {
          var el = document.getElementById(id);
          if (!el || el.tagName !== 'INPUT' || el.type !== 'checkbox' || el.disabled) return;
          left.delete(id);
          if (!el.checked) setTimeout(function() {
            var cur = document.getElementById(id);
            if (cur && cur.tagName === 'INPUT' && cur.type === 'checkbox' && !cur.checked && !cur.disabled) cur.click();
          }, 150);
        });
        if (!left.size && obs) obs.disconnect();
      }
      var obs = new MutationObserver(tick);
      function start() { tick(); if (left.size) obs.observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['disabled'] }); }
      document.readyState === 'loading' ? document.addEventListener('DOMContentLoaded', start, { once: true }) : start();
    })();
    """.trimIndent()
}
