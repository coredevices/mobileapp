package io.rebble.libpebblecommon.connection.qemu

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class QemuFramingTest {
    // From PebbleOS tools/libs/pbl-console/pblconsole/link.py encode_frame().
    private val openFrame = "\u001b_PAAKOlvN9\u001b\\".encodeToByteArray()
    private val dataFrame = "\u001b_PBwFoZWxsbx+Qzc4=\u001b\\".encodeToByteArray()

    @Test
    fun crcIsZlibs() {
        assertEquals(0xCBF43926.toInt(), QemuFraming.crc32("123456789".encodeToByteArray()))
    }

    @Test
    fun encodesLikePblConsole() {
        assertContentEquals(openFrame, QemuFraming.frame('P', 0, byteArrayOf(QemuFraming.PP_OPEN)))
        assertContentEquals(dataFrame, QemuFraming.frame('P', 7, byteArrayOf(1) + "hello".encodeToByteArray()))
    }

    @Test
    fun parsesFramesBetweenLogTextAcrossReads() {
        val stream = "D app 12:00 foo.c:1> hi\r\n".encodeToByteArray() + dataFrame + "pbl> ".encodeToByteArray() + openFrame
        val parser = QemuFrameParser()
        val frames = stream.toList().chunked(3).flatMap { parser.feed(it.toByteArray()) }
        assertEquals(listOf('P', 'P'), frames.map { it.channel })
        assertEquals(7, frames[0].seq)
        assertContentEquals(byteArrayOf(1) + "hello".encodeToByteArray(), frames[0].payload)
        assertContentEquals(byteArrayOf(QemuFraming.PP_OPEN), frames[1].payload)
    }

    @Test
    fun dropsDamagedFrame() {
        val damaged = dataFrame.copyOf().also { it[5] = 'A'.code.toByte() }
        assertEquals(listOf(0), QemuFrameParser().feed(damaged + openFrame).map { it.seq })
    }

    @Test
    fun cutShortFrameDoesNotSwallowTheNext() {
        val cut = dataFrame.copyOfRange(0, 8)
        assertEquals(listOf(0), QemuFrameParser().feed(cut + openFrame).map { it.seq })
    }
}
