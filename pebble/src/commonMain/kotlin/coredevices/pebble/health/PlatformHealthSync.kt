package coredevices.pebble.health

import co.touchlab.kermit.Logger
import com.viktormykhailiv.kmp.health.HealthDataType
import com.viktormykhailiv.kmp.health.HealthManager
import com.viktormykhailiv.kmp.health.HealthRecord
import com.viktormykhailiv.kmp.health.records.ExerciseSessionRecord
import com.viktormykhailiv.kmp.health.records.ExerciseType
import com.viktormykhailiv.kmp.health.records.HeartRateRecord
import com.viktormykhailiv.kmp.health.records.HeartRateVariabilityRecord
import com.viktormykhailiv.kmp.health.records.SleepSessionRecord
import com.viktormykhailiv.kmp.health.records.SleepStageType
import com.viktormykhailiv.kmp.health.records.StepsRecord
import com.viktormykhailiv.kmp.health.records.metadata.Device
import com.viktormykhailiv.kmp.health.records.metadata.DeviceType
import com.viktormykhailiv.kmp.health.records.metadata.Metadata
import coredevices.util.AppResumed
import io.rebble.libpebblecommon.connection.HealthDataApi
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.database.entity.OverlayDataEntity
import io.rebble.libpebblecommon.health.OverlayType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal expect fun exerciseWriteTypes(): List<HealthDataType>

internal expect fun supportsSleepWriting(): Boolean

/** Picks the HRV measure this platform stores; the two are not interchangeable. */
internal expect fun platformHrvMs(rmssdMs: Int, sdnnMs: Int): Int

