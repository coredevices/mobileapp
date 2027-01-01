package coredevices.pebble.ui

import coredevices.ui.PebbleElevatedButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import kotlin.time.Clock
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.DensitySmall
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import coredevices.pebble.PebbleFeatures
import coredevices.pebble.Platform
import coredevices.pebble.rememberLibPebble
import io.rebble.libpebblecommon.connection.NotificationApps
import io.rebble.libpebblecommon.database.dao.ChannelAndCount
import io.rebble.libpebblecommon.database.isAfter
import io.rebble.libpebblecommon.database.entity.ChannelGroup
import io.rebble.libpebblecommon.database.entity.ChannelItem
import io.rebble.libpebblecommon.database.entity.MatchField
import io.rebble.libpebblecommon.database.entity.MatchType
import io.rebble.libpebblecommon.database.entity.MuteState
import io.rebble.libpebblecommon.database.entity.NotificationAppItem
import io.rebble.libpebblecommon.database.entity.NotificationRuleEntity
import io.rebble.libpebblecommon.database.entity.TargetType
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.notif_app_title
import coreapp.pebble.generated.resources.notif_app_channels
import coreapp.pebble.generated.resources.notif_app_notified_only
import coreapp.pebble.generated.resources.notif_app_default_group
import coreapp.pebble.generated.resources.notif_app_allow_duplicates
import coreapp.pebble.generated.resources.notif_app_send_images
import coreapp.pebble.generated.resources.notif_app_duration_hours_minutes
import coreapp.pebble.generated.resources.notif_app_duration_minutes
import coreapp.pebble.generated.resources.notif_app_muted_for_day
import coreapp.pebble.generated.resources.notif_app_muted_for_hour
import coreapp.pebble.generated.resources.notif_app_muted_always
import coreapp.pebble.generated.resources.notif_app_muted_weekdays
import coreapp.pebble.generated.resources.notif_app_muted_weekends
import coreapp.pebble.generated.resources.notif_app_filter_rules
import coreapp.pebble.generated.resources.notif_app_no_rules
import coreapp.pebble.generated.resources.notif_app_rules_blocked
import coreapp.pebble.generated.resources.notif_app_match_regex
import coreapp.pebble.generated.resources.notif_app_match_text
import coreapp.pebble.generated.resources.notif_app_field_title
import coreapp.pebble.generated.resources.notif_app_field_body
import coreapp.pebble.generated.resources.notif_app_field_title_body
import coreapp.pebble.generated.resources.notif_app_field_both
import coreapp.pebble.generated.resources.notif_app_case_sensitive_label
import coreapp.pebble.generated.resources.notif_app_case_insensitive_label
import coreapp.pebble.generated.resources.notif_app_rule_summary
import coreapp.pebble.generated.resources.notif_app_edit_rule
import coreapp.pebble.generated.resources.notif_app_delete_rule
import coreapp.pebble.generated.resources.notif_app_add_rule
import coreapp.pebble.generated.resources.notif_app_invalid_regex
import coreapp.pebble.generated.resources.notif_app_match_type
import coreapp.pebble.generated.resources.notif_app_match_field
import coreapp.pebble.generated.resources.notif_app_pattern
import coreapp.pebble.generated.resources.notif_app_case_sensitive
import coreapp.pebble.generated.resources.notif_app_view_notifications
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.cancel
import coreapp.util.generated.resources.done
import coreapp.util.generated.resources.save
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString

class NotificationAppScreenViewModel : ViewModel() {
    val onlyNotified = mutableStateOf(false)
}

