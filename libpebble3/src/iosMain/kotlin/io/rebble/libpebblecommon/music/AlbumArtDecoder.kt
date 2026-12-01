package io.rebble.libpebblecommon.io.rebble.libpebblecommon.music

import io.rebble.libpebblecommon.util.toNative
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.kCGInterpolationHigh
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.UIKit.UIImage
import kotlin.math.max

/** ARGB8888 pixels of [encoded], center-cropped and scaled to [width] x [height]; null if undecodable. */
@OptIn(ExperimentalForeignApi::class)
internal fun decodeAlbumArtArgb(encoded: ByteArray, width: Int, height: Int): IntArray? {
    if (encoded.isEmpty()) return null
    val image = UIImage(data = encoded.toNative()).CGImage ?: return null
    val srcW = CGImageGetWidth(image).toDouble()
    val srcH = CGImageGetHeight(image).toDouble()
    val scale = max(width / srcW, height / srcH)
    val drawW = srcW * scale
    val drawH = srcH * scale
    val pixels = IntArray(width * height)
    val colorSpace = CGColorSpaceCreateDeviceRGB()
    val drawn = pixels.usePinned { pinned ->
        // 32-bit little-endian, alpha first: each Int reads as 0xAARRGGBB.
        val context = CGBitmapContextCreate(
            data = pinned.addressOf(0),
            width = width.convert(),
            height = height.convert(),
            bitsPerComponent = 8u,
            bytesPerRow = (width * 4).convert(),
            space = colorSpace,
            bitmapInfo = CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little,
        ) ?: return@usePinned false
        CGContextSetInterpolationQuality(context, kCGInterpolationHigh)
        CGContextDrawImage(context, CGRectMake((width - drawW) / 2, (height - drawH) / 2, drawW, drawH), image)
        CGContextRelease(context)
        true
    }
    CGColorSpaceRelease(colorSpace)
    return pixels.takeIf { drawn }
}
