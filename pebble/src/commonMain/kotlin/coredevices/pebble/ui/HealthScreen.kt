package coredevices.pebble.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Pool
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coredevices.util.formatTimeOfDay
import coredevices.util.isLocale24HourFormat
import io.rebble.libpebblecommon.health.HealthTimeRange
import io.rebble.libpebblecommon.health.OverlayType
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.health_settings
import coreapp.pebble.generated.resources.health_range_day
import coreapp.pebble.generated.resources.health_range_week
import coreapp.pebble.generated.resources.health_range_month
import coreapp.pebble.generated.resources.health_previous
import coreapp.pebble.generated.resources.health_typical
import coreapp.pebble.generated.resources.health_today
import coreapp.pebble.generated.resources.health_average
import coreapp.pebble.generated.resources.health_spo2
import coreapp.pebble.generated.resources.health_spo2_hint
import coreapp.pebble.generated.resources.health_spo2_latest
import coreapp.pebble.generated.resources.health_spo2_none
import coreapp.pebble.generated.resources.health_spo2_off
import coreapp.pebble.generated.resources.health_spo2_range
import coreapp.pebble.generated.resources.health_total
import coreapp.pebble.generated.resources.health_at_time
import coreapp.pebble.generated.resources.health_daily_avg_at
import coreapp.pebble.generated.resources.health_steps
import coreapp.pebble.generated.resources.health_loading
import coreapp.pebble.generated.resources.health_no_activity
import coreapp.pebble.generated.resources.health_no_activity_hint
import coreapp.pebble.generated.resources.health_distance
import coreapp.pebble.generated.resources.health_calories
import coreapp.pebble.generated.resources.health_active
import coreapp.pebble.generated.resources.health_avg_distance
import coreapp.pebble.generated.resources.health_avg_calories
import coreapp.pebble.generated.resources.health_avg_active
import coreapp.pebble.generated.resources.health_sleep
import coreapp.pebble.generated.resources.health_deep_sleep
import coreapp.pebble.generated.resources.health_no_sleep
import coreapp.pebble.generated.resources.health_no_sleep_hint
import coreapp.pebble.generated.resources.health_avg_deep
import coreapp.pebble.generated.resources.health_avg_fall_asleep
import coreapp.pebble.generated.resources.health_avg_wake_up
import coreapp.pebble.generated.resources.health_minutes_short
import coreapp.pebble.generated.resources.health_bpm_at
import coreapp.pebble.generated.resources.health_no_data_at
import coreapp.pebble.generated.resources.health_latest_bpm
import coreapp.pebble.generated.resources.health_avg_bpm
import coreapp.pebble.generated.resources.health_resting_at
import coreapp.pebble.generated.resources.health_resting
import coreapp.pebble.generated.resources.health_heart_rate
import coreapp.pebble.generated.resources.health_no_heart_rate
import coreapp.pebble.generated.resources.health_no_heart_rate_hint
import coreapp.pebble.generated.resources.health_no_data_hint
import coreapp.pebble.generated.resources.health_workout_strokes
import coreapp.pebble.generated.resources.health_workouts
import coreapp.pebble.generated.resources.health_workout_duration
import coreapp.pebble.generated.resources.health_kcal
import coreapp.pebble.generated.resources.health_show_all
import coreapp.pebble.generated.resources.health_show_less
import coreapp.pebble.generated.resources.health_workout_walk
import coreapp.pebble.generated.resources.health_workout_run
import coreapp.pebble.generated.resources.health_workout_open
import coreapp.pebble.generated.resources.health_workout_cycling
import coreapp.pebble.generated.resources.health_workout_strength
import coreapp.pebble.generated.resources.health_workout_swimming
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.next
import coreapp.pebble.generated.resources.health
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString

