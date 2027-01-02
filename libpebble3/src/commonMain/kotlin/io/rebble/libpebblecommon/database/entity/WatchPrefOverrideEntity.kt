package io.rebble.libpebblecommon.database.entity

import androidx.room.Entity
import io.rebble.libpebblecommon.database.MillisecondInstant

/** A watch pref value for one watch ([transport]), used instead of the global [WatchPrefItem]. */
@Entity(primaryKeys = ["transport", "id"])
internal data class WatchPrefOverrideEntity(
    val transport: String,
    val id: String,
    val value: String,
    val timestamp: MillisecondInstant,
    val recordHashcode: Int,
)

internal fun WatchPrefItem.asOverride(transport: String): WatchPrefOverrideEntity = WatchPrefOverrideEntity(
    transport = transport,
    id = id,
    value = value,
    timestamp = timestamp,
    recordHashcode = recordHashCode(),
)
