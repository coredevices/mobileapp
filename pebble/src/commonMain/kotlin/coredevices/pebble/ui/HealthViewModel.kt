package coredevices.pebble.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coredevices.util.formatHourOfDay
import coredevices.util.formatTimeOfDay
import coredevices.util.isLocale24HourFormat
import io.rebble.libpebblecommon.connection.KnownPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.database.dao.DailyMovementAggregate
import io.rebble.libpebblecommon.database.dao.SpO2Reading
import io.rebble.libpebblecommon.database.entity.OverlayDataEntity
import io.rebble.libpebblecommon.database.entity.supportsSpO2
import io.rebble.libpebblecommon.health.HealthTimeRange
import io.rebble.libpebblecommon.health.OverlayType
import io.rebble.libpebblecommon.metadata.supportsHrm

import io.rebble.libpebblecommon.services.DailySleep
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Instant

data class ActivityUiState(
    val totalSteps: Long = 0,
    val averageSteps: Long = 0,
    val totalCaloriesKcal: Long = 0,
    val totalDistanceM: Long = 0,
    val totalActiveMinutes: Long = 0,
    val barValues: List<Long> = emptyList(),
    val barLabels: List<String> = emptyList(),
    val typicalSteps: List<Long> = emptyList(),
    val typicalTotal: Long = 0,
    val activitySessions: List<ActivitySessionUi> = emptyList(),
    val isLoading: Boolean = true,
)

data class ActivitySessionUi(
    val startIndex: Int,
    val endIndex: Int,
    val type: OverlayType,
    val durationMinutes: Long,
)

data class WorkoutUi(
    val type: OverlayType,
    val startLabel: String,
    val durationMinutes: Long,
    val activeKcal: Int,
    val strokes: Int,
)

data class StackedSleepEntry(
    val label: String,
    val totalHours: Float,
    val deepHours: Float,
)

data class SleepUiState(
    val segments: List<SleepSegmentUi> = emptyList(),
    val stackedData: List<StackedSleepEntry> = emptyList(),
    val totalSleepHours: Float = 0f,
    val deepSleepHours: Float = 0f,
    val avgDeepSleepMins: Long = 0,
    val avgFallAsleep: String = "",
    val avgWakeUp: String = "",
    val typicalSleepHours: Float = 0f,
    val isLoading: Boolean = true,
)

data class SleepSegmentUi(
    val startFraction: Float,
    val widthFraction: Float,
    val isDeep: Boolean,
)

data class HeartRateUiState(
    val averageHR: Int? = null,
    val latestHR: Int? = null,
    val restingHR: Int? = null,
    /** Per-day resting HR for the displayed range. Empty in daily/monthly views. */
    val restingHRSeries: List<Int?> = emptyList(),
    /** X-axis labels for [restingHRSeries]. Same size as the series. */
    val restingHRLabels: List<String> = emptyList(),
    val hrSamples: List<Double?> = emptyList(),
    val zoneMinutes: Map<Int, Long> = emptyMap(),
    val isLoading: Boolean = true,
)

