package coredevices.libindex.device

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

actual class IndexPlatformBluetoothAssociations {
    actual val associations: StateFlow<List<IndexAssociation>?> get() = throw NotImplementedError()
    actual val bondStateChanges: Flow<IndexBondStateUpdate> get() = throw NotImplementedError()
    actual val keyMissingEvents: Flow<IndexIdentifier> = emptyFlow()

    actual fun init(bluetoothPermissionChanged: Flow<Boolean>) {
        throw NotImplementedError()
    }

    // No CompanionDeviceManager on iOS; never warn.
    actual fun warnIfNoCompanionAssociations(): Unit = Unit

    actual companion object {
        actual val isEnabled: Boolean = false
    }
}