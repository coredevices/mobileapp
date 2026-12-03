package io.rebble.libpebblecommon.calendar

import io.rebble.libpebblecommon.LibPebbleConfigHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The target calendar, kept in [LibPebbleConfigHolder] so it survives restarts. */
internal class CalendarTargetStore(private val config: LibPebbleConfigHolder) {
    private val _target = MutableStateFlow(config.config.value.calendarTargetId)
    val target: StateFlow<Int?> = _target.asStateFlow()

    fun set(calendarId: Int?) {
        if (_target.value == calendarId) return
        config.update(config.config.value.copy(calendarTargetId = calendarId))
        _target.value = calendarId
    }
}
