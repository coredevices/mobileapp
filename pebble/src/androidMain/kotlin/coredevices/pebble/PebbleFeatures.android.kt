package coredevices.pebble

import android.os.Build

internal actual fun platformSupportsPausedAppFiltering(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