class HealthViewModel(
    private val libPebble: LibPebble,
) : ViewModel() {
    var selectedTimeRange by mutableStateOf(HealthTimeRange.Daily)
    var dateOffset by mutableStateOf(0)

    val imperialUnits = libPebble.healthSettings
        .map { it.imperialUnits }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val hasHrmWatch = libPebble.watches
        .map { devs -> devs.any { it is KnownPebbleDevice && it.color?.supportsHrm() == true } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val hasSpO2Watch = libPebble.watches
        .map { devices -> devices.any { it is KnownPebbleDevice && it.supportsSpO2() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val spo2Enabled = libPebble.healthSettings
        .map { it.trackingEnabled && it.spo2Monitoring }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    internal var oxygen by mutableStateOf<OxygenState?>(null)
        private set

    private val _activity = MutableStateFlow(ActivityUiState())
    val activity: StateFlow<ActivityUiState> = _activity.asStateFlow()
    private val _sleep = MutableStateFlow(SleepUiState())
    val sleep: StateFlow<SleepUiState> = _sleep.asStateFlow()
    private val _heartRate = MutableStateFlow(HeartRateUiState())
    val heartRate: StateFlow<HeartRateUiState> = _heartRate.asStateFlow()
    private val _workouts = MutableStateFlow(emptyList<WorkoutUi>())
    val workouts: StateFlow<List<WorkoutUi>> = _workouts.asStateFlow()
    private val _dateLabel = MutableStateFlow("")
    val dateLabel: StateFlow<String> = _dateLabel.asStateFlow()

    init {
        viewModelScope.launch {
            merge(
                snapshotFlow { selectedTimeRange to dateOffset },
                libPebble.healthDataUpdated.map { selectedTimeRange to dateOffset },
            ).collectLatest { (range, offset) ->
                loadData(range, offset)
            }
        }
    }

    fun onTimeRangeChanged(range: HealthTimeRange) {
        selectedTimeRange = range
        dateOffset = 0
    }

    fun navigateBack() { dateOffset-- }
    fun navigateForward() { if (dateOffset < 0) dateOffset++ }

    private suspend fun loadData(range: HealthTimeRange, offset: Int) = coroutineScope {
        val tz = TimeZone.currentSystemDefault()
        val today = Clock.System.now().toLocalDateTime(tz).date
        when (range) {
            HealthTimeRange.Daily -> {
                val target = today.plus(DatePeriod(days = offset))
                _dateLabel.value = formatDayLabel(target, today)
                val ds = target.atStartOfDayIn(tz).epochSeconds
                val de = target.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).epochSeconds
                launch { loadOxygen(target, target, true, tz) }
                loadDaily(ds, de, target, tz)
            }
            HealthTimeRange.Weekly -> {
                val end = today.plus(DatePeriod(days = offset * 7))
                val start = end.minus(DatePeriod(days = 6))
                _dateLabel.value = "${start.dayOfWeek.shortName()} ${start.day} ${start.month.shortName()} - ${end.dayOfWeek.shortName()} ${end.day} ${end.month.shortName()}"
                launch { loadOxygen(start, end, false, tz) }
                loadWeekly(start, end, tz)
            }
            HealthTimeRange.Monthly -> {
                val target = today.plus(DatePeriod(months = offset))
                val ms = LocalDate(target.year, target.month, 1)
                val me = if (offset == 0) today else ms.plus(DatePeriod(months = 1)).minus(DatePeriod(days = 1))
                _dateLabel.value = "${ms.month.fullName()} ${ms.year}"
                launch { loadOxygen(ms, me, false, tz) }
                loadMonthly(ms, me, tz)
            }
        }
    }

    private suspend fun loadOxygen(start: LocalDate, end: LocalDate, hourly: Boolean, tz: TimeZone) {
        val readings = libPebble.getSpO2Readings(
            start.atStartOfDayIn(tz).epochSeconds,
            end.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).epochSeconds,
        )
        oxygen = oxygenState(readings, start, end, hourly, tz, isLocale24HourFormat())
    }

    private suspend fun loadDaily(dayStart: Long, dayEnd: Long, targetDate: LocalDate, tz: TimeZone) = coroutineScope {
        val healthDataD = async { libPebble.getHealthDataForRange(dayStart, dayEnd) }
        val aggregatesD = async { libPebble.getTotalHealthData(dayStart, dayEnd) }
        val sleepSessionD = async { libPebble.getDailySleepSession(dayStart) }
        val typicalStepsD = async { libPebble.getTypicalSteps(targetDate.dayOfWeek.ordinal) }
        val sessionsD = async { libPebble.getActivitySessions(dayStart, dayEnd) }
        val typicalSleepD = async { libPebble.getTypicalSleepSeconds() }
        val avgHRD = async { libPebble.getAverageHeartRate(dayStart, dayEnd) }
        val zonesD = async { libPebble.getHRZoneMinutes(dayStart, dayEnd) }
        val latestHRD = async { libPebble.getLatestHeartRateReading() }
        val restingHRD = async { libPebble.getRestingHeartRate(dayStart) }

        val healthData = healthDataD.await()
        val aggregates = aggregatesD.await()
        val sleepSession = sleepSessionD.await()
        val typicalSteps = typicalStepsD.await()
        val sessions = sessionsD.await()

        val hourlySteps = LongArray(24)
        val hrBuckets = Array<MutableList<Int>>(288) { mutableListOf() } // 5-minute resolution
        for (entry in healthData) {
            val hour = ((entry.timestamp - dayStart) / 3600).toInt().coerceIn(0, 23)
            hourlySteps[hour] += entry.steps
            if (entry.heartRate > 0) {
                val bucket = ((entry.timestamp - dayStart) / 300).toInt().coerceIn(0, 287)
                hrBuckets[bucket].add(entry.heartRate)
            }
        }

        val sessionUis = sessions.map { ov ->
            val sH = ((ov.startTime - dayStart).toFloat() / 3600).toInt().coerceIn(0, 23)
            val eH = ((ov.startTime + ov.duration - dayStart).toFloat() / 3600).toInt().coerceIn(0, 23)
            val type = OverlayType.fromValue(ov.type) ?: OverlayType.Walk
            ActivitySessionUi(sH, eH, type, ov.duration / 60)
        }

        _workouts.value = buildWorkouts(sessions, tz, showDate = false)

        _activity.value = ActivityUiState(
            totalSteps = aggregates?.steps ?: 0,
            totalCaloriesKcal = (aggregates?.activeGramCalories ?: 0) / 1000,
            totalDistanceM = (aggregates?.distanceCm ?: 0) / 100,
            totalActiveMinutes = aggregates?.activeMinutes ?: 0,
            barValues = hourlySteps.toList(),
            barLabels = (0..23).map { formatHourOfDay(it) },
            typicalSteps = typicalSteps,
            typicalTotal = if (typicalSteps.isNotEmpty()) typicalSteps.sum() else 0,
            activitySessions = sessionUis,
            isLoading = false,
        )

        val segments = buildDailySleepSegments(dayStart, sleepSession)
        val bedtimeStr = sleepSession?.let { formatEpochTimeOfDay(it.firstStart, tz) } ?: ""
        val wakeStr = sleepSession?.let { formatEpochTimeOfDay(it.lastEnd, tz) } ?: ""

        _sleep.value = SleepUiState(
            segments = segments,
            totalSleepHours = (sleepSession?.totalSleep ?: 0L) / 3600f,
            deepSleepHours = (sleepSession?.deepSleep ?: 0L) / 3600f,
            avgFallAsleep = bedtimeStr,
            avgWakeUp = wakeStr,
            avgDeepSleepMins = (sleepSession?.deepSleep ?: 0L) / 60,
            typicalSleepHours = typicalSleepD.await() / 3600f,
            isLoading = false,
        )

        _heartRate.value = HeartRateUiState(
            averageHR = avgHRD.await()?.roundToInt(),
            latestHR = latestHRD.await()?.bpm,
            restingHR = restingHRD.await(),
            hrSamples = hrBuckets.map { if (it.isEmpty()) null else it.average() },
            zoneMinutes = zonesD.await(),
            isLoading = false,
        )
    }

    private suspend fun loadWeekly(startDate: LocalDate, endDate: LocalDate, tz: TimeZone) {
        val startEpoch = startDate.atStartOfDayIn(tz).epochSeconds
        val endEpoch = endDate.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).epochSeconds
        val dailyAggs = libPebble.getDailyAggregates(startEpoch, endEpoch)
        val aggsByDay = dailyAggs.associateBy { it.day }

        val labels = mutableListOf<String>()
        val ordered = mutableListOf<DailyMovementAggregate?>()
        val dayStarts = mutableListOf<Long>()
        for (i in 0..6) {
            val d = startDate.plus(DatePeriod(days = i))
            labels.add("${d.dayOfWeek.shortName()} ${d.day}")
            ordered.add(aggsByDay[d.toString()])
            dayStarts.add(d.atStartOfDayIn(tz).epochSeconds)
        }
        loadAggregated(ordered, startEpoch, endEpoch, tz, labels, dayStarts, labels)
    }

    private suspend fun loadMonthly(monthStart: LocalDate, monthEnd: LocalDate, tz: TimeZone) {
        val startEpoch = monthStart.atStartOfDayIn(tz).epochSeconds
        val endEpoch = monthEnd.plus(DatePeriod(days = 1)).atStartOfDayIn(tz).epochSeconds
        val dailyAggs = libPebble.getDailyAggregates(startEpoch, endEpoch)
        val aggsByDay = dailyAggs.associateBy { it.day }

        // Split month into exactly 4 groups
        val lastDay = monthStart.plus(DatePeriod(months = 1)).minus(DatePeriod(days = 1))
        val totalDays = (lastDay.toEpochDays() - monthStart.toEpochDays() + 1).toInt()
        val baseDays = totalDays / 4
        val extraDays = totalDays % 4
        val weeks = mutableListOf<Pair<String, List<DailyMovementAggregate?>>>()
        val weekDayStarts = mutableListOf<List<Long>>()
        var cursor = monthStart
        for (w in 0 until 4) {
            val groupSize = baseDays + if (w < extraDays) 1 else 0
            val groupEnd = cursor.plus(DatePeriod(days = groupSize - 1))
            val label = "${cursor.month.shortName()} ${cursor.day} - ${groupEnd.day}"
            val weekDays = mutableListOf<DailyMovementAggregate?>()
            val dayStarts = mutableListOf<Long>()
            var d = cursor
            while (d <= groupEnd) {
                weekDays.add(aggsByDay[d.toString()])
                dayStarts.add(d.atStartOfDayIn(tz).epochSeconds)
                d = d.plus(DatePeriod(days = 1))
            }
            weeks.add(label to weekDays)
            weekDayStarts.add(dayStarts)
            cursor = groupEnd.plus(DatePeriod(days = 1))
        }

        val labels = weeks.map { it.first }
        val weeklySteps = weeks.map { (_, days) ->
            val steps = days.filterNotNull().sumOf { it.steps ?: 0L }
            steps
        }

        // For sleep we still need per-day data
        loadAggregatedMonthly(weeklySteps, labels, startEpoch, endEpoch, tz, weeks, weekDayStarts)
    }

    private suspend fun loadWorkouts(start: Long, end: Long, tz: TimeZone) {
        _workouts.value = buildWorkouts(libPebble.getActivitySessions(start, end), tz, showDate = true)
    }

    private suspend fun buildActivityState(
        barValues: List<Long>, barLabels: List<String>, daysWithData: Int, start: Long, end: Long,
    ): ActivityUiState {
        val agg = libPebble.getTotalHealthData(start, end)
        return ActivityUiState(
            totalSteps = agg?.steps ?: 0,
            averageSteps = (agg?.steps ?: 0) / daysWithData,
            totalCaloriesKcal = (agg?.activeGramCalories ?: 0) / 1000 / daysWithData,
            totalDistanceM = (agg?.distanceCm ?: 0) / 100 / daysWithData,
            totalActiveMinutes = (agg?.activeMinutes ?: 0) / daysWithData,
            barValues = barValues, barLabels = barLabels,
            isLoading = false,
        )
    }

    private suspend fun buildHeartRateState(
        start: Long,
        end: Long,
        dayStarts: List<Long> = emptyList(),
        dayLabels: List<String> = emptyList(),
    ): HeartRateUiState = coroutineScope {
        val series = if (dayStarts.isEmpty()) emptyList()
        else dayStarts.map { ds -> async { libPebble.getRestingHeartRate(ds) } }.map { it.await() }
        HeartRateUiState(
            averageHR = libPebble.getAverageHeartRate(start, end)?.roundToInt(),
            restingHR = series.lastOrNull { it != null },
            restingHRSeries = series,
            restingHRLabels = dayLabels,
            zoneMinutes = libPebble.getHRZoneMinutes(start, end),
            isLoading = false,
        )
    }

    private suspend fun buildSleepState(
        stackedData: List<StackedSleepEntry>, nights: List<DailySleep>,
        sleepEntries: List<io.rebble.libpebblecommon.database.entity.OverlayDataEntity>, tz: TimeZone,
    ): SleepUiState {
        val daysWithData = nights.size.coerceAtLeast(1)
        val totalSleep = nights.sumOf { it.totalSleep }
        val totalDeep = nights.sumOf { it.deepSleep }

        val sleepOverlays = sleepEntries.filter { OverlayType.fromValue(it.type) == OverlayType.Sleep && it.duration > 1800 }
        val avgFallAsleep = if (sleepOverlays.isNotEmpty()) {
            val secs = sleepOverlays.map { Instant.fromEpochSeconds(it.startTime).toLocalDateTime(tz).let { t -> t.hour * 3600L + t.minute * 60 } }
            formatTimeFromSeconds(averageTimeOfDay(secs))
        } else ""
        val avgWakeUp = if (sleepOverlays.isNotEmpty()) {
            val secs = sleepOverlays.map { Instant.fromEpochSeconds(it.startTime + it.duration).toLocalDateTime(tz).let { t -> t.hour * 3600L + t.minute * 60 } }
            formatTimeFromSeconds(averageTimeOfDay(secs))
        } else ""

        return SleepUiState(
            stackedData = stackedData,
            totalSleepHours = totalSleep / 3600f / daysWithData,
            deepSleepHours = totalDeep / 3600f / daysWithData,
            avgDeepSleepMins = totalDeep / 60 / daysWithData,
            avgFallAsleep = avgFallAsleep,
            avgWakeUp = avgWakeUp,
            typicalSleepHours = libPebble.getTypicalSleepSeconds() / 3600f,
            isLoading = false,
        )
    }

    private suspend fun loadAggregated(
        ordered: List<DailyMovementAggregate?>, start: Long, end: Long, tz: TimeZone,
        labels: List<String>,
        dayStarts: List<Long> = emptyList(),
        dayLabels: List<String> = emptyList(),
    ) {
        val daysWithData = ordered.count { it != null }.coerceAtLeast(1)
        _activity.value = buildActivityState(ordered.map { it?.steps ?: 0L }, labels, daysWithData, start, end)
        loadWorkouts(start, end, tz)

        val sleepEntries = libPebble.getSleepEntries(start, end)
        val nights = dayStarts.map { libPebble.getDailySleepSession(it) }
        val stackedSleep = nights.mapIndexed { i, night -> stackedSleepEntry(labels.getOrElse(i) { "$i" }, listOfNotNull(night)) }
        _sleep.value = buildSleepState(stackedSleep, nights.filterNotNull(), sleepEntries, tz)
        _heartRate.value = buildHeartRateState(start, end, dayStarts, dayLabels)
    }

    private suspend fun loadAggregatedMonthly(
        weeklySteps: List<Long>, labels: List<String>,
        start: Long, end: Long, tz: TimeZone,
        weeks: List<Pair<String, List<DailyMovementAggregate?>>>,
        weekDayStarts: List<List<Long>>,
    ) {
        val daysWithData = weeks.flatMap { it.second }.count { it != null }.coerceAtLeast(1)
        _activity.value = buildActivityState(weeklySteps, labels, daysWithData, start, end)
        loadWorkouts(start, end, tz)

        val sleepEntries = libPebble.getSleepEntries(start, end)
        val nightsByWeek = weekDayStarts.map { days -> days.mapNotNull { libPebble.getDailySleepSession(it) } }
        val stackedSleep = labels.zip(nightsByWeek, ::stackedSleepEntry)
        _sleep.value = buildSleepState(stackedSleep, nightsByWeek.flatten(), sleepEntries, tz)
        _heartRate.value = buildHeartRateState(start, end)
    }

}