@Composable
fun NotificationAppScreen(
    topBarParams: TopBarParams,
    packageName: String,
    nav: NavBarNav,
) {
    Box(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        val viewModel = koinViewModel<NotificationAppScreenViewModel>()
        val notificationApps: NotificationApps = koinInject()
        val platform = koinInject<Platform>()
        val pebbleFeatures: PebbleFeatures = koinInject()
        val libPebbleConfig by rememberLibPebble().config.collectAsState()
        val sendImagesEnabledGlobally = libPebbleConfig.notificationConfig.sendNotificationImages
        val appWrapperFlow = remember(packageName) {
            notificationApps.notificationApps()
                .map { it.firstOrNull { it.app.packageName == packageName } }
        }
        val appWrapper by appWrapperFlow.collectAsState(null)
        val channelCountsFlow = remember(packageName) {
            notificationApps.notificationAppChannelCounts(packageName)
                .map { it.associateBy { it.channelId } }
        }
        val channelCounts by channelCountsFlow.collectAsState(emptyMap())
        val channelGroups by remember(appWrapper, channelCounts, viewModel.onlyNotified.value) {
            derivedStateOf {
                appWrapper?.let {
                    it.app.channelGroups.mapNotNull { group ->
                        val filteredChannels = group.channels.filter { channel ->
                            if (viewModel.onlyNotified.value) {
                                (channelCounts[channel.id]?.count ?: 0) > 0
                            } else {
                                true
                            }
                        }
                        // Don't show empty groups
                        if (filteredChannels.isNotEmpty()) {
                            ChannelGroup(group.id, group.name, filteredChannels)
                        } else null
                    }
                } ?: emptyList()
            }
        }
        LaunchedEffect(Unit) {
            topBarParams.searchAvailable(null)
            topBarParams.actions {}
            topBarParams.title(getString(Res.string.notif_app_title))
        }
        appWrapper?.let { appWrapper ->
            val app = appWrapper.app
            val bootConfig = rememberBootConfig()
            LazyColumn(
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    NotificationAppCard(
                        entry = appWrapper,
                        notificationApps = notificationApps,
                        bootConfig = bootConfig,
                        platform = platform,
                        nav = nav,
                        clickable = false,
                        showBadge = false,
                    )
                }
                item {
                    SelectVibePatternOrNone(
                        currentPattern = appWrapper.app.vibePatternName,
                        onChangePattern = { pattern ->
                            notificationApps.updateNotificationAppState(
                                packageName = appWrapper.app.packageName,
                                vibePatternName = pattern?.name,
                                colorName = appWrapper.app.colorName,
                                iconCode = appWrapper.app.iconCode,
                            )
                        },
                    )
                }
                item {
                    val defaultColor = remember(app.packageName) {
                        notificationApps.defaultColorForApp(app.packageName)
                    }
                    SelectColorOrNone(
                        currentColorName = appWrapper.app.colorName,
                        defaultColor = defaultColor,
                        onChangeColor = { color ->
                            notificationApps.updateNotificationAppState(
                                packageName = appWrapper.app.packageName,
                                vibePatternName = appWrapper.app.vibePatternName,
                                colorName = color?.name,
                                iconCode = appWrapper.app.iconCode,
                            )
                        },
                    )
                }
                item {
                    SelectIconOrNone(
                        currentIcon = TimelineIcon.fromCode(appWrapper.app.iconCode),
                        onChangeIcon = { icon ->
                            notificationApps.updateNotificationAppState(
                                packageName = appWrapper.app.packageName,
                                vibePatternName = appWrapper.app.vibePatternName,
                                colorName = appWrapper.app.colorName,
                                iconCode = icon?.code,
                            )
                        },
                    )
                }
                // Rules and channels sections - only available on Android
                // (iOS doesn't have notification channels)
                if (platform == Platform.Android) {
                    item {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            ElevatedCard(
                                elevation = CardDefaults.cardElevation(
                                    defaultElevation = 6.dp
                                ),
                                modifier = Modifier.padding(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                ) {
                                    Text(stringResource(Res.string.notif_app_channels), fontSize = 20.sp)
                                    FilterChip(
                                        onClick = {
                                            viewModel.onlyNotified.value = !viewModel.onlyNotified.value
                                        },
                                        label = {
                                            Text(stringResource(Res.string.notif_app_notified_only))
                                        },
                                        selected = viewModel.onlyNotified.value,
                                        leadingIcon = if (viewModel.onlyNotified.value) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Filled.Done,
                                                    contentDescription = stringResource(UtilRes.string.done),
                                                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                    )
                                }
                                channelGroups.forEach { group ->
                                    if (channelGroups.size > 1) {
                                        Text(
                                            text = group.name ?: stringResource(Res.string.notif_app_default_group),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 4.dp).padding(bottom = 4.dp),
                                        )
                                    }
                                    group.channels.forEach { channel ->
                                        ChannelCard(
                                            channelItem = channel,
                                            app = app,
                                            notificationApps = notificationApps,
                                            channelCounts = channelCounts,
                                            nav = nav,
                                        )
                                    }
                                    if (group != channelGroups.last()) {
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                    }
                                }
                            }
                        }
                    }
                    item {
                        ElevatedCard(
                            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                            modifier = Modifier.padding(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                            ) {
                                Text(stringResource(Res.string.notif_app_allow_duplicates), fontSize = 17.sp)
                                Switch(
                                    checked = appWrapper.app.allowDuplicates,
                                    onCheckedChange = { newValue ->
                                        notificationApps.updateNotificationAppAllowDuplicates(
                                            packageName = appWrapper.app.packageName,
                                            allowDuplicates = newValue,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    if (pebbleFeatures.supportsNotificationImages()) item {
                        ElevatedCard(
                            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                            modifier = Modifier.padding(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                            ) {
                                Text(stringResource(Res.string.notif_app_send_images), fontSize = 17.sp)
                                Switch(
                                    checked = appWrapper.app.sendImages,
                                    enabled = sendImagesEnabledGlobally,
                                    onCheckedChange = { newValue ->
                                        notificationApps.updateNotificationAppSendImages(
                                            packageName = appWrapper.app.packageName,
                                            sendImages = newValue,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                
                // Notification filtering rules - synced to watch via BlobDB
                item {
                    NotificationRulesSection(
                        app = appWrapper.app,
                        notificationApps = notificationApps,
                        platform = platform,
                    )
                }

                item {
                    val expiration = app.muteExpiration
                    val now = Clock.System.now()
                    val isTemporaryMuted = expiration != null && expiration.isAfter(now)

                    val muteReasonText = when {
                        isTemporaryMuted -> {
                            val duration = expiration!!.instant - now
                            val timeString = duration.toComponents { hours, minutes, _, _ ->
                                if (hours > 0) {
                                    stringResource(Res.string.notif_app_duration_hours_minutes, hours, minutes)
                                } else {
                                    stringResource(Res.string.notif_app_duration_minutes, minutes)
                                }
                            }
                            if (duration.inWholeHours >= 2) {
                                stringResource(Res.string.notif_app_muted_for_day, timeString)
                            } else {
                                stringResource(Res.string.notif_app_muted_for_hour, timeString)
                            }
                        }
                        app.muteState == MuteState.Always -> stringResource(Res.string.notif_app_muted_always)
                        app.muteState == MuteState.Weekdays -> stringResource(Res.string.notif_app_muted_weekdays)
                        app.muteState == MuteState.Weekends -> stringResource(Res.string.notif_app_muted_weekends)
                        else -> null
                    }

                    if (muteReasonText != null) {
                        Text(
                            text = muteReasonText,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRulesSection(
    app: NotificationAppItem,
    notificationApps: NotificationApps,
    platform: Platform,
) {
    val query = remember(app) { notificationApps.notificationRulesForApp(app.packageName) }
    val rules by query.collectAsState(emptyList())
    var editingRule by remember { mutableStateOf<NotificationRuleEntity?>(null) }
    var showDialog by remember { mutableStateOf(false) }

    ElevatedCard(
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier = Modifier.padding(10.dp).fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(Res.string.notif_app_filter_rules), fontSize = 20.sp, modifier = Modifier.padding(bottom = 8.dp))
            Text(
                if (rules.isEmpty()) stringResource(Res.string.notif_app_no_rules)
                else stringResource(Res.string.notif_app_rules_blocked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp).fillMaxWidth(),
            )
            rules.forEach { rule ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.shapes.medium,
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rule.pattern)
                        Spacer(Modifier.height(2.dp))
                        val matchTypeLabel = if (rule.matchType == MatchType.Regex) stringResource(Res.string.notif_app_match_regex) else stringResource(Res.string.notif_app_match_text)
                        val fieldLabel = when (rule.matchField) {
                            MatchField.Title -> stringResource(Res.string.notif_app_field_title)
                            MatchField.Body -> stringResource(Res.string.notif_app_field_body)
                            MatchField.Both -> stringResource(Res.string.notif_app_field_title_body)
                        }
                        val caseLabel = if (rule.caseSensitive) stringResource(Res.string.notif_app_case_sensitive_label) else stringResource(Res.string.notif_app_case_insensitive_label)
                        Text(
                            stringResource(Res.string.notif_app_rule_summary, matchTypeLabel, fieldLabel, caseLabel),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = {
                        editingRule = rule
                        showDialog = true
                    }) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(Res.string.notif_app_edit_rule))
                    }
                    IconButton(onClick = {
                        notificationApps.deleteNotificationRule(rule)
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.notif_app_delete_rule))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            PebbleElevatedButton(
                text = stringResource(Res.string.notif_app_add_rule),
                onClick = {
                    editingRule = null
                    showDialog = true
                },
                icon = Icons.Filled.Add,
                contentDescription = stringResource(Res.string.notif_app_add_rule),
                primaryColor = true,
                modifier = Modifier.align(Alignment.End),
            )
        }
    }

    if (showDialog) {
        NotificationRuleDialog(
            existing = editingRule,
            platform = platform,
            onDismiss = { showDialog = false },
            onSave = { rule ->
                val entity = rule.copy(
                    targetType = TargetType.App,
                    target = app.packageName,
                )
                notificationApps.upsertNotificationRule(entity)
                showDialog = false
            },
        )
    }
}

@Composable
private fun NotificationRuleDialog(
    existing: NotificationRuleEntity?,
    platform: Platform,
    onDismiss: () -> Unit,
    onSave: (NotificationRuleEntity) -> Unit,
) {
    var matchType by remember(existing) { mutableStateOf(existing?.matchType ?: MatchType.Text) }
    var matchField by remember(existing) { mutableStateOf(existing?.matchField ?: MatchField.Both) }
    var pattern by remember(existing) { mutableStateOf(existing?.pattern ?: "") }
    var caseSensitive by remember(existing) { mutableStateOf(existing?.caseSensitive ?: false) }

    val invalidRegex = stringResource(Res.string.notif_app_invalid_regex)
    val regexError = remember(pattern, matchType, invalidRegex) {
        if (matchType == MatchType.Regex && pattern.isNotEmpty()) {
            try { Regex(pattern); null } catch (e: Exception) { e.message ?: invalidRegex }
        } else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing != null) stringResource(Res.string.notif_app_edit_rule) else stringResource(Res.string.notif_app_add_rule)) },
        text = {
            Column {
                Text(stringResource(Res.string.notif_app_match_type), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 4.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = matchType == MatchType.Text,
                        onClick = { matchType = MatchType.Text },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) { Text(stringResource(Res.string.notif_app_match_text)) }
                    SegmentedButton(
                        selected = matchType == MatchType.Regex,
                        onClick = { matchType = MatchType.Regex },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        enabled = platform != Platform.IOS
                    ) { Text(stringResource(Res.string.notif_app_match_regex)) }
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(Res.string.notif_app_match_field), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 4.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = matchField == MatchField.Both,
                        onClick = { matchField = MatchField.Both },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                    ) { Text(stringResource(Res.string.notif_app_field_both)) }
                    SegmentedButton(
                        selected = matchField == MatchField.Title,
                        onClick = { matchField = MatchField.Title },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                    ) { Text(stringResource(Res.string.notif_app_field_title)) }
                    SegmentedButton(
                        selected = matchField == MatchField.Body,
                        onClick = { matchField = MatchField.Body },
                        shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                    ) { Text(stringResource(Res.string.notif_app_field_body)) }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text(stringResource(Res.string.notif_app_pattern)) },
                    isError = regexError != null,
                    supportingText = if (regexError != null) {{ Text(regexError) }} else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 12.dp)
                        .clickable { caseSensitive = !caseSensitive },
                ) {
                    Checkbox(
                        checked = caseSensitive,
                        onCheckedChange = null,
                    )
                    Text(stringResource(Res.string.notif_app_case_sensitive), modifier = Modifier.padding(start = 4.dp))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        NotificationRuleEntity(
                            id = existing?.id ?: 0,
                            targetType = existing?.targetType ?: TargetType.App,
                            target = existing?.target,
                            matchType = matchType,
                            matchField = matchField,
                            pattern = pattern,
                            caseSensitive = caseSensitive,
                        )
                    )
                },
                enabled = pattern.isNotBlank() && regexError == null,
            ) { Text(stringResource(UtilRes.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UtilRes.string.cancel)) }
        },
    )
}

@Composable
private fun ChannelCard(
    channelItem: ChannelItem,
    app: NotificationAppItem,
    notificationApps: NotificationApps,
    channelCounts: Map<String, ChannelAndCount>,
    nav: NavBarNav,
) {
    val expiration = app.muteExpiration
    val now = Clock.System.now()
    val appMuted = when {
        expiration != null && expiration.isAfter(now) -> true
        app.muteState == MuteState.Never -> false
        else -> true
    }
    val channelMuted = channelItem.muteState != MuteState.Never
    val count = channelCounts[channelItem.id]?.count
    val clickable = count != null && count > 0
    val modifier = if (clickable) {
        Modifier.clickable {
            nav.navigateTo(
                PebbleNavBarRoutes.AppNotificationViewerRoute(
                    packageName = app.packageName,
                    channelId = channelItem.id,
                )
            )
        }
    } else Modifier
    ListItem(
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(channelItem.name, fontSize = 17.sp)
                if (clickable) {
                    Badge(modifier = Modifier.padding(horizontal = 7.dp)) {
                        Text("$count")
                    }
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (clickable) {
                    Icon(
                        Icons.Outlined.DensitySmall,
                        stringResource(Res.string.notif_app_view_notifications),
                        modifier = Modifier.padding(start = 4.dp, end = 10.dp)
                    )
                }
                Switch(
                    checked = !channelMuted,
                    onCheckedChange = {
                        val toggledState = if (channelMuted) MuteState.Never else MuteState.Always
                        notificationApps.updateNotificationChannelMuteState(
                            packageName = app.packageName,
                            channelId = channelItem.id,
                            muteState = toggledState,
                        )
                    },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Color.Red,
                        uncheckedTrackColor = Color.White
                    ),
                    enabled = !appMuted,
                )
            }
        }
    )
}

@Preview
@Composable
fun NotificationAppScreenPreview() {
    PreviewWrapper {
        NotificationAppScreen(
            topBarParams = WrapperTopBarParams,
            nav = NoOpNavBarNav,
            packageName = "com.test.app",
        )
    }
}