class PlatformHealthSync(
    private val libPebble: LibPebble,
    private val tracker: HealthSyncTracker,
    private val appResumed: AppResumed,
    healthManager: Lazy<HealthManager>,
    private val healthDataApi: HealthDataApi,
) {
    private val logger = Logger.withTag("PlatformHealthSync")
    private val healthManager by healthManager

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    /** Start observing health data updates and app foreground events, auto-syncing to the platform. */
    fun startAutoSync(scope: CoroutineScope) {
        scope.launch {
            libPebble.healthDataUpdated.collect {
                sync()
            }
        }
        scope.launch {
            sync()
            appResumed.appResumed.collect {
                sync()
            }
        }
    }

    companion object {
        val RequestedReadTypes = emptyList<HealthDataType>()
        val RequestedWriteTypes = listOf(
            HealthDataType.Steps,
            HealthDataType.HeartRate,
            HealthDataType.Sleep,
        ) + exerciseWriteTypes()

        // Not in RequestedWriteTypes: hasPermission() would turn false, and switch sync off, for
        // everyone who enabled it before HRV was added.
        private val HrvWriteTypes = listOf(HealthDataType.HeartRateVariability)

        private const val STEPS_SYNC_CHUNK_SIZE = 1000
    }

    /** Check if the health platform is available on this device. */
    fun isAvailable(): Boolean {
        return healthManager.isAvailable().getOrDefault(false)
    }

    /** Request write permissions. Returns true if granted. */
    suspend fun requestPermissions(): Boolean {
        try {
            requestWriteTypes(RequestedWriteTypes + HrvWriteTypes)
        } catch (e: Exception) {
            logger.w(e) { "Health platform doesn't support HRV" }
            try {
                requestWriteTypes(RequestedWriteTypes)
            } catch (e: Exception) {
                logger.w(e) { "Health platform doesn't support requested types" }
                tracker.setEnabled(false)
                return false
            }
        }
        val success = hasPermission()
        logger.v { "requestPermissions success=$success" }
        tracker.setEnabled(success)
        GlobalScope.launch {
            sync()
        }
        return success
    }

    private suspend fun requestWriteTypes(writeTypes: List<HealthDataType>) =
        healthManager.requestAuthorization(
            readTypes = RequestedReadTypes,
            writeTypes = writeTypes,
        )

    private suspend fun canWriteHrv(): Boolean = try {
        healthManager.isAuthorized(readTypes = emptyList(), writeTypes = HrvWriteTypes).getOrDefault(false)
    } catch (e: Exception) {
        false
    }

    suspend fun hasPermission(): Boolean {
        val result = try {
            healthManager.isAuthorized(
                readTypes = RequestedReadTypes,
                writeTypes = RequestedWriteTypes,
            )
        } catch (e: Exception) {
            logger.w(e) { "Health platform doesn't support requested types" }
            return false
        }
        logger.v { "hasPermission: result=$result" }
        return result.getOrDefault(false)
    }

    /** Run a sync: query new data from Room DB, map to HealthKMP records, write. */
    suspend fun sync() {
        if (!tracker.enabled.value) return
        if (!_syncing.compareAndSet(expect = false, update = true)) return
        try {
            if (!hasPermission()) {
                logger.w { "No health sync permission during sync attempt!" }
                tracker.setEnabled(false)
                return
            }
            syncStepsAndHeartRate()
            syncOverlays()
            logger.d { "Health platform sync completed" }
        } catch (e: Exception) {
            logger.e(e) { "Health platform sync failed" }
        } finally {
            _syncing.value = false
        }
    }

    private suspend fun syncStepsAndHeartRate() {
        val now = Clock.System.now()
        val maxTimestamp = (now + 1.days).epochSeconds
        if (tracker.lastSyncedStepsTimestamp > maxTimestamp) {
            // HealthKit doesn't dedupe re-written records
            tracker.lastSyncedStepsTimestamp = now.epochSeconds
        }
        val lastTimestamp = tracker.lastSyncedStepsTimestamp
        val latestTimestamp = healthDataApi.getLatestTimestamp() ?: return
        if (latestTimestamp <= lastTimestamp) return

        val records = healthDataApi.getHealthDataAfter(lastTimestamp).filter { it.timestamp <= maxTimestamp }
        if (records.isEmpty()) return

        val canWriteHrv = canWriteHrv()

        // Health Connect rejects any single insert over 5MB.
        for (chunk in records.chunked(STEPS_SYNC_CHUNK_SIZE)) {
            val healthRecords = mutableListOf<HealthRecord>()
            val hrvRecords = mutableListOf<HealthRecord>()

            for (entity in chunk) {
                val startTime = Instant.fromEpochSeconds(entity.timestamp)
                val endTime = startTime + 1.minutes

                // Steps
                if (entity.steps > 0) {
                    healthRecords += StepsRecord(
                        startTime = startTime,
                        endTime = endTime,
                        count = entity.steps,
                        metadata = createMetadata(entity.timestamp, "steps"),
                    )
                }

                // Heart rate
                if (entity.heartRate in 1..300) {
                    healthRecords += HeartRateRecord(
                        startTime = startTime,
                        endTime = endTime,
                        samples = listOf(
                            HeartRateRecord.Sample(
                                time = startTime,
                                beatsPerMinute = entity.heartRate,
                            )
                        ),
                        metadata = createMetadata(entity.timestamp, "hr"),
                    )
                }

                // HRV, within the range HeartRateVariabilityRecord accepts
                val hrvMs = platformHrvMs(entity.hrvRmssdMs, entity.hrvSdnnMs)
                if (canWriteHrv && hrvMs in 1..200) {
                    hrvRecords += HeartRateVariabilityRecord(
                        time = startTime,
                        heartRateVariabilityMillis = hrvMs.toDouble(),
                        metadata = createMetadata(entity.timestamp, "hrv"),
                    )
                }
            }

            if (healthRecords.isNotEmpty()) {
                val result = healthManager.writeData(healthRecords)
                if (result.isFailure) {
                    logger.e { "Failed to write step/HR records: ${result.exceptionOrNull()}" }
                    return
                }
                logger.d { "Synced ${healthRecords.size} step/HR records" }
            }
            // Written separately so an HRV failure doesn't block steps and HR
            if (hrvRecords.isNotEmpty()) {
                healthManager.writeData(hrvRecords)
                    .onSuccess { logger.d { "Synced ${hrvRecords.size} HRV records" } }
                    .onFailure { logger.e { "Failed to write HRV records: $it" } }
            }
            tracker.lastSyncedStepsTimestamp = chunk.last().timestamp
        }
    }

    private suspend fun syncOverlays() {
        val lastTimestamp = tracker.lastSyncedOverlayTimestamp
        val sleepTypes = listOf(
            OverlayType.Sleep.value,
            OverlayType.DeepSleep.value,
            OverlayType.Nap.value,
            OverlayType.DeepNap.value,
        )
        val exerciseTypes = listOf(
            OverlayType.Walk.value,
            OverlayType.Run.value,
            OverlayType.OpenWorkout.value,
        )
        val allTypes = sleepTypes + exerciseTypes

        val overlays = healthDataApi.getOverlayEntriesAfter(lastTimestamp, allTypes)
        if (overlays.isEmpty()) return

        val sleepOverlays = overlays.filter { it.type in sleepTypes }
        val exerciseOverlays = overlays.filter { it.type in exerciseTypes }

        var maxSyncedTimestamp = lastTimestamp

        // Write sleep sessions separately so exercise failures don't block sleep
        val sleepRecords = if (supportsSleepWriting()) buildSleepSessions(sleepOverlays) else emptyList()
        if (sleepRecords.isNotEmpty()) {
            logger.v { "Writing ${sleepRecords.size} sleep sessions to health platform" }
            val result = healthManager.writeData(sleepRecords)
            if (result.isSuccess) {
                maxSyncedTimestamp = maxOf(maxSyncedTimestamp, sleepOverlays.maxOf { it.startTime })
                logger.d { "Synced ${sleepRecords.size} sleep records" }
            } else {
                logger.e { "Failed to write sleep records: ${result.exceptionOrNull()}" }
            }
        } else if (sleepOverlays.isNotEmpty()) {
            maxSyncedTimestamp = maxOf(maxSyncedTimestamp, sleepOverlays.maxOf { it.startTime })
        }

        // Write exercise records separately
        val exerciseRecords = mutableListOf<HealthRecord>()
        for (overlay in exerciseOverlays) {
            if (overlay.duration <= 0) continue
            val startTime = Instant.fromEpochSeconds(overlay.startTime)
            val endTime = startTime + overlay.duration.seconds

            val overlayType = OverlayType.fromValue(overlay.type) ?: continue
            val exerciseType = when (overlayType) {
                OverlayType.Walk -> ExerciseType.Walking
                OverlayType.Run -> ExerciseType.Running
                OverlayType.OpenWorkout -> ExerciseType.OtherWorkout
                else -> continue
            }

            exerciseRecords += ExerciseSessionRecord(
                startTime = startTime,
                endTime = endTime,
                exerciseType = exerciseType,
                title = when (overlayType) {
                    OverlayType.Walk -> "Walk"
                    OverlayType.Run -> "Run"
                    OverlayType.OpenWorkout -> "Workout"
                    else -> null
                },
                exerciseRoute = null,
                metadata = createMetadata(overlay.startTime, "exercise"),
            )
        }
        if (exerciseRecords.isNotEmpty()) {
            val result = healthManager.writeData(exerciseRecords)
            if (result.isSuccess) {
                maxSyncedTimestamp = maxOf(maxSyncedTimestamp, exerciseOverlays.maxOf { it.startTime })
                logger.d { "Synced ${exerciseRecords.size} exercise records" }
            } else {
                logger.e { "Failed to write exercise records: ${result.exceptionOrNull()}" }
            }
        } else if (exerciseOverlays.isNotEmpty()) {
            maxSyncedTimestamp = maxOf(maxSyncedTimestamp, exerciseOverlays.maxOf { it.startTime })
        }

        if (maxSyncedTimestamp > lastTimestamp) {
            tracker.lastSyncedOverlayTimestamp = maxSyncedTimestamp
        }
    }

    private fun buildSleepSessions(overlays: List<OverlayDataEntity>): List<SleepSessionRecord> {
        if (overlays.isEmpty()) return emptyList()

        // Filter to only overlays with positive duration before grouping
        val valid = overlays.filter { it.duration > 0 }.sortedBy { it.startTime }
        if (valid.isEmpty()) return emptyList()

        val groups = mutableListOf<MutableList<OverlayDataEntity>>()
        var currentGroup = mutableListOf(valid.first())

        for (i in 1 until valid.size) {
            val prev = currentGroup.last()
            val prevEnd = prev.startTime + prev.duration
            val curr = valid[i]

            // Group overlays within 2 hours of each other into one session
            if (curr.startTime - prevEnd <= 2 * 3600) {
                currentGroup.add(curr)
            } else {
                groups += currentGroup
                currentGroup = mutableListOf(curr)
            }
        }
        groups += currentGroup

        return groups.mapNotNull { group ->
            try {
                createSleepSession(group)
            } catch (e: Exception) {
                logger.e(e) {
                    "Failed to create sleep session from ${group.size} overlays: " +
                            group.joinToString { "type=${it.type},start=${it.startTime},dur=${it.duration}" }
                }
                null
            }
        }
    }

    private fun createSleepSession(overlays: List<OverlayDataEntity>): SleepSessionRecord {
        val sessionStart = Instant.fromEpochSeconds(overlays.minOf { it.startTime })
        val sessionEnd = Instant.fromEpochSeconds(overlays.maxOf { it.startTime + it.duration })
        val stages = computeSleepStageIntervals(overlays).map { interval ->
            SleepSessionRecord.Stage(
                startTime = Instant.fromEpochSeconds(interval.startSec),
                endTime = Instant.fromEpochSeconds(interval.endSec),
                type = if (interval.isDeep) SleepStageType.Deep else SleepStageType.Light,
            )
        }
        logger.d { "Sleep session: ${stages.size} stages, start=$sessionStart, end=$sessionEnd" }
        return SleepSessionRecord(
            startTime = sessionStart,
            endTime = sessionEnd,
            stages = stages,
            metadata = createMetadata(overlays.first().startTime, "sleep"),
        )
    }

    private fun createMetadata(timestamp: Long, prefix: String): Metadata {
        return Metadata.autoRecorded(
            id = "pebble-$prefix-$timestamp",
            device = Device(type = DeviceType.Watch),
        )
    }
}