internal data class OxygenSummary(
    val average: Int,
    val low: Int,
    val high: Int,
    val latest: Int,
    val latestTime: String,
)

internal data class OxygenState(
    val summary: OxygenSummary?,
    val buckets: List<OxygenSummary?>,
    val labels: List<String>,
)

internal fun oxygenState(
    readings: List<SpO2Reading>, start: LocalDate, end: LocalDate, hourly: Boolean, tz: TimeZone, is24Hour: Boolean,
): OxygenState {
    fun SpO2Reading.local() = Instant.fromEpochSeconds(timestamp).toLocalDateTime(tz)
    fun summarize(rows: List<SpO2Reading>): OxygenSummary? {
        val last = rows.lastOrNull() ?: return null
        val time = last.local()
        val clock = formatTimeOfDay(time.hour, time.minute, is24Hour)
        val values = rows.map { it.spo2Percent }
        return OxygenSummary(
            values.average().roundToInt(), values.min(), values.max(),
            last.spo2Percent, if (hourly) clock else "${time.month.shortName()} ${time.day} · $clock",
        )
    }

    val size = if (hourly) 24 else (end.toEpochDays() - start.toEpochDays()).toInt() + 1
    val groups = readings.groupBy {
        val local = it.local()
        if (hourly) local.hour else (local.date.toEpochDays() - start.toEpochDays()).toInt()
    }
    return OxygenState(
        summary = summarize(readings),
        buckets = List(size) { summarize(groups[it].orEmpty()) },
        labels = List(size) {
            if (hourly) formatHourOfDay(it, is24Hour) else {
                val day = start.plus(DatePeriod(days = it))
                "${day.month.shortName()} ${day.day}"
            }
        },
    )
}

