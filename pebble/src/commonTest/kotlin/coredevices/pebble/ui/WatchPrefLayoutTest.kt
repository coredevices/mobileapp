package coredevices.pebble.ui

import io.rebble.libpebblecommon.SystemAppIDs.HEALTH_APP_UUID
import io.rebble.libpebblecommon.SystemAppIDs.TIMELINE_FUTURE_UUID
import io.rebble.libpebblecommon.SystemAppIDs.TIMELINE_MENU_ENTRY_UUID
import io.rebble.libpebblecommon.SystemAppIDs.TIMELINE_PAST_UUID
import io.rebble.libpebblecommon.database.dao.WatchPreference
import io.rebble.libpebblecommon.database.entity.EnumWatchPref
import io.rebble.libpebblecommon.database.entity.QuickLaunchSetting
import io.rebble.libpebblecommon.database.entity.QuicklaunchWatchPref
import io.rebble.libpebblecommon.database.entity.RgbColorWatchPref
import io.rebble.libpebblecommon.database.entity.WatchPref
import kotlin.test.Test
import kotlin.test.assertEquals

class WatchPrefLayoutTest {
    /**
     * This test replaces the `when` statement that we used to have ensuring that all watch prefs are
     * mapped in the UI. If this fails, you forgot to add a mapping in WatchPrefsScreen. Do not get
     * rid of this test!
     */
    @Test
    fun everyWatchPrefIsLaidOutOnce() {
        val laidOut = WATCH_PREF_LAYOUT.map { it.pref }
        assertEquals(laidOut.distinct(), laidOut, "listed more than once")
        assertEquals(WatchPref.enumeratePrefs().toSet() - laidOut.toSet(), emptySet(), "missing from WATCH_PREF_LAYOUT")
    }

    @Test
    fun eachGroupIsListedTogether() {
        val runs = WATCH_PREF_LAYOUT.mapNotNull { it.group }.fold(emptyList<SettingsGroup>()) { runs, group ->
            if (runs.lastOrNull() == group) runs else runs + group
        }
        assertEquals(runs.distinct(), runs, "a group's prefs are split up")
    }

    @Test
    fun timelineTapChoicesFollowDirectionAndKeepExistingShortcuts() {
        val none = QuickLaunchOption(null, "None")
        val health = QuickLaunchOption(HEALTH_APP_UUID, "Health")
        val past = QuickLaunchOption(TIMELINE_PAST_UUID, "Timeline Past")
        val future = QuickLaunchOption(TIMELINE_FUTURE_UUID, "Timeline Future")
        val timeline = QuickLaunchOption(TIMELINE_MENU_ENTRY_UUID, "Timeline")
        val options = listOf(none, health, past, future, timeline)
        val unassigned = QuickLaunchSetting(false, null)
        val up = WatchPreference(QuicklaunchWatchPref.QlSingleClickUp, unassigned)
        val down = WatchPreference(QuicklaunchWatchPref.QlSingleClickDown, unassigned)

        assertEquals(listOf(none, health, past), options.forQuickLaunch(up, futureUp = false))
        assertEquals(listOf(none, health, future), options.forQuickLaunch(down, futureUp = false))
        assertEquals(listOf(none, health, future), options.forQuickLaunch(up, futureUp = true))
        assertEquals(listOf(none, health, past), options.forQuickLaunch(down, futureUp = true))

        val saved = up.copy(value = QuickLaunchSetting(true, past.uuid))
        assertEquals(listOf(none, health, past, future), options.forQuickLaunch(saved, futureUp = true))
        val hold = WatchPreference(QuicklaunchWatchPref.QlUp, unassigned)
        val combo = WatchPreference(QuicklaunchWatchPref.QlComboUpDown, unassigned)
        assertEquals(options, options.forQuickLaunch(hold, futureUp = true))
        assertEquals(options, options.forQuickLaunch(combo, futureUp = true))
    }

    @Test
    fun everyOptionIsLabelled() {
        val unitSymbols = setOf("km/h", "mph", "m/s", "°C", "°F")
        val options = EnumWatchPref.entries.flatMap { it.options }.map { it.displayName }.toSet() - unitSymbols
        assertEquals(emptySet(), options - WATCH_PREF_OPTION_LABELS.keys, "missing from WATCH_PREF_OPTION_LABELS")
        val presets = RgbColorWatchPref.entries.flatMap { it.presets }.map { it.displayName }.toSet()
        assertEquals(emptySet(), presets - WATCH_PREF_COLOR_LABELS.keys, "missing from WATCH_PREF_COLOR_LABELS")
    }
}
