package coredevices.pebble.actions.watch

import coredevices.pebble.actions.KnownWatchShortcutItem
import coredevices.pebble.ui.toImageBitmap
import coredevices.pebble.watchesOrEmpty
import coredevices.util.imageBitmapToPngBase64
import coredevices.util.imageBitmapToPngBytes
import io.rebble.libpebblecommon.connection.ActiveDevice
import io.rebble.libpebblecommon.connection.ConnectedPebble
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.ConnectedPebbleDeviceInRecovery
import io.rebble.libpebblecommon.connection.ConnectingPebbleDevice
import io.rebble.libpebblecommon.connection.DisconnectingPebbleDevice
import io.rebble.libpebblecommon.connection.KnownPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.PebbleSocketIdentifier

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

/**
 * Returns real paired/known watches (excluding QEMU socket emulators), ordered with active
 * watches first, then by last connected descending, then by display name.
 */
suspend fun getKnownWatches(libPebble: LibPebble): List<KnownWatchShortcutItem> {
    fun stateRank(device: KnownPebbleDevice): Int = when (device) {
        is ConnectedPebbleDevice -> 0
        is ConnectedPebbleDeviceInRecovery -> 1
        is DisconnectingPebbleDevice -> 2
        is ConnectingPebbleDevice -> 3
        else -> 4
    }

    return libPebble.watchesOrEmpty()
        .filterIsInstance<KnownPebbleDevice>()
        .filter { it.identifier !is PebbleSocketIdentifier }
        .sortedWith(
            compareBy<KnownPebbleDevice>(
                { stateRank(it) },
                { -it.lastConnected.epochSeconds },
                { it.displayName().lowercase() },
            )
        )
        .map { device ->
            val title = device.displayName()
            val subtitle = when {
                !device.nickname.isNullOrEmpty() && device.nickname != device.name -> device.name
                device.serial.isNotEmpty() -> device.serial
                else -> null
            }
            KnownWatchShortcutItem(
                id = device.identifier.asString,
                title = title,
                subtitle = subtitle,
            )
        }
}

/**
 * Disconnects any currently active (connected, recovery, or connecting) watch.
 * Returns true if at least one active watch was requested to disconnect.
 */
suspend fun disconnectCurrentWatch(libPebble: LibPebble): Boolean {
    val active = libPebble.watchesOrEmpty().filterIsInstance<ActiveDevice>()
    if (active.isEmpty()) return false
    active.forEach { it.disconnect() }
    return true
}

/**
 * Connects to the real paired/known watch matching [identifier].
 * WatchManager automatically disconnects any other active watch when single-watch mode is active.
 * Returns true if the watch was found and connection was requested.
 */
suspend fun connectWatchByIdentifier(libPebble: LibPebble, identifier: String): Boolean {
    val target = libPebble.watchesOrEmpty()
        .filterIsInstance<KnownPebbleDevice>()
        .filter { it.identifier !is PebbleSocketIdentifier }
        .firstOrNull { it.identifier.asString == identifier }
        ?: return false
    target.connect()
    return true
}
