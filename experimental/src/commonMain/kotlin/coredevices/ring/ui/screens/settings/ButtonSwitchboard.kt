package coredevices.ring.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Webhook
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.settings_button_mode_default
import coreapp.ring.generated.resources.settings_button_mode_use_default
import coreapp.ring.generated.resources.settings_gesture_also
import coreapp.ring.generated.resources.settings_gesture_also_send_to_webhook
import coreapp.ring.generated.resources.settings_gesture_click
import coreapp.ring.generated.resources.settings_gesture_click_hold
import coreapp.ring.generated.resources.settings_gesture_command
import coreapp.ring.generated.resources.settings_gesture_command_help
import coreapp.ring.generated.resources.settings_gesture_command_placeholder
import coreapp.ring.generated.resources.settings_gesture_configure
import coreapp.ring.generated.resources.settings_gesture_dest_agent_command
import coreapp.ring.generated.resources.settings_gesture_dest_agent_plugin
import coreapp.ring.generated.resources.settings_gesture_dest_index_agent
import coreapp.ring.generated.resources.settings_gesture_dest_local_agent
import coreapp.ring.generated.resources.settings_gesture_dest_next_track
import coreapp.ring.generated.resources.settings_gesture_dest_nothing
import coreapp.ring.generated.resources.settings_gesture_dest_play_pause
import coreapp.ring.generated.resources.settings_gesture_dest_previous_track
import coreapp.ring.generated.resources.settings_gesture_dest_unavailable_agent
import coreapp.ring.generated.resources.settings_gesture_dest_web_search
import coreapp.ring.generated.resources.settings_gesture_dest_webhook
import coreapp.ring.generated.resources.settings_gesture_dest_webhook_only
import coreapp.ring.generated.resources.settings_gesture_double_click
import coreapp.ring.generated.resources.settings_gesture_hold
import coreapp.ring.generated.resources.settings_gesture_no_longer_installed
import coreapp.ring.generated.resources.settings_gesture_option_agent_command
import coreapp.ring.generated.resources.settings_gesture_option_next_track
import coreapp.ring.generated.resources.settings_gesture_option_play_pause
import coreapp.ring.generated.resources.settings_gesture_option_previous_track
import coreapp.ring.generated.resources.settings_gesture_option_webhook
import coreapp.ring.generated.resources.settings_gesture_other_agents
import coreapp.ring.generated.resources.settings_gesture_other_agents_subtitle
import coreapp.ring.generated.resources.settings_gesture_send_to_webhook
import coreapp.ring.generated.resources.settings_gesture_sub_agent_command
import coreapp.ring.generated.resources.settings_gesture_sub_index_agent
import coreapp.ring.generated.resources.settings_gesture_sub_local_agent
import coreapp.ring.generated.resources.settings_gesture_sub_web_search
import coreapp.ring.generated.resources.settings_gesture_sub_webhook
import coreapp.ring.generated.resources.settings_gesture_sub_webhook_only
import coreapp.ring.generated.resources.settings_gesture_triple_click
import coreapp.ring.generated.resources.settings_gesture_webhook_not_configured
import coreapp.ring.generated.resources.settings_gesture_webhook_settings
import coreapp.util.generated.resources.connect
import coreapp.util.generated.resources.loading
import coredevices.ring.agent.integrations.providers.IntegrationProvider
import coredevices.ring.agent.pebble_plugin.StorePlugin
import coredevices.ring.external.indexwebhook.IndexWebhookConfig
import coredevices.ring.external.indexwebhook.sendsFor
import coredevices.ring.service.button.ButtonMode
import coredevices.ring.service.button.GestureDestination
import coredevices.ring.service.button.GestureKind
import coredevices.ring.service.button.RingGesture
import coredevices.ring.ui.theme.IndexTheme
import coredevices.ring.ui.viewmodel.DestinationItem
import coredevices.ring.ui.viewmodel.isConnected
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import coreapp.util.generated.resources.Res as UtilRes