@Composable
fun HealthScreen(topBarParams: TopBarParams, nav: NavBarNav) {
    val vm = koinViewModel<HealthViewModel>()
    val act by vm.activity.collectAsState()
    val slp by vm.sleep.collectAsState()
    val hr by vm.heartRate.collectAsState()
    val workouts by vm.workouts.collectAsState()
    val dl by vm.dateLabel.collectAsState()
    val imperial by vm.imperialUnits.collectAsState()
    val hasSpO2Watch by vm.hasSpO2Watch.collectAsState()
    val spo2Enabled by vm.spo2Enabled.collectAsState()
    val hasHrmWatch by vm.hasHrmWatch.collectAsState()

    LaunchedEffect(Unit) {
        topBarParams.title(getString(Res.string.health))
        topBarParams.actions {}
        topBarParams.searchAvailable(null)
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)
    ) {
        TimeRangeSelector(vm.selectedTimeRange, vm::onTimeRangeChanged)
        DateNavigator(dl, vm.dateOffset, vm::navigateBack, vm::navigateForward)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActivityCard(act, vm.selectedTimeRange, imperial)
            if (workouts.isNotEmpty()) WorkoutsCard(workouts)
            SleepCard(slp, vm.selectedTimeRange)
            if (hasHrmWatch) HeartRateCard(hr, vm.selectedTimeRange)
            vm.oxygen?.let { state ->
                if (state.summary != null || (hasSpO2Watch && spo2Enabled)) OxygenCard(state, spo2Enabled)
            }
            TextButton(
                onClick = {
                    nav.navigateTo(
                        PebbleNavBarRoutes.WatchSettingsCategoryRoute(
                            section = "Health",
                            topLevelType = "Phone"
                        )
                    )
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Icon(Icons.Default.Settings, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(Res.string.health_settings))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun TimeRangeSelector(sel: HealthTimeRange, onSel: (HealthTimeRange) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        HealthTimeRange.entries.forEachIndexed { i, r ->
            SegmentedButton(sel == r, { onSel(r) }, SegmentedButtonDefaults.itemShape(i, HealthTimeRange.entries.size),
                label = { Text(when (r) { HealthTimeRange.Daily -> stringResource(Res.string.health_range_day); HealthTimeRange.Weekly -> stringResource(Res.string.health_range_week); HealthTimeRange.Monthly -> stringResource(Res.string.health_range_month) }) })
        }
    }
}

@Composable
private fun DateNavigator(label: String, offset: Int, onBack: () -> Unit, onFwd: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(Res.string.health_previous)) }
        Text(label, style = MaterialTheme.typography.titleSmall)
        IconButton(onClick = onFwd, enabled = offset < 0) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(UtilRes.string.next),
                tint = if (offset < 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f))
        }
    }
}

@Composable
private fun HealthCard(bg: Color, content: @Composable () -> Unit) {
    Surface(shape = CardShape, color = bg, shadowElevation = 2.dp) { Column { content() } }
}

