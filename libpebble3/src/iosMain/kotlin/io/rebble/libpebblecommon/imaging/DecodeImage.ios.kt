package io.rebble.libpebblecommon.imaging

import io.rebble.libpebblecommon.io.rebble.libpebblecommon.music.decodeAlbumArtArgb

internal actual fun decodeImage(file: ByteArray, width: Int, height: Int): IntArray? = decodeAlbumArtArgb(file, width, height)
