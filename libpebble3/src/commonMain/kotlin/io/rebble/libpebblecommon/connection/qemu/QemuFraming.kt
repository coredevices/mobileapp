package io.rebble.libpebblecommon.connection.qemu

import kotlin.io.encoding.Base64

/**
 * Binary frames on the PebbleOS serial console, between its text lines:
 * `ESC _ <channel> <base64(seq, payload, crc32 LE)> ESC \`.
 * See PebbleOS docs/subsystems/console.md and tools/libs/pbl-console.
 */
internal object QemuFraming {
    const val CHANNEL_ACK = 'A'
    const val CHANNEL_PP = 'P'
    const val MTU = 512

    const val PP_DATA: Byte = 1
    const val PP_OPEN: Byte = 2
    const val PP_CLOSE: Byte = 3

    internal val START = byteArrayOf(0x1b, '_'.code.toByte())
    internal val END = byteArrayOf(0x1b, '\\'.code.toByte())

    fun frame(channel: Char, seq: Int, payload: ByteArray): ByteArray {
        val body = byteArrayOf(seq.toByte()) + payload
        val crc = crc32(body, crc32(byteArrayOf(channel.code.toByte())))
        val encoded = Base64.encodeToByteArray(body + ByteArray(4) { (crc ushr (8 * it)).toByte() })
        return START + byteArrayOf(channel.code.toByte()) + encoded + END
    }

    private val crcTable = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

    /** zlib's CRC-32, continuing from [crc]. */
    fun crc32(bytes: ByteArray, crc: Int = 0): Int {
        var c = crc.inv()
        for (b in bytes) c = crcTable[(c xor b.toInt()) and 0xFF] xor (c ushr 8)
        return c.inv()
    }
}

internal class QemuFrame(val channel: Char, val seq: Int, val payload: ByteArray)

/** Picks frames out of the console byte stream, dropping log text and damaged frames. */
internal class QemuFrameParser {
    private var buffer = ByteArray(0)

    fun feed(bytes: ByteArray): List<QemuFrame> {
        buffer += bytes
        val frames = mutableListOf<QemuFrame>()
        while (true) {
            val start = buffer.indexOf(QemuFraming.START)
            if (start < 0) {
                // A trailing ESC may start a frame.
                buffer = if (buffer.lastOrNull() == QemuFraming.START[0]) byteArrayOf(0x1b) else ByteArray(0)
                return frames
            }
            buffer = buffer.copyOfRange(start, buffer.size)
            val end = buffer.indexOf(QemuFraming.END, from = QemuFraming.START.size)
            // A new frame starting first means this one was cut short.
            val nextStart = buffer.indexOf(QemuFraming.START, from = QemuFraming.START.size)
            if (nextStart >= 0 && (end < 0 || nextStart < end)) {
                buffer = buffer.copyOfRange(nextStart, buffer.size)
                continue
            }
            if (end < 0) {
                if (buffer.size > MAX_FRAME) {
                    buffer = buffer.copyOfRange(QemuFraming.START.size, buffer.size)
                    continue
                }
                return frames
            }
            decode(buffer.copyOfRange(QemuFraming.START.size, end))?.let { frames.add(it) }
            buffer = buffer.copyOfRange(end + QemuFraming.END.size, buffer.size)
        }
    }

    private fun decode(frame: ByteArray): QemuFrame? {
        if (frame.isEmpty()) return null
        val channel = frame[0].toInt().toChar()
        val raw = try {
            Base64.decode(frame, startIndex = 1)
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (raw.size < 5) return null
        val body = raw.copyOfRange(0, raw.size - 4)
        val crc = (0 until 4).fold(0) { acc, i -> acc or ((raw[raw.size - 4 + i].toInt() and 0xFF) shl (8 * i)) }
        if (crc != QemuFraming.crc32(body, QemuFraming.crc32(byteArrayOf(frame[0])))) return null
        return QemuFrame(channel, body[0].toInt() and 0xFF, body.copyOfRange(1, body.size))
    }

    private fun ByteArray.indexOf(needle: ByteArray, from: Int = 0): Int {
        for (i in from..size - needle.size) {
            if (needle.indices.all { this[i + it] == needle[it] }) return i
        }
        return -1
    }

    private companion object {
        val MAX_FRAME = QemuFraming.START.size + 1 + (1 + QemuFraming.MTU + 4 + 2) / 3 * 4 + QemuFraming.END.size
    }
}