/** Averages [nights] into one bar. */
internal fun stackedSleepEntry(label: String, nights: List<DailySleep>): StackedSleepEntry {
    val count = nights.size.coerceAtLeast(1)
    return StackedSleepEntry(
        label = label,
        totalHours = nights.sumOf { it.totalSleep } / 3600f / count,
        deepHours = nights.sumOf { it.deepSleep } / 3600f / count,
    )
}

internal fun buildWorkouts(
    sessions: List<OverlayDataEntity>,
    tz: TimeZone,
    showDate: Boolean,
    is24Hour: Boolean = isLocale24HourFormat(),
): List<WorkoutUi> =
    sessions.sortedByDescending { it.startTime }.mapNotNull { session ->
        val type = OverlayType.fromValue(session.type)?.takeIf { it.isWorkout } ?: return@mapNotNull null
        val start = Instant.fromEpochSeconds(session.startTime).toLocalDateTime(tz)
        val time = formatTimeOfDay(start.hour, start.minute, is24Hour)
        WorkoutUi(
            type = type,
            startLabel = if (showDate) "${start.date.dayOfWeek.shortName()} ${start.date.day} · $time" else time,
            durationMinutes = session.duration / 60,
            activeKcal = session.activeKiloCalories,
            // The watch logs strokes as the steps of a swim
            strokes = if (type == OverlayType.Swimming) session.steps else 0,
        )
    }

