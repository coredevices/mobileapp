package io.rebble.libpebblecommon.imaging

import io.rebble.libpebblecommon.packets.Imaging

/**
 * An image encoded for the watch: by default a 4-bpp palettized bitmap. [palette] holds up to 16
 * GColor8 bytes; [pixels] holds 4-bpp indices packed two-per-byte (even x = high nibble), rows padded
 * to ceil([width] / 2) bytes. An 8-bit one has a GColor8 per pixel and no palette.
 * Produced by the platform image encoder and chunked onto the wire by [ImagingService].
 */
public class EncodedImage internal constructor(
    public val width: Int,
    public val height: Int,
    public val palette: UByteArray,
    public val pixels: UByteArray,
    internal val format: Imaging.Format = Imaging.Format.Palette4Bit,
)
