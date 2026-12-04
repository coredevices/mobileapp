package io.rebble.libpebblecommon.calendar

import io.rebble.libpebblecommon.LibPebbleConfigHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The target calendar, observed from [LibPebbleConfigHolder] so it survives restarts and external config updates. */
internal class CalendarTargetStore(
    private val config: LibPebbleConfigHolder,
    scope: CoroutineScope,
) {
    val target: StateFlow<Int?> = config.config
        .map { it.calendarTargetId }
        .stateIn(scope, SharingStarted.Eagerly, config.config.value.calendarTargetId)

    fun set(calendarId: Int?) {
        if (config.config.value.calendarTargetId == calendarId) return
        config.update(config.config.value.copy(calendarTargetId = calendarId))
    }
}
