package coredevices.pebble.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

class HealthAppLaunchTest {
    private val health = "com.fitbit.FitbitMobile"
    private val listing = "market://details?id=com.fitbit.FitbitMobile"

    @Test
    fun opensHealthWithoutVisitingStore() {
        assertTrue(launchHealthApp(
            openApp = { it == health },
            openMarket = { fail("Unexpected store launch") },
        ))
    }

    @Test
    fun missingHealthOpensItsStoreListing() {
        val attempts = mutableListOf<String>()
        assertTrue(launchHealthApp(
            openApp = { attempts.add(it); false },
            openMarket = { attempts.add(it) },
        ))
        assertEquals(listOf(health, listing), attempts)
    }

    @Test
    fun blockedHealthLaunchFallsBackToStore() {
        assertTrue(launchHealthApp(
            openApp = { throw SecurityException() },
            openMarket = { assertEquals(listing, it) },
        ))
    }

    @Test
    fun blockedStoreFailsSafely() {
        assertFalse(launchHealthApp(
            openApp = { false },
            openMarket = { throw SecurityException() },
        ))
    }
}
