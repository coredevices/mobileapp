package coredevices.pebble.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import coredevices.pebble.rememberLibPebble
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.chat_setup
import coreapp.pebble.generated.resources.chat_setup_complete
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

/** Shortcut version 1 (make_pebble_chat.py). Share a new link when the version changes. */
private const val CHAT_SHORTCUT_URL = "https://www.icloud.com/shortcuts/5df20b88742c412c97d1898fefbbfa1f"
private const val CHAT_SHORTCUT_OPEN_URL = "shortcuts://automations"
private const val HAS_SEEN_CHAT_SETUP_SETTINGS_KEY = "hasSeenChatSetup"

fun Settings.hasSeenChatSetup() = getBoolean(HAS_SEEN_CHAT_SETUP_SETTINGS_KEY, false)
fun Settings.setHasSeenChatSetup(seen: Boolean) = set(HAS_SEEN_CHAT_SETUP_SETTINGS_KEY, seen)

@Composable
fun ChatSetupDialog(onDismissRequest: () -> Unit) {
    val libPebble = rememberLibPebble()
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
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
                Text(stringResource(Res.string.chat_setup_install))
                OutlinedButton(onClick = { uriHandler.openUri(CHAT_SHORTCUT_URL) }) {
                    Text(stringResource(Res.string.chat_setup_install_button))
                }
                Text(stringResource(Res.string.chat_setup_enable))
                OutlinedButton(onClick = { uriHandler.openUri(CHAT_SHORTCUT_OPEN_URL) }) {
                    Text(stringResource(Res.string.chat_setup_enable_button))
                }
                Text(stringResource(Res.string.chat_setup_test))
                OutlinedButton(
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
                ) {
                    Text(stringResource(if (testing) Res.string.chat_shortcut_testing else Res.string.chat_shortcut_test))
                }
                if (failed) {
                    Text(stringResource(Res.string.chat_shortcut_not_working), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismissRequest) { Text(stringResource(UtilRes.string.skip)) } },
    )
}