private val DOT = 9.dp
private val TILE_WIDTH = 168.dp
private val LABEL_WIDTH = 106.dp
private val TILE_SHAPE = RoundedCornerShape(10.dp)

val RingGesture.gestureLabel: String
    get() = when (this) {
        RingGesture.Click -> "Click"
        RingGesture.DoubleClick -> "Double click"
        RingGesture.TripleClick -> "Triple click"
        RingGesture.Hold -> "Hold & Talk"
        RingGesture.ClickHold -> "Double click & hold"
    }

val RingGesture.gestureLabelRes: StringResource
    get() = when (this) {
        RingGesture.Click -> Res.string.settings_gesture_click
        RingGesture.DoubleClick -> Res.string.settings_gesture_double_click
        RingGesture.TripleClick -> Res.string.settings_gesture_triple_click
        RingGesture.Hold -> Res.string.settings_gesture_hold
        RingGesture.ClickHold -> Res.string.settings_gesture_click_hold
    }

/** Press pattern drawn as one rounded segment per press: [DOT] wide is a click, wider is a hold. */
val RingGesture.glyph: List<Dp>
    get() = when (this) {
        RingGesture.Click -> listOf(DOT)
        RingGesture.DoubleClick -> listOf(DOT, DOT)
        RingGesture.TripleClick -> listOf(DOT, DOT, DOT)
        RingGesture.Hold -> listOf(38.dp)
        RingGesture.ClickHold -> listOf(DOT, 26.dp)
    }

val DestinationItem.Installed.route: GestureDestination.AgentPlugin get() = GestureDestination.AgentPlugin(id)

/** Tile labels for agent plugin routes, by provider id; null while the agents are still loading. */
fun List<DestinationItem>?.agentTitles(): Map<String, String>? =
    this?.filterIsInstance<DestinationItem.Installed>()?.associate { it.id to it.title }

/** The installed plugin [destination] routes to, when it is connected and has a locker page to open. */
internal fun List<DestinationItem>.configurableAgentFor(destination: GestureDestination): DestinationItem.Installed? =
    filterIsInstance<DestinationItem.Installed>().firstOrNull { it.route == destination && it.isConfigurable() }

/** [current] when it routes to an agent plugin that is no longer installed, kept listed so it can be changed.
 *  Null while [agents] are still loading: the plugin is not known to be gone yet. */
fun missingAgentRoute(current: GestureDestination, agents: List<DestinationItem>?): GestureDestination.AgentPlugin? =
    (current as? GestureDestination.AgentPlugin)
        ?.takeIf { route -> agents != null && agents.none { it is DestinationItem.Installed && it.route == route } }

/** Agent plugins are not listed here: the sheet groups them under "Other agents" after [GestureDestination.LocalAgent]. */
fun destinationsFor(kind: GestureKind): List<GestureDestination> = when (kind) {
    GestureKind.Music -> listOf(
        GestureDestination.PlayPause,
        GestureDestination.NextTrack,
        GestureDestination.PreviousTrack,
        GestureDestination.AgentCommand,
        GestureDestination.Webhook,
        GestureDestination.Nothing,
    )
    GestureKind.Recording -> listOf(
        GestureDestination.IndexAgent,
        GestureDestination.LocalAgent,
        GestureDestination.WebSearch,
        GestureDestination.WebhookOnly,
        GestureDestination.Nothing,
    )
}

/** True while the sheet still shows something to configure below the choice — the webhook row.
 *  Otherwise picking a destination is the whole interaction and the sheet closes itself.
 *  Mirrors what [GestureDestinationSheet] renders. */
internal fun gestureSheetStaysOpenFor(
    gesture: RingGesture,
    destination: GestureDestination,
): Boolean = destination == GestureDestination.Webhook ||
    destination == GestureDestination.AgentCommand ||
    (gesture.kind == GestureKind.Recording && destination != GestureDestination.Nothing)

