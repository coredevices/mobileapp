package coredevices.analytics

import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import coredevices.database.HeartbeatStateDao
import coredevices.database.HeartbeatStateEntity
import coredevices.util.emailOrNull
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import io.rebble.libpebblecommon.metadata.WatchHardwarePlatform
import io.rebble.libpebblecommon.plugin.PluginHeartbeatCounters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

interface CoreAnalytics {
    fun logEvent(name: String, parameters: Map<String, Any>? = null)
    suspend fun logHeartbeatState(name: String, value: Boolean, timestamp: Instant)
    suspend fun processHeartbeat()
    fun updateLastConnectedSerial(serial: String?)
    fun updateRingTransferDurationMetric(duration: Duration)
    fun updateRingLifetimeCollectionCount(serial: String, count: Int)
    fun updateRingBatteryVoltage(voltageMilliV: Int)
    fun incrementHeartbeatCounter(name: String)
    fun recordHeartbeatDuration(name: String, duration: Duration)
}

expect fun createAnalyticsCache(): Settings

private const val KEY_RING_TRANSFER_DURATION_TOTAL_MS = "coreanalytics_ring_transfer_duration_ms"
private const val KEY_RING_TRANSFER_DURATION_START_TIMESTAMP = "coreanalytics_ring_transfer_start_timestamp"
private const val KEY_RING_LIFETIME_COLLECTION_COUNT = "coreanalytics_ring_lifetime_collection_count"
private const val KEY_RING_LIFETIME_COLLECTION_COUNT_SERIAL = "coreanalytics_ring_lifetime_collection_count_serial"
private const val KEY_RING_BATTERY_VOLTAGE = "coreanalytics_ring_battery_voltage"
private const val KEY_HEARTBEAT_COUNTER_PREFIX = "coreanalytics_counter_"
private const val KEY_HEARTBEAT_COUNTER_START_TIMESTAMP = "coreanalytics_counter_start_timestamp"
private const val KEY_HEARTBEAT_DURATION_COUNT_PREFIX = "coreanalytics_duration_count_"
private const val KEY_HEARTBEAT_DURATION_TOTAL_PREFIX = "coreanalytics_duration_total_ms_"
private const val KEY_HEARTBEAT_DURATION_MIN_PREFIX = "coreanalytics_duration_min_ms_"
private const val KEY_HEARTBEAT_DURATION_MAX_PREFIX = "coreanalytics_duration_max_ms_"
private val HEARTBEAT_DURATION_PREFIXES = listOf(
    KEY_HEARTBEAT_DURATION_COUNT_PREFIX,
    KEY_HEARTBEAT_DURATION_TOTAL_PREFIX,
    KEY_HEARTBEAT_DURATION_MIN_PREFIX,
    KEY_HEARTBEAT_DURATION_MAX_PREFIX,
)
private const val KEY_LAST_HEARTBEAT_TIMESTAMP = "coreanalytics_last_heartbeat_timestamp"

/** Counters reset on every heartbeat; these are always reported, as 0 if untouched, and any other counter when it was. */
val HEARTBEAT_COUNTERS = PluginHeartbeatCounters.all

