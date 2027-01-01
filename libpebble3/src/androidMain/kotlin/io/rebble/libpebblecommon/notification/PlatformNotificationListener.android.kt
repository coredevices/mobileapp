package io.rebble.libpebblecommon.notification

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.image.PebbleBitmap
import io.rebble.libpebblecommon.notification.processor.NotificationProperties
import io.rebble.libpebblecommon.timeline.TimelineColor
import io.rebble.libpebblecommon.util.toPebbleBitmap
import kotlin.math.roundToInt

// Hardware canvas refuses to draw bitmaps over 100MB; some apps' icons rasterise far bigger.
private const val MAX_ICON_PX = 256

internal actual fun iconFor(packageName: String, appContext: AppContext): PebbleBitmap? =
    appIconBitmap(packageName, appContext)?.toPebbleBitmap()

internal actual fun defaultNotificationColorFor(packageName: String): TimelineColor? =
    NotificationProperties.lookup(packageName)?.color

internal fun appIconBitmap(packageName: String, appContext: AppContext): Bitmap? = try {
    appContext.context.packageManager.getApplicationIcon(packageName).toBoundedBitmap()
} catch (e: Exception) {
    null
}

internal fun Drawable.toBoundedBitmap(): Bitmap {
    val largest = maxOf(intrinsicWidth, intrinsicHeight)
    if (largest <= 0) return toBitmap(MAX_ICON_PX, MAX_ICON_PX, Bitmap.Config.ARGB_8888)
    val scale = minOf(1f, MAX_ICON_PX.toFloat() / largest)
    return toBitmap(
        width = (intrinsicWidth * scale).roundToInt().coerceAtLeast(1),
        height = (intrinsicHeight * scale).roundToInt().coerceAtLeast(1),
        config = Bitmap.Config.ARGB_8888,
    )
}
