package coredevices.ring.ui.screens.settings

import androidx.compose.runtime.Composable
import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.settings_target_calendar_description
import coreapp.ring.generated.resources.settings_target_calendar_no_write_access
import coreapp.ring.generated.resources.settings_target_calendar_none
import coreapp.ring.generated.resources.settings_target_calendar_title
import coredevices.ui.CalendarTargetDialog
import org.jetbrains.compose.resources.stringResource

/** Lets the user pick which phone calendar the agent creates events in. */
@Composable
fun TargetCalendarDialog(onDismiss: () -> Unit) {
    CalendarTargetDialog(
        title = stringResource(Res.string.settings_target_calendar_title),
        description = stringResource(Res.string.settings_target_calendar_description),
        noneLabel = stringResource(Res.string.settings_target_calendar_none),
        noWriteLabel = stringResource(Res.string.settings_target_calendar_no_write_access),
        onDismiss = onDismiss,
    )
}
