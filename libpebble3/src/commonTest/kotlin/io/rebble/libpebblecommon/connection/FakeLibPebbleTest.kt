package io.rebble.libpebblecommon.connection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FakeLibPebbleTest {
    @Test
    fun settingTheTargetUpdatesTheFlow() {
        val pebble = FakeLibPebble()

        pebble.setTargetCalendar(7)

        assertEquals(7, pebble.targetCalendar.value)

        pebble.setTargetCalendar(null)

        assertNull(pebble.targetCalendar.value)
    }
}
