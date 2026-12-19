package coredevices.pebble.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.plugin_permission_label_write_calendar
import io.rebble.libpebblecommon.plugin.PluginPermissions
import kotlin.test.Test
import kotlin.test.assertEquals

class InstallReviewPermissionTest {
    @Test
    fun writeCalendarHasItsOwnIconAndLabel() {
        assertEquals(
            Icons.Filled.CalendarMonth,
            permissionIcon(PluginPermissions.WRITE_CALENDAR, emptyMap()),
        )
        assertEquals(
            Res.string.plugin_permission_label_write_calendar,
            permissionLabelResource(PluginPermissions.WRITE_CALENDAR, emptyMap())?.resource,
        )
    }
}