internal fun buildDailySleepSegments(dayStart: Long, dailySleep: DailySleep?): List<SleepSegmentUi> {
    if (dailySleep == null) return emptyList()
    // Chart x-axis spans 6 PM yesterday → 12 PM today; must match labels in DailySleepTimeline.
    val ws = dayStart - 6 * 3600L
    val we = dayStart + 12 * 3600L
    val wd = (we - ws).toFloat()
    if (wd <= 0) return emptyList()

    fun toSegment(start: Long, end: Long, isDeep: Boolean): SleepSegmentUi? {
        val sf = ((start - ws) / wd).coerceIn(0f, 1f)
        val ef = ((end - ws) / wd).coerceIn(0f, 1f)
        val w = ef - sf
        return if (w > 0f) SleepSegmentUi(sf, w, isDeep) else null
    }

    // Render light first, deep last — DailySleepTimeline draws segments in list order, so
    // deep ends up on top of light at the same timestamps. Awake periods (between Sleep
    // containers within a session, or between sessions) are simply uncovered space.
    val intervals = dailySleep.intervals
    return intervals.filter { !it.isDeep }.mapNotNull { toSegment(it.start, it.end, false) } +
        intervals.filter { it.isDeep }.mapNotNull { toSegment(it.start, it.end, true) }
}

private fun formatEpochTimeOfDay(epochSec: Long, tz: TimeZone): String {
    val dt = Instant.fromEpochSeconds(epochSec).toLocalDateTime(tz)
    return formatTimeOfDay(dt.hour, dt.minute)
}

internal fun averageTimeOfDay(secondsOfDay: List<Long>): Long {
    if (secondsOfDay.isEmpty()) return 0L
    val halfDay = 43200L
    val fullDay = 86400L
    val ref = secondsOfDay.first()
    val normalized = secondsOfDay.map { s ->
        val diff = s - ref
        when {
            diff > halfDay -> s - fullDay
            diff < -halfDay -> s + fullDay
            else -> s
        }
    }
    return ((normalized.average().toLong()) % fullDay + fullDay) % fullDay
}

private fun formatTimeFromSeconds(secOfDay: Long): String =
    formatTimeOfDay(((secOfDay / 3600) % 24).toInt(), ((secOfDay % 3600) / 60).toInt())