/** [agentTitles] names agent plugins by provider id, or is null while they are still loading;
 *  a route to one that has loaded as not installed reads as unavailable. */
fun GestureDestination.tileLabel(agentTitles: Map<String, String>?): String = when (this) {
    GestureDestination.PlayPause -> "Play/Pause"
    GestureDestination.NextTrack -> "Next track"
    GestureDestination.PreviousTrack -> "Previous track"
    GestureDestination.IndexAgent -> "Index agent"
    GestureDestination.LocalAgent -> "Local agent"
    GestureDestination.WebSearch -> "Web search"
    GestureDestination.WebhookOnly -> "Webhook only"
    GestureDestination.Webhook -> "Webhook"
    GestureDestination.AgentCommand -> "Agent command"
    is GestureDestination.AgentPlugin ->
        if (agentTitles == null) "Agent plugin" else agentTitles[providerId] ?: "Unavailable agent"
    GestureDestination.Nothing -> "Nothing"
}

val GestureDestination.tileLabel: String get() = tileLabel(emptyMap())

/** The UI counterpart of [tileLabel], which stays English for bug reports. */
@Composable
fun GestureDestination.localizedTileLabel(agentTitles: Map<String, String>?): String = when (this) {
    GestureDestination.PlayPause -> stringResource(Res.string.settings_gesture_dest_play_pause)
    GestureDestination.NextTrack -> stringResource(Res.string.settings_gesture_dest_next_track)
    GestureDestination.PreviousTrack -> stringResource(Res.string.settings_gesture_dest_previous_track)
    GestureDestination.IndexAgent -> stringResource(Res.string.settings_gesture_dest_index_agent)
    GestureDestination.LocalAgent -> stringResource(Res.string.settings_gesture_dest_local_agent)
    GestureDestination.WebSearch -> stringResource(Res.string.settings_gesture_dest_web_search)
    GestureDestination.WebhookOnly -> stringResource(Res.string.settings_gesture_dest_webhook_only)
    GestureDestination.Webhook -> stringResource(Res.string.settings_gesture_dest_webhook)
    GestureDestination.AgentCommand -> stringResource(Res.string.settings_gesture_dest_agent_command)
    is GestureDestination.AgentPlugin -> if (agentTitles == null) {
        stringResource(Res.string.settings_gesture_dest_agent_plugin)
    } else {
        agentTitles[providerId] ?: stringResource(Res.string.settings_gesture_dest_unavailable_agent)
    }
    GestureDestination.Nothing -> stringResource(Res.string.settings_gesture_dest_nothing)
}

@Composable
private fun GestureDestination.optionLabel(agentTitles: Map<String, String>?): String = when (this) {
    GestureDestination.PlayPause -> stringResource(Res.string.settings_gesture_option_play_pause)
    GestureDestination.NextTrack -> stringResource(Res.string.settings_gesture_option_next_track)
    GestureDestination.Webhook -> stringResource(Res.string.settings_gesture_option_webhook)
    GestureDestination.AgentCommand -> stringResource(Res.string.settings_gesture_option_agent_command)
    GestureDestination.PreviousTrack -> stringResource(Res.string.settings_gesture_option_previous_track)
    else -> localizedTileLabel(agentTitles)
}

private val GestureDestination.optionSub: StringResource?
    get() = when (this) {
        GestureDestination.IndexAgent -> Res.string.settings_gesture_sub_index_agent
        GestureDestination.LocalAgent -> Res.string.settings_gesture_sub_local_agent
        GestureDestination.WebSearch -> Res.string.settings_gesture_sub_web_search
        GestureDestination.WebhookOnly -> Res.string.settings_gesture_sub_webhook_only
        GestureDestination.Webhook -> Res.string.settings_gesture_sub_webhook
        GestureDestination.AgentCommand -> Res.string.settings_gesture_sub_agent_command
        else -> null
    }

