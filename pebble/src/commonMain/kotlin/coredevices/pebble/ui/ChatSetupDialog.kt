package coredevices.pebble.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import coredevices.analytics.CoreAnalytics
import coredevices.pebble.rememberLibPebble
import coredevices.ui.PebbleElevatedButton
import io.rebble.libpebblecommon.chat.ChatAvailability
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.chat_setup
import coreapp.pebble.generated.resources.chat_setup_complete
import coreapp.pebble.generated.resources.chat_setup_delete_old
import coreapp.pebble.generated.resources.chat_setup_done
import coreapp.pebble.generated.resources.chat_setup_enable
import coreapp.pebble.generated.resources.chat_setup_enable_button
import coreapp.pebble.generated.resources.chat_setup_install
import coreapp.pebble.generated.resources.chat_setup_intro
import coreapp.pebble.generated.resources.chat_setup_install_button
import coreapp.pebble.generated.resources.chat_setup_test
import coreapp.pebble.generated.resources.chat_shortcut_not_working
import coreapp.pebble.generated.resources.chat_shortcut_test
import coreapp.pebble.generated.resources.chat_shortcut_testing
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.ok
import coreapp.util.generated.resources.skip
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** The current SHORTCUT_VERSION from make_pebble_chat.py. Share a new link when the version changes. */
private const val CHAT_SHORTCUT_URL = "https://www.icloud.com/shortcuts/eb5a4122fa16485cb0ceeb06ee50fa5c"
private const val CHAT_SHORTCUT_OPEN_URL = "shortcuts://automations"
private const val SHORTCUTS_URL = "shortcuts://"
private const val HAS_SEEN_CHAT_SETUP_SETTINGS_KEY = "hasSeenChatSetup"

fun Settings.hasSeenChatSetup() = getBoolean(HAS_SEEN_CHAT_SETUP_SETTINGS_KEY, false)
fun Settings.setHasSeenChatSetup(seen: Boolean) = set(HAS_SEEN_CHAT_SETUP_SETTINGS_KEY, seen)

val ChatAvailability.needsShortcutSetup: Boolean
    get() = this == ChatAvailability.NeedsShortcut || this == ChatAvailability.NeedsShortcutUpdate

@Composable
fun ChatSetupBadge(modifier: Modifier = Modifier) {
    val chatAvailability by rememberLibPebble().chatAvailability.collectAsState()
    if (chatAvailability.needsShortcutSetup) Badge(modifier) { Text("!") }
}

@Composable
fun ChatSetupDialog(onDismissRequest: () -> Unit) {
    val libPebble = rememberLibPebble()
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val chatAvailability by libPebble.chatAvailability.collectAsState()
    val analytics: CoreAnalytics = koinInject()
    LaunchedEffect(Unit) {
        analytics.logEvent("chat_setup_opened", mapOf("availability" to chatAvailability.name))
    }
    var testing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    if (working) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            title = { Text(stringResource(Res.string.chat_setup_complete)) },
            text = { Text(stringResource(Res.string.chat_setup_done)) },
            confirmButton = { TextButton(onClick = onDismissRequest) { Text(stringResource(UtilRes.string.ok)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(Res.string.chat_setup)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.chat_setup_intro))
                if (chatAvailability == ChatAvailability.NeedsShortcutUpdate) {
                    Text(stringResource(Res.string.chat_setup_delete_old))
                    PebbleElevatedButton(
                        text = stringResource(Res.string.chat_setup_enable_button),
                        onClick = { uriHandler.openUri(SHORTCUTS_URL) },
                        primaryColor = true,
                    )
                }
                Text(stringResource(Res.string.chat_setup_install))
                PebbleElevatedButton(
                    text = stringResource(Res.string.chat_setup_install_button),
                    onClick = { uriHandler.openUri(CHAT_SHORTCUT_URL) },
                    primaryColor = true,
                )
                Text(stringResource(Res.string.chat_setup_enable))
                PebbleElevatedButton(
                    text = stringResource(Res.string.chat_setup_enable_button),
                    onClick = { uriHandler.openUri(CHAT_SHORTCUT_OPEN_URL) },
                    primaryColor = true,
                )
                Text(stringResource(Res.string.chat_setup_test))
                PebbleElevatedButton(
                    text = stringResource(if (testing) Res.string.chat_shortcut_testing else Res.string.chat_shortcut_test),
                    enabled = !testing,
                    onClick = {
                        scope.launch {
                            testing = true
                            failed = false
                            val works = try {
                                libPebble.testChatShortcut()
                            } finally {
                                testing = false
                            }
                            if (works) working = true else failed = true
                        }
                    },
                    primaryColor = true,
                )
                if (failed) {
                    Text(stringResource(Res.string.chat_shortcut_not_working), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismissRequest) { Text(stringResource(UtilRes.string.skip)) } },
    )
}
