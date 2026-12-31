package io.rebble.libpebblecommon.chat

import io.rebble.libpebblecommon.imaging.EncodedImage
import io.rebble.libpebblecommon.imaging.ImageEncoder
import io.rebble.libpebblecommon.imaging.ImagingService
import io.rebble.libpebblecommon.imaging.decodeImage
import io.rebble.libpebblecommon.packets.Imaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Serves the avatars and photos of the watch's Chat app. */
internal class ChatImages(private val chatHistory: ChatHistory) {
    fun register(imagingService: ImagingService) {
        imagingService.registerHandler(Imaging.ImageType.ChatAvatar) { request ->
            request as Imaging.ChatAvatarRequest
            val pictures = chatHistory.avatar(request.chatId.get())
            encode(request) { width, height ->
                tiled(pictures.size, width, height) { index, w, h -> decodeImage(pictures[index], w, h) }
            }
        }
        imagingService.registerHandler(Imaging.ImageType.ChatPhoto) { request ->
            request as Imaging.ChatPhotoRequest
            val photo = chatHistory.photo(request.messageId.get(), request.index.get().toInt())
            encode(request) { width, height -> photo?.let { decodeImage(it, width, height) } }
        }
    }

    /** In exactly the size and format asked for: the watch drops any other. */
    private suspend fun encode(request: Imaging.Request, argb: (Int, Int) -> IntArray?): EncodedImage? =
        withContext(Dispatchers.Default) {
            val format = Imaging.Format.from(request.format.get()) ?: return@withContext null
            val width = request.width.get().toInt()
            val height = request.height.get().toInt()
            argb(width, height)?.let { ImageEncoder.encode(it, width, height, format) }
        }
}

/** Up to 4 pictures as one, in two columns. Null if there are none, or one can't be decoded. */
internal fun tiled(count: Int, width: Int, height: Int, picture: (index: Int, width: Int, height: Int) -> IntArray?): IntArray? {
    if (count == 0) return null
    val columns = if (count == 1) listOf(1) else listOf(count / 2, count - count / 2)
    val argb = IntArray(width * height)
    var index = 0
    columns.forEachIndexed { column, rows ->
        val left = width * column / columns.size
        val tileWidth = width * (column + 1) / columns.size - left
        repeat(rows) { row ->
            val top = height * row / rows
            val tileHeight = height * (row + 1) / rows - top
            val tile = picture(index++, tileWidth, tileHeight) ?: return null
            repeat(tileHeight) { y ->
                tile.copyInto(argb, (top + y) * width + left, y * tileWidth, (y + 1) * tileWidth)
            }
        }
    }
    return argb
}