private val GestureDestination.icon: ImageVector
    get() = when (this) {
        GestureDestination.PlayPause -> Icons.Default.PlayArrow
        GestureDestination.NextTrack -> Icons.Default.SkipNext
        GestureDestination.PreviousTrack -> Icons.Default.SkipPrevious
        GestureDestination.IndexAgent -> Icons.Default.GraphicEq
        GestureDestination.LocalAgent -> Icons.Default.Smartphone
        GestureDestination.WebSearch -> Icons.Default.Search
        GestureDestination.WebhookOnly, GestureDestination.Webhook -> Icons.Default.Webhook
        GestureDestination.AgentCommand -> Icons.Default.Bolt
        is GestureDestination.AgentPlugin -> Icons.AutoMirrored.Filled.Send
        GestureDestination.Nothing -> Icons.Default.Block
    }

@Composable
internal fun ButtonSwitchboard(
    routes: Map<RingGesture, GestureDestination>,
    defaultRoutes: Map<RingGesture, GestureDestination>,
    mode: ButtonMode?,
    commands: Map<RingGesture, String>,
    webhookConfigFor: (RingGesture) -> IndexWebhookConfig,
    onSetRoute: (RingGesture, GestureDestination?) -> Unit,
    onSetCommand: (RingGesture, String) -> Unit,
    onOpenWebhookSettings: (RingGesture) -> Unit,
    onDisableWebhook: (RingGesture) -> Unit,
    /** Null while the agents are still loading. */
    agentDestinations: List<DestinationItem>? = emptyList(),
    onConnectAgentPlugin: (IntegrationProvider) -> Unit = {},
    onInstallAgentPlugin: (StorePlugin) -> Unit = {},
    onConfigureAgentPlugin: (IntegrationProvider) -> Unit = {},
) {
    var sheetGesture by remember(mode?.id) { mutableStateOf<RingGesture?>(null) }
    val agentTitles = agentDestinations.agentTitles()

    Column(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RingGesture.entries.forEach { gesture ->
            val destination = routes[gesture] ?: GestureDestination.Nothing
            val webhook = webhookConfigFor(gesture)
            Column {
                GestureRow(
                    gesture = gesture,
                    destination = destination,
                    inherited = mode != null && gesture !in mode.overrides,
                    agentTitles = agentTitles,
                    command = commands[gesture].orEmpty(),
                    onEdit = { sheetGesture = gesture },
                    onConfigure = agentDestinations?.configurableAgentFor(destination)?.let { plugin ->
                        { onConfigureAgentPlugin(plugin.provider) }
                    },
                )
                if (destination is GestureDestination.Recording &&
                    destination != GestureDestination.WebhookOnly && webhook.sendsFor(destination)
                ) {
                    WebhookCopyRow(onClick = { onOpenWebhookSettings(gesture) })
                }
            }
        }
    }

    sheetGesture?.let { gesture ->
        val default = defaultRoutes[gesture] ?: GestureDestination.Nothing
        GestureDestinationSheet(
            gesture = gesture,
            current = routes[gesture] ?: GestureDestination.Nothing,
            default = default.takeIf { mode != null },
            inherited = mode != null && gesture !in mode.overrides,
            agentDestinations = agentDestinations,
            command = commands[gesture].orEmpty(),
            onSetCommand = { onSetCommand(gesture, it) },
            webhookUrl = webhookConfigFor(gesture).takeIf { it.isActive }?.url,
            webhookCopyOn = webhookConfigFor(gesture).isActive,
            onSelect = {
                onSetRoute(gesture, it)
                if (it == null || !gestureSheetStaysOpenFor(gesture, it)) sheetGesture = null
            },
            onConnectAgentPlugin = {
                sheetGesture = null
                onConnectAgentPlugin(it)
            },
            onInstallAgentPlugin = {
                sheetGesture = null
                onInstallAgentPlugin(it)
            },
            onConfigureAgentPlugin = {
                sheetGesture = null
                onConfigureAgentPlugin(it)
            },
            onOpenWebhookSettings = {
                sheetGesture = null
                onOpenWebhookSettings(gesture)
            },
            onSetWebhookCopy = { on ->
                if (on) {
                    sheetGesture = null
                    onOpenWebhookSettings(gesture)
                } else {
                    onDisableWebhook(gesture)
                }
            },
            onDismiss = { sheetGesture = null },
        )
    }
}

