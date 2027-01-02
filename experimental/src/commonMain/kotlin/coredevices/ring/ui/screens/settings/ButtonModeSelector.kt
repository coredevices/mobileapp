package coredevices.ring.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.settings_button_mode_create
import coreapp.ring.generated.resources.settings_button_mode_default
import coreapp.ring.generated.resources.settings_button_mode_delete
import coreapp.ring.generated.resources.settings_button_mode_delete_active
import coreapp.ring.generated.resources.settings_button_mode_duplicate
import coreapp.ring.generated.resources.settings_button_mode_manage
import coreapp.ring.generated.resources.settings_button_mode_name
import coreapp.ring.generated.resources.settings_button_mode_number
import coreapp.ring.generated.resources.settings_button_mode_rename
import coreapp.ring.generated.resources.settings_button_mode_shared
import coreapp.util.generated.resources.cancel
import coreapp.util.generated.resources.delete
import coreapp.util.generated.resources.done
import coreapp.util.generated.resources.save
import coredevices.ring.service.button.ButtonMode
import coredevices.ring.service.button.ButtonModeState
import coredevices.ring.service.button.DEFAULT_BUTTON_MODE_ID
import coredevices.ring.ui.theme.IndexTheme
import coredevices.ring.ui.viewmodel.RingButtonViewModel
import org.jetbrains.compose.resources.stringResource
import coreapp.util.generated.resources.Res as UtilRes

@Composable
private fun ButtonMode.label() = name ?: stringResource(Res.string.settings_button_mode_number, number)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ButtonModeSelector(state: ButtonModeState, viewModel: RingButtonViewModel) {
    val colors = IndexTheme.colors
    var managing by remember(state.modes.isEmpty()) { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ButtonMode?>(null) }
    var deleting by remember { mutableStateOf<ButtonMode?>(null) }
    val createLabel = stringResource(Res.string.settings_button_mode_create)
    val defaultLabel = stringResource(Res.string.settings_button_mode_default)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            ModeChip(
                label = defaultLabel,
                selected = state.activeModeId == DEFAULT_BUTTON_MODE_ID,
                onClick = { viewModel.selectMode(DEFAULT_BUTTON_MODE_ID) },
            )
            state.modes.forEach { mode ->
                ModeChip(mode.label(), state.activeModeId == mode.id) { viewModel.selectMode(mode.id) }
            }
            IconButton(onClick = { creating = true }) {
                Icon(Icons.Default.Add, createLabel, tint = colors.onSurface)
            }
            if (state.modes.isNotEmpty()) {
                TextButton(onClick = { managing = !managing }) {
                    Text(stringResource(if (managing) UtilRes.string.done else Res.string.settings_button_mode_manage))
                }
            }
        }
        if (managing) {
            state.modes.forEach { mode ->
                val label = mode.label()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), color = colors.onSurface)
                    IconButton(onClick = { editing = mode }) {
                        Icon(Icons.Default.Edit, stringResource(Res.string.settings_button_mode_rename, label), tint = colors.onSurface)
                    }
                    IconButton(onClick = { deleting = mode }) {
                        Icon(Icons.Default.Delete, stringResource(Res.string.settings_button_mode_delete, label), tint = colors.error)
                    }
                }
            }
        }
        if (state.modes.isNotEmpty()) {
            Text(stringResource(Res.string.settings_button_mode_shared), color = colors.onSurfaceVariant, fontSize = 13.sp)
        }
    }

    val mode = editing
    if (creating || mode != null) {
        var name by remember(mode) { mutableStateOf(mode?.name.orEmpty()) }
        val fallback = stringResource(Res.string.settings_button_mode_number, mode?.number ?: state.nextNumber())
        val label = name.trim().ifEmpty { fallback }
        val duplicate = label.equals(defaultLabel, ignoreCase = true) || state.modes.any {
            it.id != mode?.id && label.equals(it.label(), ignoreCase = true)
        }
        val dismiss = {
            creating = false
            editing = null
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = {
                Text(
                    if (mode == null) createLabel else stringResource(Res.string.settings_button_mode_rename, mode.label()),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.settings_button_mode_name)) },
                    placeholder = { Text(fallback) },
                    isError = duplicate,
                    supportingText = if (duplicate) {
                        { Text(stringResource(Res.string.settings_button_mode_duplicate)) }
                    } else null,
                )
            },
            confirmButton = {
                TextButton(enabled = !duplicate, onClick = {
                    if (mode == null) viewModel.createMode(name) else viewModel.renameMode(mode.id, name)
                    dismiss()
                }) { Text(stringResource(UtilRes.string.save)) }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(UtilRes.string.cancel)) } },
        )
    }
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = {
                Text(
                    stringResource(Res.string.settings_button_mode_delete, target.label()),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = if (state.activeModeId == target.id) {
                { Text(stringResource(Res.string.settings_button_mode_delete_active)) }
            } else null,
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteMode(target.id)
                    deleting = null
                }) { Text(stringResource(UtilRes.string.delete), color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(UtilRes.string.cancel)) }
            },
        )
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = IndexTheme.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = if (selected) {
            { Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = colors.primary) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.redSurface,
            selectedLabelColor = colors.onSurface,
        ),
    )
}