class RealCoreAnalytics(
    private val analyticsBackend: AnalyticsBackend,
    private val heartbeatStateDao: HeartbeatStateDao,
    private val clock: Clock,
    private val metricsSources: () -> List<HeartbeatMetricsSource> = { emptyList() },
) : CoreAnalytics {
    private val logger = Logger.withTag("RealCoreAnalytics")
    // We can't see libpebble from util right now, so it has to be this way around
    private val lastConnectedSerial = MutableStateFlow<String?>(null)
    private val cache = createAnalyticsCache()

    override fun logEvent(
        name: String,
        parameters: Map<String, Any>?,
    ) {
        analyticsBackend.logEvent(name, parameters)
    }

    override suspend fun logHeartbeatState(name: String, value: Boolean, timestamp: Instant) {
        heartbeatStateDao.updateState(HeartbeatStateEntity(name = name, state = value, timestamp = timestamp.toEpochMilliseconds()))
    }

    override suspend fun processHeartbeat() {
        val duration = heartbeatDuration()
        if (duration < 22.hours) {
            logger.d { "Not processing heartbeat; duration is only $duration" }
            return
        }
        val now = clock.now()
        val since = withContext(Dispatchers.IO) { cache.getLong(KEY_LAST_HEARTBEAT_TIMESTAMP, -1L) }
            .takeIf { it != -1L }?.let { Instant.fromEpochMilliseconds(it) } ?: (now - duration)
        val sourceMetrics = metricsSources().flatMap { source ->
            try {
                source.heartbeatMetrics(since, now)
            } catch (e: Exception) {
                logger.w(e) { "Heartbeat metrics source failed: $source" }
                emptyList()
            }
        }
        val heartbeatMetrics = processHeartbeatStates() +
                HeartbeatMetric("heartbeat_duration_ms", duration.inWholeMilliseconds) +
                HeartbeatMetric("last_connected_serial", lastConnectedSerial.value ?: "<none>") +
                HeartbeatMetric("core_user_id", Firebase.auth.currentUser?.emailOrNull ?: "<none>") +
                HeartbeatMetric(
                    "ring.transfer_duration_total_ms",
                    withContext(Dispatchers.IO) {
                        cache.getLong(KEY_RING_TRANSFER_DURATION_TOTAL_MS, 0L)
                    }
                ) +
                HeartbeatMetric(
                    "ring.lifetime_collection_count",
                    withContext(Dispatchers.IO) {
                        cache.getInt(KEY_RING_LIFETIME_COLLECTION_COUNT, 0)
                    }
                ) +
                HeartbeatMetric(
                    "ring.lifetime_collection_count_serial",
                    withContext(Dispatchers.IO) {
                        cache.getStringOrNull(KEY_RING_LIFETIME_COLLECTION_COUNT_SERIAL) ?: "<none>"
                    }
                ) +
                HeartbeatMetric(
                    "ring.battery_voltage_mv",
                    withContext(Dispatchers.IO) {
                        cache.getInt(KEY_RING_BATTERY_VOLTAGE, -1)
                    }
                ) +
                heartbeatCounterNames().map { name ->
                    HeartbeatMetric(
                        name,
                        withContext(Dispatchers.IO) {
                            cache.getInt(KEY_HEARTBEAT_COUNTER_PREFIX + name, 0)
                        }
                    )
                } +
                heartbeatDurationMetrics() +
                sourceMetrics
        logger.d { "processHeartbeat: $heartbeatMetrics" }
        withContext(Dispatchers.IO) {
            cache.remove(KEY_RING_TRANSFER_DURATION_TOTAL_MS)
            cache.remove(KEY_RING_TRANSFER_DURATION_START_TIMESTAMP)
            cache.remove(KEY_RING_LIFETIME_COLLECTION_COUNT)
            cache.remove(KEY_RING_LIFETIME_COLLECTION_COUNT_SERIAL)
            cache.remove(KEY_RING_BATTERY_VOLTAGE)
            cache.remove(KEY_HEARTBEAT_COUNTER_START_TIMESTAMP)
            heartbeatCounterNames().forEach { cache.remove(KEY_HEARTBEAT_COUNTER_PREFIX + it) }
            heartbeatDurationNames().forEach { name -> HEARTBEAT_DURATION_PREFIXES.forEach { cache.remove(it + name) } }
            cache[KEY_LAST_HEARTBEAT_TIMESTAMP] = now.toEpochMilliseconds()
        }
        logEvent("heartbeat", heartbeatMetrics.associate { it.name to it.value })
    }

    override fun updateLastConnectedSerial(serial: String?) {
        lastConnectedSerial.value = serial
    }

    override fun updateRingTransferDurationMetric(duration: Duration) {
        val ts = clock.now().toEpochMilliseconds()
        if (cache.getLong(KEY_RING_TRANSFER_DURATION_START_TIMESTAMP, -1L) == -1L) {
            cache[KEY_RING_TRANSFER_DURATION_START_TIMESTAMP] = ts
        }
        val current = cache.getLong(KEY_RING_TRANSFER_DURATION_TOTAL_MS, 0L)
        val newDurationMs = duration.inWholeMilliseconds
        cache[KEY_RING_TRANSFER_DURATION_TOTAL_MS] = current + newDurationMs
    }

    override fun updateRingLifetimeCollectionCount(serial: String, count: Int) {
        val existingSerial = cache.getStringOrNull(KEY_RING_LIFETIME_COLLECTION_COUNT_SERIAL)
        if (existingSerial != serial) {
            cache[KEY_RING_LIFETIME_COLLECTION_COUNT_SERIAL] = serial
            cache[KEY_RING_LIFETIME_COLLECTION_COUNT] = count
        } else {
            val existingCount = cache.getInt(KEY_RING_LIFETIME_COLLECTION_COUNT, 0)
            if (count > existingCount) {
                cache[KEY_RING_LIFETIME_COLLECTION_COUNT] = count
            }
        }
    }

    override fun updateRingBatteryVoltage(voltageMilliV: Int) {
        cache[KEY_RING_BATTERY_VOLTAGE] = voltageMilliV
    }

    override fun incrementHeartbeatCounter(name: String) {
        if (cache.getLong(KEY_HEARTBEAT_COUNTER_START_TIMESTAMP, -1L) == -1L) {
            cache[KEY_HEARTBEAT_COUNTER_START_TIMESTAMP] = clock.now().toEpochMilliseconds()
        }
        val key = KEY_HEARTBEAT_COUNTER_PREFIX + name
        cache[key] = cache.getInt(key, 0) + 1
    }

    /** Reported as [name].count, .total_ms, .min_ms and .max_ms, only when something was recorded since the last heartbeat. */
    override fun recordHeartbeatDuration(name: String, duration: Duration) {
        if (cache.getLong(KEY_HEARTBEAT_COUNTER_START_TIMESTAMP, -1L) == -1L) {
            cache[KEY_HEARTBEAT_COUNTER_START_TIMESTAMP] = clock.now().toEpochMilliseconds()
        }
        val ms = duration.inWholeMilliseconds
        val count = cache.getInt(KEY_HEARTBEAT_DURATION_COUNT_PREFIX + name, 0)
        cache[KEY_HEARTBEAT_DURATION_TOTAL_PREFIX + name] = cache.getLong(KEY_HEARTBEAT_DURATION_TOTAL_PREFIX + name, 0L) + ms
        cache[KEY_HEARTBEAT_DURATION_MIN_PREFIX + name] =
            if (count == 0) ms else minOf(ms, cache.getLong(KEY_HEARTBEAT_DURATION_MIN_PREFIX + name, ms))
        cache[KEY_HEARTBEAT_DURATION_MAX_PREFIX + name] = maxOf(ms, cache.getLong(KEY_HEARTBEAT_DURATION_MAX_PREFIX + name, 0L))
        cache[KEY_HEARTBEAT_DURATION_COUNT_PREFIX + name] = count + 1
    }

    private fun heartbeatDurationNames(): Set<String> = cache.keys
        .filter { it.startsWith(KEY_HEARTBEAT_DURATION_COUNT_PREFIX) }
        .map { it.removePrefix(KEY_HEARTBEAT_DURATION_COUNT_PREFIX) }
        .toSet()

    private suspend fun heartbeatDurationMetrics(): List<HeartbeatMetric> = withContext(Dispatchers.IO) {
        heartbeatDurationNames().flatMap { name ->
            listOf(
                HeartbeatMetric("$name.count", cache.getInt(KEY_HEARTBEAT_DURATION_COUNT_PREFIX + name, 0)),
                HeartbeatMetric("$name.total_ms", cache.getLong(KEY_HEARTBEAT_DURATION_TOTAL_PREFIX + name, 0L)),
                HeartbeatMetric("$name.min_ms", cache.getLong(KEY_HEARTBEAT_DURATION_MIN_PREFIX + name, 0L)),
                HeartbeatMetric("$name.max_ms", cache.getLong(KEY_HEARTBEAT_DURATION_MAX_PREFIX + name, 0L)),
            )
        }
    }

    private fun heartbeatCounterNames(): Set<String> = HEARTBEAT_COUNTERS.toSet() +
        cache.keys
            .filter { it.startsWith(KEY_HEARTBEAT_COUNTER_PREFIX) && it != KEY_HEARTBEAT_COUNTER_START_TIMESTAMP }
            .map { it.removePrefix(KEY_HEARTBEAT_COUNTER_PREFIX) }

    private suspend fun heartbeatDuration(): Duration {
        val cachedTimestamps = withContext(Dispatchers.IO) {
            listOf(KEY_RING_TRANSFER_DURATION_START_TIMESTAMP, KEY_HEARTBEAT_COUNTER_START_TIMESTAMP)
                .map { cache.getLong(it, -1L) }
                .filter { it != -1L }
        }
        val earliestTimestamp = (listOfNotNull(heartbeatStateDao.getEarliestTimestamp()) + cachedTimestamps)
            .minOrNull()
        if (earliestTimestamp == null) {
            // Nothing recorded yet (e.g. no watch paired): start the clock, or this device never sends a heartbeat
            withContext(Dispatchers.IO) {
                cache[KEY_HEARTBEAT_COUNTER_START_TIMESTAMP] = clock.now().toEpochMilliseconds()
            }
            return Duration.ZERO
        }
        return clock.now() - Instant.fromEpochMilliseconds(earliestTimestamp)
    }

    private suspend fun processHeartbeatStates(): List<HeartbeatMetric> {
        val now = clock.now()
        val heartbeatMetrics = mutableListOf<HeartbeatMetric>()
        heartbeatStateDao.getNames().forEach { name ->
            val values = heartbeatStateDao.getValuesAndClear(name, now.toEpochMilliseconds())
            val metric = processHeartbeatState(values, name)
            if (metric != null) {
                heartbeatMetrics.add(metric)
            }
        }
        heartbeatMetrics.addAll(deriveConnectedPercentMetrics(heartbeatMetrics))
        return heartbeatMetrics
    }
}

