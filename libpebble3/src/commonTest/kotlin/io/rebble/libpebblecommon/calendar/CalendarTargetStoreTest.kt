package io.rebble.libpebblecommon.calendar

import com.russhwolf.settings.MapSettings
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleConfigHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarTargetStoreTest {
    private fun holder(settings: MapSettings) =
        LibPebbleConfigHolder(LibPebbleConfig(), settings, Json)

    private fun scope() = CoroutineScope(UnconfinedTestDispatcher())

    @Test
    fun settingAValueUpdatesTheFlowAndSurvivesAReload() {
        val settings = MapSettings()
        val store = CalendarTargetStore(holder(settings), scope())

        store.set(7)

        assertEquals(7, store.target.value)
        assertEquals(7, CalendarTargetStore(holder(settings), scope()).target.value)
    }

    @Test
    fun theFlowStartsUnset() {
        assertNull(CalendarTargetStore(holder(MapSettings()), scope()).target.value)
    }

    @Test
    fun clearingTheValuePersists() {
        val settings = MapSettings()
        val store = CalendarTargetStore(holder(settings), scope())
        store.set(7)

        store.set(null)

        assertNull(store.target.value)
        assertNull(CalendarTargetStore(holder(settings), scope()).target.value)
    }

    @Test
    fun externalConfigUpdatesAreObserved() {
        val settings = MapSettings()
        val holder = holder(settings)
        val store = CalendarTargetStore(holder, scope())

        holder.update(holder.config.value.copy(calendarTargetId = 5))

        assertEquals(5, store.target.value)
    }

    @Test
    fun settingAfterAnExternalUpdateWritesTheNewValue() {
        val settings = MapSettings()
        val holder = holder(settings)
        val store = CalendarTargetStore(holder, scope())
        holder.update(holder.config.value.copy(calendarTargetId = 5))

        store.set(7)

        assertEquals(7, holder.config.value.calendarTargetId)
        assertEquals(7, store.target.value)
    }
}