@Composable
private fun GestureRow(
    gesture: RingGesture,
    destination: GestureDestination,
    inherited: Boolean,
    agentTitles: Map<String, String>?,
    command: String,
    onEdit: () -> Unit,
    onConfigure: (() -> Unit)?,
) {
    val recording = gesture.kind == GestureKind.Recording
    val isIndexAgent = destination == GestureDestination.IndexAgent ||
        destination == GestureDestination.LocalAgent
    val colors = IndexTheme.colors
    val accent = colors.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.width(LABEL_WIDTH),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            GestureGlyph(
                gesture = gesture,
                color = if (recording) accent else colors.onSurface,
            )
            Text(
                stringResource(gesture.gestureLabelRes),
                fontSize = 12.sp,
                // The design's 12px label fits the 106dp column only without the
                // 0.5sp letter spacing bodyLarge would otherwise contribute.
                letterSpacing = 0.sp,
                color = colors.onSurfaceVariant,
            )
        }
        // The connector pairs with the tile rather than the whole row, so it meets the tile's
        // centre; the glyph column is taller and would otherwise pull the midpoint upwards.
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(2.dp)
                    .background(if (recording) accent else colors.outlineVariant)
            )
            Row(
                modifier = Modifier
                    .width(TILE_WIDTH)
                    .clip(TILE_SHAPE)
                    .background(if (isIndexAgent) colors.redSurface else Color.Transparent)
                    .border(
                        width = if (isIndexAgent) 1.5.dp else 1.dp,
                        color = if (isIndexAgent) accent else colors.outlineVariant,
                        shape = TILE_SHAPE,
                    )
                    .clickable(onClick = onEdit)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    destination.icon,
                    contentDescription = null,
                    tint = if (isIndexAgent) accent else colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        command.trim().takeIf { destination == GestureDestination.AgentCommand && it.isNotEmpty() }
                            ?.let { "“$it”" }
                            ?: destination.localizedTileLabel(agentTitles),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (isIndexAgent) FontWeight.Medium else FontWeight.Normal,
                        color = colors.onSurface,
                    )
                    if (inherited) {
                        Text(stringResource(Res.string.settings_button_mode_default), fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                }
                if (onConfigure != null) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = stringResource(Res.string.settings_gesture_configure),
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onConfigure),
                    )
                }
            }
        }
    }
}

@Composable
private fun GestureGlyph(gesture: RingGesture, color: Color, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        gesture.glyph.forEach { segment ->
            Box(
                modifier = Modifier
                    .size(width = segment, height = 9.dp)
                    .background(color, if (segment == DOT) CircleShape else RoundedCornerShape(5.dp))
            )
        }
    }
}

