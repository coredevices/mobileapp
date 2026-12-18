package coredevices.pebble.config

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebSignInTest {
    @Test
    fun cookieAppliesToExactHostAndSubdomains() {
        assertTrue(domainMatches("example.com", "example.com"))
        assertTrue(domainMatches("www.example.com", "example.com"))
        assertTrue(domainMatches("example.com", ".example.com"))
    }

    @Test
    fun cookieDoesNotApplyToOtherDomains() {
        assertFalse(domainMatches("example.com", "evil.com"))
        assertFalse(domainMatches("evil-example.com", "example.com"))
        assertFalse(domainMatches("notexample.com", "example.com"))
        // A cookie scoped to a subdomain must not leak up to the parent host.
        assertFalse(domainMatches("example.com", "auth.example.com"))
    }

    @Test
    fun webSignInForwardsOptionalAllCookiesAndUserAgent() = runTest {
        val replies = mutableListOf<String>()
        val received = mutableListOf<WebSignInRequest>()
        val bridge = ConfigPageBridge(CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        bridge.attach { replies += it }
        bridge.webSignIn = { req -> received += req; mapOf("sid" to "1", "trust" to "2") }

        bridge.onCall(
            """{"id":1,"method":"webSignIn","message":{"url":"https://www.icloud.com/notes/","cookies":["sid"],"domain":"icloud.com","allCookies":true,"userAgent":"Safari/17.4"}}"""
        )

        assertEquals(
            listOf(WebSignInRequest("https://www.icloud.com/notes/", listOf("sid"), "icloud.com", allCookies = true, userAgent = "Safari/17.4")),
            received,
        )
        assertTrue(replies.last().contains("""\"trust\":\"2\""""))
    }

    @Test
    fun webSignInDefaultsWhenOptionalFieldsOmitted() = runTest {
        val replies = mutableListOf<String>()
        val received = mutableListOf<WebSignInRequest>()
        val bridge = ConfigPageBridge(CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        bridge.attach { replies += it }
        bridge.webSignIn = { req -> received += req; mapOf("sid" to "1") }

        bridge.onCall("""{"id":1,"method":"webSignIn","message":{"url":"https://a.example/","cookies":["sid"],"domain":"a.example"}}""")
        bridge.onCall("""{"id":2,"method":"webSignIn","message":{"url":"https://a.example/","cookies":["sid"],"domain":"a.example","userAgent":null}}""")

        assertEquals(
            listOf(
                WebSignInRequest("https://a.example/", listOf("sid"), "a.example", allCookies = false, userAgent = null),
                WebSignInRequest("https://a.example/", listOf("sid"), "a.example", allCookies = false, userAgent = null),
            ),
            received,
        )
    }

    @Test
    fun webSignInRejectsInvalidUserAgent() = runTest {
        val replies = mutableListOf<String>()
        val received = mutableListOf<WebSignInRequest>()
        val bridge = ConfigPageBridge(CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        bridge.attach { replies += it }
        bridge.webSignIn = { req -> received += req; emptyMap() }

        listOf("", "   ", "Bad\\r\\nInjected: 1", "Bad\\nAgent", "Bad\\u0085Agent", "Bad\\u2028Agent", "Bad\\u00e9").forEachIndexed { i, ua ->
            bridge.onCall(
                """{"id":$i,"method":"webSignIn","message":{"url":"https://a.example/","cookies":["sid"],"domain":"a.example","userAgent":"$ua"}}"""
            )
            assertTrue(replies.last().contains("userAgent must be printable ASCII"), ua)
        }
        assertTrue(received.isEmpty())
    }

    @Test
    fun webSignInForwardsDefaultCheckedAndGroupsScriptByOrigin() = runTest {
        val received = mutableListOf<WebSignInRequest>()
        val bridge = ConfigPageBridge(CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        bridge.attach {}
        bridge.webSignIn = { req -> received += req; mapOf("sid" to "1") }

        bridge.onCall(
            """{"id":1,"method":"webSignIn","message":{"url":"https://a.example/","cookies":["sid"],"domain":"a.example","defaultChecked":[{"origin":"https://auth.example","id":"remember-me"}]}}"""
        )

        val expected = listOf(WebSignInCheckbox("https://auth.example", "remember-me"))
        assertEquals(expected, received.single().defaultChecked)
        assertTrue(buildDefaultCheckedScript(expected).contains("""{"https://auth.example":["remember-me"]}"""))
    }
}
