package coredevices.resampler

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class ResamplerTest {
    @Test
    fun outputKeepsTheDuration() {
        val seconds = 10
        val random = Random(1234)
        val input = ShortArray(10_000 * seconds) {
            random.nextInt(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        assertEquals(16_000 * seconds, Resampler(10_000, 16_000).process(input).size)
    }
}
