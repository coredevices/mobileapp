package io.rebble.libpebblecommon.calendar

import com.russhwolf.settings.MapSettings
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleConfigHolder
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarTargetStoreTest {
    private fun holder(settings: MapSettings) =
        LibPebbleConfigHolder(LibPebbleConfig(), settings, Json)

    @Test
    fun settingAValueUpdatesTheFlowAndSurvivesAReload() {
        val settings = MapSettings()
        val store = CalendarTargetStore(holder(settings))

        store.set(7)

        assertEquals(7, store.target.value)
        assertEquals(7, CalendarTargetStore(holder(settings)).target.value)
    }

    @Test
    fun theFlowStartsUnset() {
        assertNull(CalendarTargetStore(holder(MapSettings())).target.value)
    }

    @Test
    fun clearingTheValuePersists() {
        val settings = MapSettings()
        val store = CalendarTargetStore(holder(settings))
        store.set(7)

        store.set(null)

        assertNull(store.target.value)
        assertNull(CalendarTargetStore(holder(settings)).target.value)
    }
}