@Composable
private fun WebhookCopyRow(onClick: () -> Unit) {
    val colors = IndexTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(LABEL_WIDTH), contentAlignment = Alignment.CenterEnd) {
            Text(
                stringResource(Res.string.settings_gesture_also),
                fontSize = 11.sp,
                color = colors.outline,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(2.dp)
                .dashedLine(colors.outlineVariant)
        )
        Row(
            modifier = Modifier
                .width(TILE_WIDTH)
                .clip(TILE_SHAPE)
                .dashedBorder(colors.outline, 10.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Default.Webhook,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                stringResource(Res.string.settings_gesture_send_to_webhook),
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GestureDestinationSheet(
    gesture: RingGesture,
    current: GestureDestination,
    default: GestureDestination?,
    inherited: Boolean,
    agentDestinations: List<DestinationItem>?,
    command: String,
    onSetCommand: (String) -> Unit,
    webhookUrl: String?,
    webhookCopyOn: Boolean,
    onSelect: (GestureDestination?) -> Unit,
    onConnectAgentPlugin: (IntegrationProvider) -> Unit,
    onInstallAgentPlugin: (StorePlugin) -> Unit,
    onConfigureAgentPlugin: (IntegrationProvider) -> Unit,
    onOpenWebhookSettings: () -> Unit,
    onSetWebhookCopy: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IndexTheme.colors
    var commandDraft by remember(command) { mutableStateOf(command) }
    val commitCommand = { if (commandDraft != command) onSetCommand(commandDraft) }
    ModalBottomSheet(
        onDismissRequest = {
            commitCommand()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.sheetSurface,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GestureGlyph(
                gesture = gesture,
                color = if (gesture.kind == GestureKind.Recording) colors.primary
                else colors.onSurface,
            )
            Text(
                stringResource(gesture.gestureLabelRes),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val agentTitles = agentDestinations.agentTitles()
            val missingAgent = missingAgentRoute(current, agentDestinations)
            if (default != null) {
                SheetChoiceRow(
                    icon = default.icon,
                    title = stringResource(Res.string.settings_button_mode_use_default),
                    subtitle = default.localizedTileLabel(agentTitles),
                    selected = inherited,
                    onClick = {
                        commitCommand()
                        onSelect(null)
                    },
                )
            }
            destinationsFor(gesture.kind).forEach { option ->
                SheetChoiceRow(
                    icon = option.icon,
                    title = option.optionLabel(agentTitles),
                    subtitle = option.optionSub?.let { stringResource(it) },
                    selected = !inherited && option == current,
                    onClick = {
                        commitCommand()
                        onSelect(option)
                    },
                )
                val showOtherAgents = agentDestinations == null || agentDestinations.isNotEmpty() || missingAgent != null
                if (option == GestureDestination.LocalAgent && showOtherAgents) {
                    OtherAgentsGroup(
                        agents = agentDestinations,
                        missing = missingAgent,
                        current = current.takeUnless { inherited },
                        agentTitles = agentTitles,
                        onSelect = {
                            commitCommand()
                            onSelect(it)
                        },
                        onConnect = onConnectAgentPlugin,
                        onInstall = onInstallAgentPlugin,
                        onConfigure = onConfigureAgentPlugin,
                    )
                }
            }
            if (current == GestureDestination.AgentCommand) {
                OutlinedTextField(
                    value = commandDraft,
                    onValueChange = { commandDraft = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.settings_gesture_command)) },
                    placeholder = { Text(stringResource(Res.string.settings_gesture_command_placeholder)) },
                    supportingText = {
                        Text(stringResource(Res.string.settings_gesture_command_help))
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            if (gesture.kind == GestureKind.Recording &&
                current != GestureDestination.WebhookOnly &&
                current != GestureDestination.Nothing
            ) {
                HorizontalDivider(
                    color = colors.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
                WebhookSheetRow(
                    icon = Icons.Default.Webhook,
                    title = stringResource(Res.string.settings_gesture_also_send_to_webhook),
                    webhookUrl = webhookUrl,
                    onClick = onOpenWebhookSettings,
                ) {
                    Switch(checked = webhookCopyOn, onCheckedChange = onSetWebhookCopy)
                }
            }
            if (current == GestureDestination.Webhook ||
                (gesture.kind == GestureKind.Recording &&
                    (current == GestureDestination.WebhookOnly || webhookCopyOn))
            ) {
                WebhookSheetRow(
                    icon = Icons.Default.SettingsEthernet,
                    title = stringResource(Res.string.settings_gesture_webhook_settings),
                    webhookUrl = webhookUrl,
                    onClick = onOpenWebhookSettings,
                ) {
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** Agent plugins folded into one row: installed ones, then the store's, each a tap away from connecting. */
@Composable
private fun OtherAgentsGroup(
    agents: List<DestinationItem>?,
    missing: GestureDestination.AgentPlugin?,
    current: GestureDestination?,
    agentTitles: Map<String, String>?,
    onSelect: (GestureDestination) -> Unit,
    onConnect: (IntegrationProvider) -> Unit,
    onInstall: (StorePlugin) -> Unit,
    onConfigure: (IntegrationProvider) -> Unit,
) {
    val colors = IndexTheme.colors
    val routed = current as? GestureDestination.AgentPlugin
    var expanded by remember { mutableStateOf(routed != null) }
    val chevron by animateFloatAsState(if (expanded) 180f else 0f)
    SheetChoiceRow(
        icon = Icons.AutoMirrored.Filled.Send,
        title = stringResource(Res.string.settings_gesture_other_agents),
        subtitle = when {
            agents == null -> stringResource(UtilRes.string.loading)
            routed != null -> routed.localizedTileLabel(agentTitles)
            else -> stringResource(Res.string.settings_gesture_other_agents_subtitle)
        },
        selected = routed != null && !expanded,
        onClick = { expanded = !expanded },
        trailing = {
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp).rotate(chevron),
            )
        },
    )
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Column {
            agents.orEmpty().forEach { item ->
                val installed = item as? DestinationItem.Installed
                val configurable = item.isConfigurable()
                val connect = {
                    when (item) {
                        is DestinationItem.Installed -> onConnect(item.provider)
                        is DestinationItem.InStore -> onInstall(item.plugin)
                    }
                }
                OtherAgentChoiceRow(
                    title = item.title,
                    subtitle = item.rowSubtitle(configurable)?.let { stringResource(it) },
                    selected = installed != null && installed.route == current,
                    onClick = {
                        if (installed != null && installed.connected) onSelect(installed.route) else connect()
                    },
                    onConnect = connect.takeUnless { item.isConnected },
                    onLongClick = installed?.takeIf { configurable }?.let { { onConfigure(it.provider) } },
                )
            }
            missing?.let {
                OtherAgentChoiceRow(
                    title = it.localizedTileLabel(agentTitles),
                    subtitle = stringResource(Res.string.settings_gesture_no_longer_installed),
                    selected = it == current,
                    onClick = {},
                    onConnect = null,
                )
            }
        }
    }
}

@Composable
private fun OtherAgentChoiceRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
    onConnect: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null,
) {
    SheetChoiceRow(
        icon = Icons.Default.Power,
        title = title,
        subtitle = subtitle,
        selected = selected,
        onClick = onClick,
        onLongClick = onLongClick,
        trailing = if (onConnect == null) null else {
            { TextButton(onClick = onConnect) { Text(stringResource(UtilRes.string.connect)) } }
        },
        modifier = Modifier.padding(start = 34.dp),
    )
}

@Composable
private fun SheetChoiceRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = IndexTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.redSurface else Color.Transparent)
            .semantics { this.selected = selected }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) colors.primary
            else colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = colors.onSurface)
            subtitle?.let {
                Text(it, fontSize = 12.sp, color = colors.onSurfaceVariant)
            }
        }
        trailing?.invoke()
        if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun WebhookSheetRow(
    icon: ImageVector,
    title: String,
    webhookUrl: String?,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val colors = IndexTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = colors.onSurface)
            Text(
                webhookUrl?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.settings_gesture_webhook_not_configured),
                fontSize = 12.sp,
                color = if (webhookUrl.isNullOrBlank()) colors.primary
                else colors.onSurfaceVariant,
            )
        }
        trailing()
    }
}

private fun dashes(density: androidx.compose.ui.unit.Density) = with(density) {
    PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
}

private fun Modifier.dashedLine(color: Color) = drawBehind {
    drawLine(
        color = color,
        start = Offset(0f, size.height / 2f),
        end = Offset(size.width, size.height / 2f),
        strokeWidth = 2.dp.toPx(),
        pathEffect = dashes(this),
    )
}

private fun Modifier.dashedBorder(color: Color, radius: Dp) = drawBehind {
    drawRoundRect(
        color = color,
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(width = 1.dp.toPx(), pathEffect = dashes(this)),
    )
}
