package io.rebble.libpebblecommon.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import io.rebble.libpebblecommon.notification.applyExifOrientation
import java.io.InputStream

/** Centre-crops and scales this bitmap to [width] x [height], then encodes it for the watch. */
internal fun Bitmap.encodeForWatch(width: Int, height: Int): EncodedImage =
    ImageEncoder.encode(cropToArgb(width, height), width, height)

private fun Bitmap.cropToArgb(width: Int, height: Int): IntArray {
    val scaled = centerCropScale(this, width, height)
    val argb = IntArray(width * height)
    scaled.getPixels(argb, 0, width, 0, 0, width, height)
    if (scaled !== this) scaled.recycle()
    return argb
}

internal actual fun decodeImage(file: ByteArray, width: Int, height: Int): IntArray? {
    val bounds = imageBounds { file.inputStream() } ?: return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = generateSequence(1) { it * 2 }
            .takeWhile { minOf(bounds.width, bounds.height) / it >= maxOf(width, height) }.lastOrNull() ?: 1
    }
    return BitmapFactory.decodeByteArray(file, 0, file.size, options)
        ?.applyExifOrientation(bounds.orientation)?.cropToArgb(width, height)
}

/** The size is the one it's shown at, with [orientation] applied. */
internal class ImageBounds(val width: Int, val height: Int, val orientation: Int)

/** Reads just the start of an image file, which is opened again for its orientation. Null if it can't be decoded. */
internal fun imageBounds(open: () -> InputStream?): ImageBounds? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open()?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    val orientation = open()?.use {
        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } ?: ExifInterface.ORIENTATION_NORMAL
    // From transpose to rotate 270, these swap the sides.
    return if (orientation >= ExifInterface.ORIENTATION_TRANSPOSE) {
        ImageBounds(options.outHeight, options.outWidth, orientation)
    } else {
        ImageBounds(options.outWidth, options.outHeight, orientation)
    }
}

private fun centerCropScale(source: Bitmap, width: Int, height: Int): Bitmap {
    if (source.width == width && source.height == height) return source
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val srcAspect = source.width.toFloat() / source.height
    val dstAspect = width.toFloat() / height
    val src = if (srcAspect > dstAspect) {
        val cropW = (source.height * dstAspect).toInt()
        val x = (source.width - cropW) / 2
        Rect(x, 0, x + cropW, source.height)
    } else {
        val cropH = (source.width / dstAspect).toInt()
        val y = (source.height - cropH) / 2
        Rect(0, y, source.width, y + cropH)
    }
    // Bilinear filter the downscale so the ditherer sees a smooth image, not an aliased one.
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(source, src, Rect(0, 0, width, height), paint)
    return out
}
