package coredevices.pebble

import coredevices.util.Permission
import io.rebble.libpebblecommon.connection.KnownPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class PebbleAndroidDelegate(
    private val libPebble: LibPebble,
) {
    fun initPostPermissions() {
        libPebble.doStuffAfterPermissionsGranted()
    }

    /**
     * We only expect the notification permission to be granted after first connecting
     * to a watch (via companion device manager).
     */
    val requiredPermissions: Flow<Set<Permission>> = libPebble.watches.combine(libPebble.config) { watches, config ->
        if (watches.any { it is KnownPebbleDevice }) {
            BASE_PERMISSIONS + AFTER_FIRST_CONNECTION_PERMISSIONS +
                if (config.watchConfig.syncChatHistory) setOf(Permission.ReadSms) else emptySet()
        } else {
            BASE_PERMISSIONS
        }
    }

    companion object {
        private val BASE_PERMISSIONS = setOf(
            Permission.Location,
            Permission.BackgroundLocation,
            Permission.Bluetooth,
            Permission.PostNotifications,
        )
        private val AFTER_FIRST_CONNECTION_PERMISSIONS = setOf(
            Permission.ReadNotifications,
            Permission.ReadCallLog,
            Permission.Calendar,
            Permission.Contacts,
            Permission.ReadPhoneState,
            Permission.SendSms,
        )
    }
}