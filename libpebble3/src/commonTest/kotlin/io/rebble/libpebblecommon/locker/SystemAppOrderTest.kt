package io.rebble.libpebblecommon.locker

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SystemAppOrderTest {
    private val allButChat = SystemApps.entries.filter { it != SystemApps.Chat }.map { it.uuid }

    @Test
    fun chatGoesBeforeWorkout() {
        assertEquals(SystemApps.Workout, SystemApps.Chat.nextInstalled(allButChat))
    }

    @Test
    fun skipsAppsThatAreNotInstalled() {
        val withoutWorkout = allButChat.filter { it != SystemApps.Workout.uuid }
        assertEquals(SystemApps.Watchfaces, SystemApps.Chat.nextInstalled(withoutWorkout))
    }

    @Test
    fun onlyLooksAtTheSameType() {
        assertNull(SystemApps.Kickstart.nextInstalled(allButChat))
    }
}
