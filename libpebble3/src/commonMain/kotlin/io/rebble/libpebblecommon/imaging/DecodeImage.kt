package io.rebble.libpebblecommon.imaging

/** ARGB8888 pixels of an image [file], center-cropped and scaled to [width] x [height]; null if it can't be decoded. */
internal expect fun decodeImage(file: ByteArray, width: Int, height: Int): IntArray?
