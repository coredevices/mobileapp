package io.rebble.libpebblecommon.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatImagesTest {
    /** Each picture filled with its number, by row. */
    private fun rows(count: Int, width: Int, height: Int) =
        tiled(count, width, height) { index, w, h -> IntArray(w * h) { index + 1 } }?.toList()?.chunked(width)?.map { it.joinToString("") }

    @Test
    fun picturesAreTiled() {
        assertEquals(listOf("111", "111"), rows(1, 3, 2))
        assertEquals(listOf("122", "122"), rows(2, 3, 2))
        assertEquals(listOf("1122", "1122", "1133", "1133"), rows(3, 4, 4))
        assertEquals(listOf("1133", "1133", "2244", "2244"), rows(4, 4, 4))
    }

    @Test
    fun noPictureIfAnyIsMissing() {
        assertNull(rows(0, 4, 4))
        assertNull(tiled(2, 4, 4) { index, w, h -> if (index == 0) IntArray(w * h) else null })
    }
}
