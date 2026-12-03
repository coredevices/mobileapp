package io.rebble.libpebblecommon

import com.russhwolf.settings.MapSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class LibPebbleConfigHolderTest {
    private fun holder(settings: MapSettings) =
        LibPebbleConfigHolder(LibPebbleConfig(), settings, Json)

    @Test
    fun aLegacyTargetIsCarriedOverAndTheOldKeyRemoved() {
        val settings = MapSettings().apply { putInt("target_calendar", 4) }

        val config = holder(settings).config.value

        assertEquals(4, config.calendarTargetId)
        assertFalse(settings.hasKey("target_calendar"))
    }

    @Test
    fun aLegacyTargetDoesNotOverwriteAnExistingChoice() {
        val settings = MapSettings().apply {
            putInt("target_calendar", 4)
            putString("libpebble.settings", Json.encodeToString(LibPebbleConfig(calendarTargetId = 7)))
        }

        val config = holder(settings).config.value

        assertEquals(7, config.calendarTargetId)
        assertFalse(settings.hasKey("target_calendar"))
    }

    @Test
    fun noLegacyKeyLeavesTheTargetUnset() {
        assertNull(holder(MapSettings()).config.value.calendarTargetId)
    }

    @Test
    fun theTargetPersistsAcrossReloads() {
        val settings = MapSettings()
        val first = holder(settings)

        first.update(first.config.value.copy(calendarTargetId = 9))

        assertEquals(9, holder(settings).config.value.calendarTargetId)
    }
}