private const val HEARTBEAT_STATE_WATCH_CONNECTED = "watch_connected_ms_"
private const val HEARTBEAT_STATE_WATCH_CONNECT_GOAL = "watch_connectgoal_ms_"
private const val HEARTBEAT_STATE_WATCH_CONNECT_PERCENT = "watch_connect_percent_"

fun heartbeatWatchConnectedName(type: WatchHardwarePlatform) = "${HEARTBEAT_STATE_WATCH_CONNECTED}${type.revision}"
fun heartbeatWatchConnectGoalName(type: WatchHardwarePlatform) = "${HEARTBEAT_STATE_WATCH_CONNECT_GOAL}${type.revision}"
fun heartbeatWatchConnectPercentName(type: WatchHardwarePlatform) = "${HEARTBEAT_STATE_WATCH_CONNECT_PERCENT}${type.revision}"

fun processHeartbeatState(values: List<HeartbeatStateEntity>, name: String): HeartbeatMetric? {
    if (values.isEmpty()) {
        return null
    }

    // Time in state true is the sum of all durations where state was true
    val timeInState = values.windowed(2).sumOf { (first, second) ->
        if (first.state) {
            second.timestamp - first.timestamp
        } else 0
    }
    return HeartbeatMetric(name, timeInState)
}

fun deriveConnectedPercentMetrics(metrics: List<HeartbeatMetric>): List<HeartbeatMetric> {
    return WatchHardwarePlatform.entries.mapNotNull { platform ->
        val connectedTime = metrics.find { it.name == heartbeatWatchConnectedName(platform) }?.value as? Long
        val connectGoalTime = metrics.find { it.name == heartbeatWatchConnectGoalName(platform) } ?.value as? Long
        if (connectedTime != null && connectGoalTime != null && connectGoalTime > 0L) {
            val connectedPercent = connectedTime.toDouble() / connectGoalTime.toDouble() * 100
            HeartbeatMetric(heartbeatWatchConnectPercentName(platform), connectedPercent)
        } else {
            null
        }
    }
}

data class HeartbeatMetric(
    val name: String,
    val value: Any,
)