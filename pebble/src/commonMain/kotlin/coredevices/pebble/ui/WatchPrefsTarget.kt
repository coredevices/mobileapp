package coredevices.pebble.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.watch_prefs_custom
import coreapp.pebble.generated.resources.watch_prefs_target_all
import coreapp.pebble.generated.resources.watch_prefs_target_desc
import coreapp.pebble.generated.resources.watch_prefs_target_this_watch
import coreapp.pebble.generated.resources.watch_prefs_target_title
import coreapp.pebble.generated.resources.watch_prefs_use_all_watches
import coredevices.pebble.rememberLibPebble
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.KnownPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.PebbleIdentifier
import io.rebble.libpebblecommon.database.dao.WatchPreference
import io.rebble.libpebblecommon.database.entity.watchReceivesWatchPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** The watch whose own settings are being edited, or null for all watches. */
class WatchPrefsEditTarget {
    val watch = MutableStateFlow<PebbleIdentifier?>(null)
}

/** Writes to the edited watch's own settings, or to every watch's. Phone-side prefs are always shared. */
internal class WatchPrefWriter(private val libPebble: LibPebble, private val watch: PebbleIdentifier?) {
    fun set(pref: WatchPreference<*>) {
        if (watch == null || pref.pref.topLevelType() == TopLevelType.Phone) {
            libPebble.setWatchPref(pref)
        } else {
            libPebble.setWatchPrefOverride(watch, pref)
        }
    }
}

internal fun List<WatchPreference<*>>.withOverrides(overrides: List<WatchPreference<*>>): List<WatchPreference<*>> {
    if (overrides.isEmpty()) return this
    val byPref = overrides.associateBy { it.pref }
    return map { byPref[it.pref] ?: it }
}

internal fun SettingsItem.customForWatch(onUseAllWatches: () -> Unit): SettingsItem = copy(
    item = {
        Column {
            Item()
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.watch_prefs_custom),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onUseAllWatches) {
                    Text(stringResource(Res.string.watch_prefs_use_all_watches))
                }
            }
        }
    },
    onDisplayed = null,
)

/** The connected watch, if it can have its own settings: it gets watch settings and another paired watch does too. */
@Composable
private fun rememberCustomisableWatch(): ConnectedPebbleDevice? {
    val libPebble = rememberLibPebble()
    val watches by libPebble.watches.collectAsState(emptyList())
    val config by libPebble.config.collectAsState()
    return remember(watches, config) {
        val receiving = watches.filterIsInstance<KnownPebbleDevice>().filter { watchReceivesWatchPrefs(it.capabilities, config) }
        receiving.filterIsInstance<ConnectedPebbleDevice>().firstOrNull()?.takeIf { receiving.size > 1 }
    }
}

@Composable
internal fun rememberWatchPrefsTarget(): PebbleIdentifier? {
    val editTarget = koinInject<WatchPrefsEditTarget>()
    val selected by editTarget.watch.collectAsState()
    val watch = rememberCustomisableWatch()
    return selected?.takeIf { it == watch?.identifier }
}

@Composable
fun WatchPrefsTargetSelector() {
    val watch = rememberCustomisableWatch() ?: return
    val editTarget = koinInject<WatchPrefsEditTarget>()
    val target = rememberWatchPrefsTarget()
    var expanded by remember { mutableStateOf(false) }
    val allWatches = stringResource(Res.string.watch_prefs_target_all)
    val thisWatch = stringResource(Res.string.watch_prefs_target_this_watch, watch.displayName())
    Box {
        ListItem(
            headlineContent = { Text(stringResource(Res.string.watch_prefs_target_title)) },
            supportingContent = { Text(stringResource(Res.string.watch_prefs_target_desc)) },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (target == null) allWatches else thisWatch)
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                }
            },
            shadowElevation = 2.dp,
            modifier = Modifier.clickable { expanded = true },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(allWatches) },
                onClick = {
                    editTarget.watch.value = null
                    expanded = false
                },
            )
            DropdownMenuItem(
                text = { Text(thisWatch) },
                onClick = {
                    editTarget.watch.value = watch.identifier
                    expanded = false
                },
            )
        }
    }
}
