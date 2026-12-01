package coredevices.pebble

import android.content.ComponentCallbacks
import android.content.res.Configuration
import io.rebble.libpebblecommon.connection.AppContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

actual fun localeChanges(appContext: AppContext): Flow<Unit> = callbackFlow {
    val context = appContext.context.applicationContext
    val callbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            trySend(Unit)
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }
    context.registerComponentCallbacks(callbacks)
    awaitClose { context.unregisterComponentCallbacks(callbacks) }
}
