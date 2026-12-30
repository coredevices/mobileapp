package io.rebble.libpebblecommon.notification

import io.rebble.libpebblecommon.timeline.TimelineColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DefaultNotificationColorAndroidTest {
    @Test
    fun returnsColorForKnownApps() {
        assertEquals(TimelineColor.IslamicGreen, defaultNotificationColorFor("com.whatsapp"))
        assertEquals(TimelineColor.IslamicGreen, defaultNotificationColorFor("com.whatsapp.w4b"))
        assertEquals(TimelineColor.IslamicGreen, defaultNotificationColorFor("COM.WHATSAPP"))
        assertEquals(TimelineColor.Red, defaultNotificationColorFor("com.google.android.gm"))
        assertEquals(TimelineColor.VividCerulean, defaultNotificationColorFor("org.telegram.messenger"))
    }

    @Test
    fun returnsNullForKnownAppWithoutColorAndUnknownApps() {
        assertNull(defaultNotificationColorFor("com.ringapp"))
        assertNull(defaultNotificationColorFor("com.example.unknown"))
    }
}
