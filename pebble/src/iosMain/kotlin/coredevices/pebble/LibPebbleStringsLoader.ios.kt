package coredevices.pebble

import io.rebble.libpebblecommon.connection.AppContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import platform.Foundation.NSCurrentLocaleDidChangeNotification
import platform.Foundation.NSNotificationCenter

actual fun localeChanges(appContext: AppContext): Flow<Unit> = callbackFlow {
    val observer = NSNotificationCenter.defaultCenter.addObserverForName(
        name = NSCurrentLocaleDidChangeNotification,
        `object` = null,
        queue = null,
    ) { _ -> trySend(Unit) }
    awaitClose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
}
