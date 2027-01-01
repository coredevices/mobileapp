package io.rebble.libpebblecommon.notification

import io.rebble.libpebblecommon.timeline.TimelineColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DefaultNotificationColorIosTest {
    @Test
    fun returnsColorForKnownAncsApps() {
        assertEquals(TimelineColor.IslamicGreen, defaultNotificationColorFor("net.whatsapp.WhatsApp"))
        assertEquals(TimelineColor.IslamicGreen, defaultNotificationColorFor("com.apple.MobileSMS"))
        assertEquals(TimelineColor.VividCerulean, defaultNotificationColorFor("com.apple.mobilemail"))
        assertEquals(TimelineColor.Red, defaultNotificationColorFor("com.apple.mobilecal"))
        assertEquals(TimelineColor.Red, defaultNotificationColorFor("com.google.Gmail"))
        assertEquals(TimelineColor.VividCerulean, defaultNotificationColorFor("ph.telegra.Telegraph"))
    }

    @Test
    fun returnsNullForUnknownApps() {
        assertNull(defaultNotificationColorFor("com.example.unknown"))
    }
}
