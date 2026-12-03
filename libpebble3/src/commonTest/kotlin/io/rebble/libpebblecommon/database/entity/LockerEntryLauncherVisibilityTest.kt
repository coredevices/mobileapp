package io.rebble.libpebblecommon.database.entity

import io.rebble.libpebblecommon.metadata.WatchType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.uuid.Uuid

class LockerEntryLauncherVisibilityTest {
    private val id = Uuid.random()
    private val entry = LockerEntry(
        id, "1.0", "Test", "watchapp", "Core", false, "0",
        platforms = listOf(LockerEntryPlatform(id, "5.86", 0x8, "emery", pbwIconResourceId = 0)),
    )

    private fun LockerEntry.sentFlags(): UInt =
        asMetadata(WatchType.EMERY)!!.flags.get()

    @Test
    fun hiddenSetsTheVisibilityHiddenBitAndKeepsTheRest() {
        assertEquals(0x8u, entry.sentFlags())
        assertEquals(0xAu, entry.copy(hiddenInLauncher = true).sentFlags())
    }

    @Test
    fun togglingResyncsToTheWatch() {
        assertNotEquals(entry.recordHashCode(), entry.copy(hiddenInLauncher = true).recordHashCode())
    }
}
