package coredevices.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.cancel
import coreapp.util.generated.resources.ok
import coredevices.ui.M3Dialog
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Writable calendars first, alphabetically; read-only ones trail so they can be greyed out. */
internal fun orderCalendarsForPicker(calendars: List<CalendarEntity>): List<CalendarEntity> =
    calendars.sortedWith(
        compareByDescending<CalendarEntity> { it.writable }.thenBy { it.name.lowercase() }
    )

/** The stored target only while it is present and writable; null otherwise, never a substitute. */
internal fun validTargetSelection(targetId: Int?, calendars: List<CalendarEntity>): Int? =
    targetId?.takeIf { id -> calendars.any { it.id == id && it.writable } }

/** Lets the user pick which phone calendar new events go to, from the calendar plugin's settings. */
@Composable
fun CalendarTargetDialog(
    title: String,
    description: String,
    noneLabel: String,
    noWriteLabel: String,
    onDismiss: () -> Unit,
) {
    val libPebble = koinInject<LibPebble>()
    val calendars by remember { libPebble.calendars().map(::orderCalendarsForPicker) }
        .collectAsState(emptyList())
    var selectedId by remember { mutableStateOf(libPebble.targetCalendar.value) }

    // Only a still-valid, writable stored target stays selected; never silently pick another one.
    LaunchedEffect(calendars) {
        if (calendars.isNotEmpty()) {
            selectedId = validTargetSelection(selectedId, calendars)
        }
    }
    val canConfirm = selectedId != null && calendars.any { it.id == selectedId && it.writable }

    M3Dialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(UtilRes.string.cancel)) }
            TextButton(
                enabled = canConfirm,
                onClick = {
                    libPebble.setTargetCalendar(selectedId)
                    onDismiss()
                }
            ) { Text(stringResource(UtilRes.string.ok)) }
        }
    ) {
        Column(
            modifier = Modifier.heightIn(max = 400.dp)
        ) {
            Text(
                description,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(12.dp))
            if (calendars.isEmpty()) {
                Text(noneLabel)
            } else {
                if (selectedId == null) {
                    Text(
                        noneLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(calendars.size) { i ->
                        val calendar = calendars[i]
                        CalendarRow(
                            calendar = calendar,
                            selected = selectedId == calendar.id,
                            noWriteLabel = noWriteLabel,
                            onSelect = { selectedId = calendar.id }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarRow(
    calendar: CalendarEntity,
    selected: Boolean,
    noWriteLabel: String,
    onSelect: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (calendar.writable) 1f else 0.5f)
            .clickable(enabled = calendar.writable, onClick = onSelect)
    ) {
        RadioButton(
            enabled = calendar.writable,
            selected = selected,
            onClick = onSelect
        )
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(12.dp).background(Color(calendar.color), CircleShape))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(calendar.name)
            if (!calendar.writable) {
                Text(
                    noWriteLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
