package coredevices.pebble.ui

import io.rebble.libpebblecommon.metadata.WatchColor
import kotlin.test.Test
import kotlin.test.assertEquals

class WatchLabelsTest {
    private val name = "Pebble 1234"
    private val color = WatchColor.ClassicBlack

    @Test
    fun modelAndColorLeadUnlessRenamed() {
        for (nickname in listOf(null, "", "  ")) {
            assertEquals(WatchLabels(color.uiDescription, name), watchLabels(name, nickname, color))
        }
    }

    @Test
    fun nicknameKeepsBothModelAndIdentifierVisible() {
        assertEquals(
            WatchLabels("Daily", "${color.uiDescription} · $name"),
            watchLabels(name, "Daily", color),
        )
        assertEquals(WatchLabels("Daily", name), watchLabels(name, "Daily", null))
    }

    @Test
    fun missingOrUnknownColorKeepsIdentifierAsTitle() {
        assertEquals(WatchLabels(name, null), watchLabels(name, null, null))
        assertEquals(
            WatchLabels(name, WatchColor.Unknown.uiDescription),
            watchLabels(name, null, WatchColor.Unknown),
        )
    }

    @Test
    fun nicknameMatchingIdentifierIsNotRepeated() {
        assertEquals(WatchLabels(name, color.uiDescription), watchLabels(name, name, color))
    }
}
