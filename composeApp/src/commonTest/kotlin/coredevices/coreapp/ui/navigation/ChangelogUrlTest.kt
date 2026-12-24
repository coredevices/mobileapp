package coredevices.coreapp.ui.navigation

import kotlin.test.Test
import kotlin.test.assertEquals

class ChangelogUrlTest {
    @Test
    fun includesWatchAndIndex() {
        assertEquals(
            "https://repebble.com/changelog/pebbleos?app_version=2.2.0.5&platform=android&has_watch=true" +
                "&hardware_version=obelix_pvt&firmware_version=v4.48.3&has_index=true",
            changelogUrl(ChangelogPage.PebbleOs, "2.2.0.5", "android", true, "obelix_pvt", "v4.48.3", true),
        )
    }

    @Test
    fun saysWhenThereIsNoWatch() {
        assertEquals(
            "https://repebble.com/changelog/mobileapp?app_version=2.2.0.5&platform=ios&has_watch=false&has_index=false",
            changelogUrl(ChangelogPage.MobileApp, "2.2.0.5", "ios", false, null, null, false),
        )
    }

    @Test
    fun leavesOutWatchUntilLoaded() {
        assertEquals(
            "https://repebble.com/changelog/mobileapp?app_version=2.2.0.5&platform=ios&has_index=false",
            changelogUrl(ChangelogPage.MobileApp, "2.2.0.5", "ios", null, null, null, false),
        )
    }
}
