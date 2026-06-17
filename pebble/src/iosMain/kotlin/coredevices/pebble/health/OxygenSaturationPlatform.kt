package coredevices.pebble.health

import io.rebble.libpebblecommon.database.dao.SpO2Reading

// Apple Health blood-oxygen writing is not yet wired up; treat as unsupported.
internal actual fun supportsOxygenSaturationWriting(): Boolean = false

internal actual suspend fun hasOxygenSaturationPermission(): Boolean = false

internal actual suspend fun requestOxygenSaturationPermission(): Boolean = false

internal actual suspend fun writeOxygenSaturationToPlatform(readings: List<SpO2Reading>): Boolean = false
