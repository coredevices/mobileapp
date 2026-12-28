package coredevices.pebble.actions.watch

import coredevices.pebble.ui.toImageBitmap
import coredevices.pebble.watchesOrEmpty
import coredevices.util.imageBitmapToPngBase64
import coredevices.util.imageBitmapToPngBytes
import io.rebble.libpebblecommon.connection.ConnectedPebble
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.database.dao.WatchPreference
import io.rebble.libpebblecommon.database.entity.DarkModeSetting
import io.rebble.libpebblecommon.database.entity.EnumWatchPref

/**
 * Returns the battery level (0–100) of the connected watch, or null if no watch is connected
 * or battery is unknown.
 */
suspend fun getWatchBatteryLevel(libPebble: LibPebble): Int? =
    libPebble.watchesOrEmpty()
        .filterIsInstance<ConnectedPebble.Battery>()
        .firstOrNull()?.batteryLevel

/**
 * True if a watch is fully connected (ConnectedPebbleDevice).
 */
suspend fun isWatchConnected(libPebble: LibPebble): Boolean =
    libPebble.watchesOrEmpty().filterIsInstance<ConnectedPebbleDevice>().firstOrNull() != null

/**
 * Name of the connected watch, or null if none.
 */
suspend fun getConnectedWatchName(libPebble: LibPebble): String? =
    libPebble.watchesOrEmpty().filterIsInstance<ConnectedPebbleDevice>().firstOrNull()?.name

/** Enables or disables motion backlight (backlight on wrist raise) on the watch. */
fun setBacklightMotion(libPebble: LibPebble, enabled: Boolean) {
    libPebble.setWatchPref(
        io.rebble.libpebblecommon.database.dao.WatchPreference(
            io.rebble.libpebblecommon.database.entity.BoolWatchPref.BacklightMotion,
            enabled,
        ),
    )
}

/** Turns dark mode on or off on the watch. */
fun setDarkMode(libPebble: LibPebble, enabled: Boolean) {
    val setting = if (enabled) DarkModeSetting.On else DarkModeSetting.Off
    libPebble.setWatchPref(WatchPreference(EnumWatchPref.DarkMode, setting))
}

/**
 * Takes a screenshot of the connected watch and returns it as base64 PNG.
 * Returns empty string if no watch connected, screenshot unsupported, or it fails.
 */
suspend fun getWatchScreenshotBase64(libPebble: LibPebble): String {
    val watch = libPebble.watchesOrEmpty()
        .filterIsInstance<ConnectedPebbleDevice>()
        .firstOrNull()
    if (watch is ConnectedPebble.Screenshot) {
        val bitmap = watch.takeScreenshot()
        if (bitmap != null) {
            return imageBitmapToPngBase64(bitmap.toImageBitmap())
        }
    }
    return ""
}

/**
 * Takes a screenshot of the connected watch and returns it as raw PNG bytes.
 * Returns null if no watch connected, screenshot unsupported, or encoding fails.
 */
suspend fun getWatchScreenshotBytes(libPebble: LibPebble): ByteArray? {
    val watch = libPebble.watchesOrEmpty()
        .filterIsInstance<ConnectedPebbleDevice>()
        .firstOrNull()
    if (watch is ConnectedPebble.Screenshot) {
        val bitmap = watch.takeScreenshot() ?: return null
        return imageBitmapToPngBytes(bitmap.toImageBitmap())
    }
    return null
}
