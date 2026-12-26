package coredevices.pebble.health

import com.russhwolf.settings.MapSettings
import com.viktormykhailiv.kmp.health.HealthAggregatedRecord
import com.viktormykhailiv.kmp.health.HealthDataType
import com.viktormykhailiv.kmp.health.HealthManager
import com.viktormykhailiv.kmp.health.HealthRecord
import com.viktormykhailiv.kmp.health.region.RegionalPreferences
import coredevices.util.AppResumed
import io.rebble.libpebblecommon.connection.FakeLibPebble
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Instant

class PlatformHealthSyncPermissionTest {
    private val tracker = HealthSyncTracker(MapSettings())
    private val manager = FakeHealthManager()
    private val libPebble = FakeLibPebble()
    private val sync = PlatformHealthSync(libPebble, tracker, AppResumed(), lazyOf(manager), libPebble)

    @Test
    fun syncStaysEnabledWhenGrantedBeforeHrvExisted() = runTest {
        tracker.setEnabled(true)
        manager.granted += PlatformHealthSync.RequestedWriteTypes

        sync.sync()

        assertTrue(tracker.enabled.value)
    }

    @Test
    fun enablesSyncWhenOnlyHrvIsDenied() = runTest {
        manager.grantOnRequest = { it - HealthDataType.HeartRateVariability }

        assertTrue(sync.requestPermissions())
        assertTrue(tracker.enabled.value)
    }

    @Test
    fun retriesWithoutHrvWhenPlatformHasNoHrvType() = runTest {
        manager.unsupported = setOf(HealthDataType.HeartRateVariability)

        assertTrue(sync.requestPermissions())
        assertEquals(PlatformHealthSync.RequestedWriteTypes.toSet(), manager.granted)
    }
}

private class FakeHealthManager : HealthManager {
    val granted = mutableSetOf<HealthDataType>()
    var grantOnRequest: (List<HealthDataType>) -> List<HealthDataType> = { it }
    var unsupported = emptySet<HealthDataType>()

    override fun isAvailable() = Result.success(true)

    override suspend fun isAuthorized(
        readTypes: List<HealthDataType>,
        writeTypes: List<HealthDataType>,
    ): Result<Boolean> {
        require(writeTypes.none { it in unsupported })
        return Result.success(granted.containsAll(writeTypes))
    }

    override suspend fun requestAuthorization(
        readTypes: List<HealthDataType>,
        writeTypes: List<HealthDataType>,
        requestReadHealthDataInBackground: Boolean,
        requestReadHealthDataHistory: Boolean,
    ): Result<Boolean> {
        require(writeTypes.none { it in unsupported })
        granted += grantOnRequest(writeTypes)
        return isAuthorized(readTypes, writeTypes)
    }

    override suspend fun writeData(records: List<HealthRecord>): Result<Unit> {
        return Result.success(Unit)
    }

    override suspend fun isRevokeAuthorizationSupported(): Result<Boolean> = TODO()
    override suspend fun revokeAuthorization(): Result<Unit> = TODO()
    override fun openSystemHealthSettings(): Result<Unit> = TODO()
    override suspend fun hasReadHealthDataInBackgroundPermission(): Result<Boolean> = TODO()
    override suspend fun requestReadHealthDataInBackgroundPermission(): Result<Boolean> = TODO()
    override suspend fun hasReadHealthDataHistoryPermission(): Result<Boolean> = TODO()
    override suspend fun requestReadHealthDataHistoryPermission(): Result<Boolean> = TODO()
    override suspend fun readData(
        startTime: Instant,
        endTime: Instant,
        type: HealthDataType,
    ): Result<List<HealthRecord>> = TODO()
    override suspend fun aggregate(
        startTime: Instant,
        endTime: Instant,
        type: HealthDataType,
    ): Result<HealthAggregatedRecord> = TODO()
    override suspend fun aggregateGroupByDuration(
        startTime: Instant,
        endTime: Instant,
        sliceWidth: Duration,
        type: HealthDataType,
    ): Result<List<HealthAggregatedRecord>> = TODO()
    override suspend fun getRegionalPreferences(): Result<RegionalPreferences> = TODO()
}