internal data class SleepStageInterval(val startSec: Long, val endSec: Long, val isDeep: Boolean)

// Pebble's overlay model: Sleep/Nap are container overlays spanning the whole session with
// DeepSleep/DeepNap sub-overlays nested inside them. Carve the Deep periods out of each Light
// container so both stage types reach Health Connect.
internal fun computeSleepStageIntervals(overlays: List<OverlayDataEntity>): List<SleepStageInterval> {
    val (deepOverlays, lightOverlays) = overlays.partition {
        when (OverlayType.fromValue(it.type)) {
            OverlayType.DeepSleep, OverlayType.DeepNap -> true
            else -> false
        }
    }
    val deepRanges = deepOverlays
        .map { it.startTime to it.startTime + it.duration }
        .sortedBy { it.first }

    val intervals = mutableListOf<SleepStageInterval>()
    deepRanges.forEach { (s, e) ->
        intervals += SleepStageInterval(s, e, isDeep = true)
    }
    lightOverlays.forEach { container ->
        val containerEnd = container.startTime + container.duration
        var cursor = container.startTime
        for ((deepStart, deepEnd) in deepRanges) {
            if (deepEnd <= cursor) continue
            if (deepStart >= containerEnd) break
            if (cursor < deepStart) {
                intervals += SleepStageInterval(cursor, deepStart, isDeep = false)
            }
            cursor = maxOf(cursor, deepEnd)
        }
        if (cursor < containerEnd) {
            intervals += SleepStageInterval(cursor, containerEnd, isDeep = false)
        }
    }
    intervals.sortBy { it.startSec }
    return intervals
}