@Composable
private fun CardHeader(color: Color, cardName: String, label: String, subtitle: String, mainValue: String, secondLabel: String? = null, secondValue: String? = null, typicalValue: String? = null) {
    Column(Modifier.fillMaxWidth().background(color).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(cardName, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (label.isNotEmpty()) {
            Text(label.uppercase(), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.sp)
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
            Column {
                Text(mainValue, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (typicalValue != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(Res.string.health_typical, typicalValue),
                        color = TypicalBadgeColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(TypicalBadgeColor.copy(alpha = 0.2f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (secondLabel != null && secondValue != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(secondLabel.uppercase(), color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall)
                    Text(secondValue, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(subtitle, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ActivityCard(st: ActivityUiState, range: HealthTimeRange, imperial: Boolean) {
    val scrub = rememberScrubState()
    val idx = scrub.scrubIndex
    val sv = if (idx != null && idx < st.barValues.size) st.barValues[idx] else null
    val sl = if (idx != null && idx < st.barLabels.size) st.barLabels[idx] else null

    val headerLabel = when (range) {
        HealthTimeRange.Daily -> stringResource(Res.string.health_today)
        HealthTimeRange.Weekly -> stringResource(Res.string.health_average)
        HealthTimeRange.Monthly -> stringResource(Res.string.health_average)
    }
    val headerVal = when {
        sv != null && range == HealthTimeRange.Monthly -> "${sv / 7}"
        sv != null && range == HealthTimeRange.Daily -> "$sv"
        sv != null -> "$sv"
        range == HealthTimeRange.Daily -> "${st.totalSteps}"
        else -> "${st.averageSteps}"
    }
    val headerSub = when {
        sl != null && range == HealthTimeRange.Daily -> stringResource(Res.string.health_at_time, sl)
        sl != null && range == HealthTimeRange.Monthly -> stringResource(Res.string.health_daily_avg_at, sl)
        sl != null -> sl
        else -> ""
    }
    val typicalStr = when {
        range == HealthTimeRange.Daily && st.typicalTotal > 0 -> formatSteps(st.typicalTotal)
        range != HealthTimeRange.Daily && st.averageSteps > 0 -> formatSteps(st.averageSteps)
        else -> null
    }

    // Check if scrub is over an activity session
    val sessionInfo = if (idx != null) st.activitySessions.firstOrNull { idx in it.startIndex..it.endIndex } else null

    HealthCard(ActivityBgColor) {
        CardHeader(
            color = ActivityHeaderColor,
            cardName = stringResource(Res.string.health_steps),
            label = headerLabel,
            subtitle = headerSub,
            mainValue = if (sessionInfo != null) stringResource(Res.string.health_workout_duration, workoutName(sessionInfo.type), sessionInfo.durationMinutes) else headerVal,
            typicalValue = typicalStr,
        )
        if (st.isLoading) { ChartPlaceholder(stringResource(Res.string.health_loading), "") }
        else if (st.barValues.all { it == 0L }) { ChartPlaceholder(stringResource(Res.string.health_no_activity), stringResource(Res.string.health_no_activity_hint)) }
        else {
            val tm = rememberTextMeasurer()
            if (range == HealthTimeRange.Daily) {
                AreaChart(st.barValues, st.barLabels, st.typicalSteps, scrub, tm, st.activitySessions)
            } else {
                val avgLine = when (range) {
                    HealthTimeRange.Weekly -> st.averageSteps
                    HealthTimeRange.Monthly -> {
                        val nonZero = st.barValues.filter { it > 0 }
                        if (nonZero.isNotEmpty()) nonZero.average().toLong() else 0L
                    }
                    else -> 0
                }
                BarChart(st.barValues, st.barLabels, ActivityBarColor, scrub, tm, averageLine = avgLine)
            }
            val daily = range == HealthTimeRange.Daily
            StatsRow(ActivityBgColor,
                stringResource(if (daily) Res.string.health_distance else Res.string.health_avg_distance) to formatDistance(st.totalDistanceM, imperial),
                stringResource(if (daily) Res.string.health_calories else Res.string.health_avg_calories) to "${st.totalCaloriesKcal}",
                stringResource(if (daily) Res.string.health_active else Res.string.health_avg_active) to "${st.totalActiveMinutes / 60}:${(st.totalActiveMinutes % 60).toString().padStart(2, '0')}",
            )
        }
    }
}

private const val COLLAPSED_WORKOUTS = 5

@Composable
private fun WorkoutsCard(workouts: List<WorkoutUi>) {
    var expanded by remember { mutableStateOf(false) }
    HealthCard(WorkoutBgColor) {
        CardHeader(
            color = WorkoutHeaderColor,
            cardName = stringResource(Res.string.health_workouts),
            label = stringResource(Res.string.health_total),
            subtitle = "",
            mainValue = formatHours(workouts.sumOf { it.durationMinutes } / 60f),
            secondLabel = stringResource(Res.string.health_calories),
            secondValue = "${workouts.sumOf { it.activeKcal }}",
        )
        val shown = if (expanded) workouts else workouts.take(COLLAPSED_WORKOUTS)
        shown.forEach { WorkoutRow(it) }
        if (workouts.size > COLLAPSED_WORKOUTS) {
            TextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
                Text(stringResource(if (expanded) Res.string.health_show_less else Res.string.health_show_all), color = Color.White)
            }
        }
    }
}

@Composable
private fun WorkoutRow(workout: WorkoutUi) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Icon(workoutIcon(workout.type), null, tint = Color.White)
        Column(Modifier.weight(1f)) {
            Text(workoutName(workout.type), color = Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            val details = if (workout.strokes > 0) {
                pluralStringResource(Res.plurals.health_workout_strokes, workout.strokes, workout.startLabel, workout.strokes)
            } else {
                workout.startLabel
            }
            Text(details, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(formatHours(workout.durationMinutes / 60f), color = Color.White, style = MaterialTheme.typography.bodyLarge)
            if (workout.activeKcal > 0) {
                Text(stringResource(Res.string.health_kcal, workout.activeKcal), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun workoutIcon(type: OverlayType): ImageVector = when (type) {
    OverlayType.Walk -> Icons.AutoMirrored.Filled.DirectionsWalk
    OverlayType.Run -> Icons.AutoMirrored.Filled.DirectionsRun
    OverlayType.Cycling -> Icons.AutoMirrored.Filled.DirectionsBike
    OverlayType.Strength -> Icons.Default.FitnessCenter
    OverlayType.Swimming -> Icons.Default.Pool
    else -> Icons.Default.MonitorHeart
}

@Composable
private fun workoutName(type: OverlayType): String = stringResource(
    when (type) {
        OverlayType.Walk -> Res.string.health_workout_walk
        OverlayType.Run -> Res.string.health_workout_run
        OverlayType.Cycling -> Res.string.health_workout_cycling
        OverlayType.Strength -> Res.string.health_workout_strength
        OverlayType.Swimming -> Res.string.health_workout_swimming
        else -> Res.string.health_workout_open
    }
)

@Composable
private fun SleepCard(st: SleepUiState, range: HealthTimeRange) {
    val scrub = rememberScrubState()
    val idx = scrub.scrubIndex
    val scrubEntry = if (idx != null && range != HealthTimeRange.Daily && idx < st.stackedData.size) st.stackedData[idx] else null
    val dh = scrubEntry?.totalHours ?: st.totalSleepHours
    val dd = scrubEntry?.deepHours ?: st.deepSleepHours

    val sleepLabel = when (range) {
        HealthTimeRange.Daily -> stringResource(Res.string.health_total)
        else -> stringResource(Res.string.health_average)
    }
    val sub = scrubEntry?.label ?: ""
    val typicalStr = if (st.typicalSleepHours > 0f) formatHours(st.typicalSleepHours) else null

    HealthCard(SleepBgColor) {
        CardHeader(
            color = SleepHeaderColor,
            cardName = stringResource(Res.string.health_sleep),
            label = sleepLabel,
            subtitle = sub,
            mainValue = formatHours(dh),
            secondLabel = stringResource(Res.string.health_deep_sleep),
            secondValue = formatHours(dd),
            typicalValue = typicalStr,
        )
        if (st.isLoading) { ChartPlaceholder(stringResource(Res.string.health_loading), "") }
        else if (st.totalSleepHours == 0f) { ChartPlaceholder(stringResource(Res.string.health_no_sleep), stringResource(Res.string.health_no_sleep_hint)) }
        else {
            when (range) {
                HealthTimeRange.Daily -> DailySleepTimeline(st.segments, st.totalSleepHours, st.deepSleepHours)
                else -> { val tm = rememberTextMeasurer(); StackedBarChart(st.stackedData, scrub, tm, typicalLine = st.typicalSleepHours) }
            }
            SleepStatsRow(st)
        }
    }
}

@Composable
private fun SleepStatsRow(st: SleepUiState) {
    Row(Modifier.fillMaxWidth().background(SleepBgColor).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.SpaceEvenly) {
        StatItem(stringResource(Res.string.health_avg_deep), stringResource(Res.string.health_minutes_short, st.avgDeepSleepMins))
        if (st.avgFallAsleep.isNotEmpty()) StatItem(stringResource(Res.string.health_avg_fall_asleep), st.avgFallAsleep)
        if (st.avgWakeUp.isNotEmpty()) StatItem(stringResource(Res.string.health_avg_wake_up), st.avgWakeUp)
    }
}

@Composable
private fun HeartRateCard(st: HeartRateUiState, range: HealthTimeRange) {
    val scrub = rememberScrubState()
    val rhrScrub = rememberScrubState()
    val idx = scrub.scrubIndex
    val minPerBucket = if (st.hrSamples.isNotEmpty()) 1440 / st.hrSamples.size else 60
    // The chart draws a smoothed line straight through null buckets, so the user can scrub onto
    // visible curve that maps to a null sample. Snap to the nearest non-null within ~1 hour.
    val sv = if (idx != null && idx < st.hrSamples.size) {
        val maxDist = (60 / minPerBucket).coerceAtLeast(1)
        var found: Double? = null
        for (d in 0..maxDist) {
            found = st.hrSamples.getOrNull(idx - d) ?: st.hrSamples.getOrNull(idx + d)
            if (found != null) break
        }
        found?.roundToInt()
    } else null
    val is24Hour = remember { isLocale24HourFormat() }
    val tStr = if (idx != null) { val m = idx * minPerBucket; formatTimeOfDay(m / 60, m % 60, is24Hour) } else ""

    val hv = when { sv != null -> "$sv"; st.latestHR != null -> "${st.latestHR}"; st.averageHR != null -> "${st.averageHR}"; else -> "--" }
    val hs = when {
        sv != null && idx != null -> stringResource(Res.string.health_bpm_at, tStr)
        idx != null -> stringResource(Res.string.health_no_data_at, tStr)
        st.latestHR != null -> stringResource(Res.string.health_latest_bpm)
        else -> stringResource(Res.string.health_avg_bpm)
    }

    val rhrIdx = rhrScrub.scrubIndex
        ?.takeIf { range == HealthTimeRange.Weekly && it < st.restingHRSeries.size }
    val rhrValue = if (rhrIdx != null) st.restingHRSeries[rhrIdx] else st.restingHR
    val rhrLabel = when {
        rhrIdx != null && rhrIdx < st.restingHRLabels.size -> stringResource(Res.string.health_resting_at, st.restingHRLabels[rhrIdx])
        rhrValue != null -> stringResource(Res.string.health_resting)
        else -> null
    }
    val rhrDisplayValue = when {
        rhrValue != null -> "$rhrValue"
        rhrIdx != null -> "--"
        else -> null
    }

    HealthCard(HRBgColor) {
        CardHeader(
            color = HRHeaderColor,
            cardName = stringResource(Res.string.health_heart_rate),
            label = "",
            subtitle = hs,
            mainValue = hv,
            secondLabel = rhrLabel,
            secondValue = rhrDisplayValue,
        )
        if (st.isLoading) { ChartPlaceholder(stringResource(Res.string.health_loading), "") }
        else if (st.averageHR == null) { ChartPlaceholder(stringResource(Res.string.health_no_heart_rate), stringResource(Res.string.health_no_heart_rate_hint)) }
        else {
            if (range == HealthTimeRange.Daily && st.hrSamples.any { it != null }) {
                val tm = rememberTextMeasurer(); HRLineChart(st.hrSamples, scrub, tm)
            }
            if (range == HealthTimeRange.Weekly && st.restingHRSeries.any { it != null }) {
                val tm = rememberTextMeasurer()
                DayScrubStrip(st.restingHRLabels, rhrScrub, tm)
            }
            if (st.zoneMinutes.isNotEmpty()) HRZoneBar(st.zoneMinutes)
        }
    }
}

@Composable
private fun OxygenCard(state: OxygenState, enabled: Boolean) {
    val scrub = rememberScrubState()
    val index = scrub.scrubIndex?.takeIf { it in state.buckets.indices }
    val selected = if (index == null) state.summary else state.buckets.getOrNull(index)
    val title = stringResource(Res.string.health_spo2)
    val header = Color(0xFF006C78)
    HealthCard(Color(0xFF005563)) {
        if (state.summary == null) {
            ChartPlaceholder(
                title,
                stringResource(Res.string.health_spo2_none) + "\n" + stringResource(Res.string.health_spo2_hint),
            )
            return@HealthCard
        }
        CardHeader(
            color = header,
            cardName = if (enabled) title else stringResource(Res.string.health_spo2_off),
            label = listOfNotNull(stringResource(Res.string.health_average), index?.let { state.labels[it] }).joinToString(" · "),
            mainValue = selected?.let { "${it.average}%" } ?: "—",
            secondLabel = stringResource(Res.string.health_spo2_range),
            secondValue = selected?.let { if (it.low == it.high) "${it.low}%" else "${it.low}–${it.high}%" } ?: "—",
            subtitle = if (selected == null) stringResource(Res.string.health_spo2_none) else
                stringResource(Res.string.health_spo2_latest, "${selected.latest}%", selected.latestTime),
        )
        OxygenChart(state, scrub)
    }
}

@Composable
private fun ChartPlaceholder(title: String, subtitle: String = stringResource(Res.string.health_no_data_hint)) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color.White, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun LegendDot(c: Color, t: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.size(8.dp)) { drawRect(c) }
        Text(t, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
private fun StatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Color.White, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
    }
}

@Composable
private fun StatsRow(bg: Color, vararg stats: Pair<String, String>) {
    Row(Modifier.fillMaxWidth().background(bg).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.SpaceEvenly) {
        for ((l, v) in stats) StatItem(l, v)
    }
}

private fun formatDistance(m: Long, imperial: Boolean): String {
    return if (imperial) {
        val mi = m * 0.000621371; if (mi >= 1) "${(mi * 10).roundToInt() / 10.0} mi" else "${(m * 3.28084).roundToInt()} ft"
    } else { if (m >= 1000) "${(m / 100).toInt() / 10.0} km" else "$m m" }
}

internal fun formatHours(h: Float): String { val total = (h * 60).roundToInt(); return "${total / 60}h ${total % 60}m" }
private fun formatSteps(s: Long): String = if (s >= 1000) "${s / 1000}k" else "$s"
internal fun kotlinx.datetime.DayOfWeek.shortName(): String = name.take(3).lowercase().replaceFirstChar { it.uppercase() }
internal fun kotlinx.datetime.Month.shortName(): String = name.take(3).lowercase().replaceFirstChar { it.uppercase() }
internal fun kotlinx.datetime.Month.fullName(): String = name.lowercase().replaceFirstChar { it.uppercase() }

internal fun formatDayLabel(target: LocalDate, today: LocalDate): String {
    val diff = (today.toEpochDays() - target.toEpochDays()).toInt()
    if (diff == 0) return "Today"
    if (diff == 1) return "Yesterday"
    val day = "${target.day}${ordinalSuffix(target.day)}"
    return if (target.month == today.month && target.year == today.year) {
        "${target.dayOfWeek.shortName()} $day"
    } else {
        "${target.dayOfWeek.shortName()} $day ${target.month.shortName()}"
    }
}

internal fun ordinalSuffix(day: Int): String = when {
    day in 11..13 -> "th"
    day % 10 == 1 -> "st"
    day % 10 == 2 -> "nd"
    day % 10 == 3 -> "rd"
    else -> "th"
}
