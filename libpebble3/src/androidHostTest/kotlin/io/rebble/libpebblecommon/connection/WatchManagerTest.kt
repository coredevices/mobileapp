package io.rebble.libpebblecommon.connection

import io.rebble.libpebblecommon.LibPebbleAnalytics
import io.rebble.libpebblecommon.WatchConfig
import io.rebble.libpebblecommon.asFlow
import io.rebble.libpebblecommon.connection.bt.BluetoothState
import io.rebble.libpebblecommon.connection.bt.BluetoothStateProvider
import io.rebble.libpebblecommon.connection.bt.ble.BlePlatformConfig
import io.rebble.libpebblecommon.connection.bt.ble.pebble.BatteryWatcher
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdateTrigger
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdater
import io.rebble.libpebblecommon.connection.endpointmanager.LanguagePackInstallState
import io.rebble.libpebblecommon.connection.endpointmanager.LanguagePackInstaller
import io.rebble.libpebblecommon.database.BlobDbDatabaseManager
import io.rebble.libpebblecommon.database.MillisecondInstant
import io.rebble.libpebblecommon.database.dao.KnownWatchDao
import io.rebble.libpebblecommon.database.entity.KnownWatchItem
import io.rebble.libpebblecommon.database.entity.TransportType
import io.rebble.libpebblecommon.di.ConnectionAnalyticsLogger
import io.rebble.libpebblecommon.di.ConnectionCoroutineScope
import io.rebble.libpebblecommon.di.ConnectionScope
import io.rebble.libpebblecommon.di.ConnectionScopeFactory
import io.rebble.libpebblecommon.di.ConnectionScopeProperties
import io.rebble.libpebblecommon.di.HackyProvider
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import io.rebble.libpebblecommon.metadata.WatchColor
import io.rebble.libpebblecommon.metadata.WatchHardwarePlatform
import io.rebble.libpebblecommon.services.FirmwareVersion
import io.rebble.libpebblecommon.services.WatchInfo
import io.rebble.libpebblecommon.web.FirmwareUpdateManager
import android.content.ContextWrapper
import com.russhwolf.settings.MapSettings
import io.rebble.libpebblecommon.web.LockerModel
import io.rebble.libpebblecommon.web.LockerModelWrapper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.io.files.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal class WatchManagerTest {
    // Watches present in the DB at WatchManager construction. Set before create().
    private var seededKnownWatches: List<KnownWatchItem> = emptyList()
    private val removedKnownWatches = mutableListOf<String>()
    private var platformIdentifierFailuresRemaining = 0

    private val knownWatchDao = object : KnownWatchDao {
        override suspend fun insertOrUpdate(watch: KnownWatchItem) {
        }

        override suspend fun knownWatches(): List<KnownWatchItem> {
            return seededKnownWatches
        }

        override suspend fun remove(transportIdentifier: String) {
            removedKnownWatches += transportIdentifier
        }

        override suspend fun setNickname(identifier: String, nickname: String?) {
        }
    }
    private val pebbleDeviceFactory = PebbleDeviceFactory()
    private val createPlatformIdentifier = object : CreatePlatformIdentifier {
        override fun identifier(
            identifier: PebbleIdentifier,
            name: String,
            lastAttemptFailed: Boolean,
        ): PlatformIdentifier? {
            if (platformIdentifierFailuresRemaining > 0) {
                platformIdentifierFailuresRemaining--
                return null
            }
            return PlatformIdentifier.SocketPlatformIdentifier("addr")
        }
    }

    class TestConnectionScope(
        override val identifier: PebbleIdentifier,
        override val pebbleConnector: PebbleConnector,
        override val closed: AtomicBoolean = AtomicBoolean(false),
        override val firmwareUpdateManager: FirmwareUpdateManager,
        override val firmwareUpdater: FirmwareUpdater,
        override val batteryWatcher: BatteryWatcher,
        override val analyticsLogger: ConnectionAnalyticsLogger,
        override val usingBtClassic: Boolean,
        override val languagePackInstaller: LanguagePackInstaller,
    ) : ConnectionScope {
        override fun close() {
        }
    }

    private val identifier = "addr".asPebbleBleIdentifier()
    private val name = "name"

    private var activeConnections = 0
    private var totalConnections = 0
    private var connectSuccess = false
    private var exceededMax = false
    private var lastPreviouslyConnected: Boolean? = null

    inner class TestPebbleConnector : PebbleConnector {
        private val _disconnected = CompletableDeferred<ConnectionFailureReason>()
        private val _state =
            MutableStateFlow<ConnectingPebbleState>(ConnectingPebbleState.Inactive(identifier))

        fun onDisconnection() {
            activeConnections--
            _disconnected.complete(ConnectionFailureReason.FailedToConnect)
        }

        override suspend fun connect(knownWatchProperties: KnownWatchProperties?, lastError: ConnectionFailureReason?) {
            lastPreviouslyConnected = knownWatchProperties?.lastConnected != null
            activeConnections++
            totalConnections++
            if (activeConnections > 1) {
                exceededMax = true
                throw IllegalStateException("too many active connections!")
            }
            _state.value = ConnectingPebbleState.Connecting(identifier)
            delay(1.milliseconds)
            _state.value = ConnectingPebbleState.Negotiating(identifier, null)
            delay(1.milliseconds)
            if (connectSuccess) {
                _state.value = ConnectingPebbleState.Connected.ConnectedNotInPrf(
                    identifier = identifier,
                    watchInfo = TODO(),
                    services = TODO(),
                    reversePpogVersion = null,
                )
            } else {
                _state.value = ConnectingPebbleState.Failed(identifier, ConnectionFailureReason.FailedToConnect)
                onDisconnection()
            }
        }

        override fun disconnect() {
            _state.value = ConnectingPebbleState.Inactive(identifier)
            onDisconnection()
        }

        override val disconnected: WasDisconnected = WasDisconnected(_disconnected)
        override val state: StateFlow<ConnectingPebbleState> = _state.asStateFlow()
    }

    private val firmwareUpdateManager = object : FirmwareUpdateManager {
        override fun init(watchInfo: WatchInfo) {
        }

        override fun checkForUpdates(force: Boolean) {
        }

        override val availableUpdates: Flow<FirmwareUpdateCheckState>
            get() = MutableStateFlow(FirmwareUpdateCheckState(false, null))

    }
    private val firmwareUpdater = object : FirmwareUpdater {
        override val firmwareUpdateState: StateFlow<FirmwareUpdater.FirmwareUpdateStatus>
            = MutableStateFlow(FirmwareUpdater.FirmwareUpdateStatus.NotInProgress.Idle())

        override fun init(
            watchPlatform: WatchHardwarePlatform,
            slot: Int?,
            supportsResume: Boolean,
            runningFwVersion: FirmwareVersion,
        ) {
        }

        override fun sideloadFirmware(path: Path, trigger: FirmwareUpdateTrigger) {}

        override fun updateFirmware(update: FirmwareUpdateCheckResult.FoundUpdate, trigger: FirmwareUpdateTrigger) {}

        override fun checkforFirmwareUpdate(force: Boolean) {}
    }
    private val bluetoothStateProvider = object : BluetoothStateProvider {
        override fun init() {
        }

        override val state: StateFlow<BluetoothState> =
            MutableStateFlow(BluetoothState.Enabled).asStateFlow()

        override fun scanningAvailable(): Boolean = true
    }
    private val scanning = object : Scanning {
        override val bluetoothEnabled: StateFlow<BluetoothState>
            get() = TODO("Not yet implemented")
        override val isScanningBle: StateFlow<Boolean>
            get() = TODO("Not yet implemented")
        override val isScanningClassic: StateFlow<Boolean>
            get() = TODO("Not yet implemented")

        override fun startBleScan() {
        }

        override fun stopBleScan() {
        }

        override fun startClassicScan() {
        }

        override fun stopClassicScan() {
        }

        override fun addQemuWatch(address: String, connect: Boolean) {
        }
    }
    private val watchConfig = WatchConfig(multipleConnectedWatchesSupported = false).asFlow()
    private val webServices = object : WebServices {
        override suspend fun fetchLocker(): LockerModelWrapper? {
            TODO("Not yet implemented")
        }

        override suspend fun removeFromLocker(id: Uuid): Boolean {
            TODO("Not yet implemented")
        }

        override suspend fun checkForFirmwareUpdate(watch: WatchInfo, force: Boolean): FirmwareUpdateCheckResult {
            TODO("Not yet implemented")
        }

        override fun uploadMemfaultChunk(chunk: ByteArray, watchInfo: WatchInfo) {
            TODO("Not yet implemented")
        }

        override fun uploadAnalyticsHeartbeat(payload: ByteArray, watchInfo: WatchInfo) {
            TODO("Not yet implemented")
        }
    }
    private val blePlatformConfig =
        BlePlatformConfig(delayBleConnectionsAfterAppStart = false, delayBleDisconnections = false)

    private fun create(scope: CoroutineScope): WatchManager {
        val libPebbleCoroutineScope = LibPebbleCoroutineScope(scope.coroutineContext)
        val connectionCoroutineScope = ConnectionCoroutineScope(scope.coroutineContext)
        val batteryWatcher = BatteryWatcher(connectionCoroutineScope)
        val analyticsLogger = object : ConnectionAnalyticsLogger {
            override fun logEvent(
                name: String,
                props: Map<String, String>?
            ) {
            }
        }
        val langPackInstaller = object : LanguagePackInstaller {
            override val state: StateFlow<LanguagePackInstallState> = MutableStateFlow(
                LanguagePackInstallState.Idle())
        }
        val connectionScopeFactory = object : ConnectionScopeFactory {
            override fun createScope(props: ConnectionScopeProperties): ConnectionScope {
                return TestConnectionScope(
                    identifier = props.identifier,
                    pebbleConnector = TestPebbleConnector(),
                    firmwareUpdateManager = firmwareUpdateManager,
                    firmwareUpdater = firmwareUpdater,
                    batteryWatcher = batteryWatcher,
                    analyticsLogger = analyticsLogger,
                    usingBtClassic = false,
                    languagePackInstaller = langPackInstaller,
                )
            }
        }
        val connectionFailureHandler = object : ConnectionFailureHandler {
            override suspend fun handleConnectionFailure(
                identifier: PebbleIdentifier,
                color: WatchColor,
                failure: ConnectionFailureInfo
            ) {
            }
        }
        val analytics = object : LibPebbleAnalytics {
            override fun logEvent(
                name: String,
                parameters: Map<String, String>
            ) {
            }

            override fun incrementHeartbeatCounter(name: String) {
            }

            override fun recordHeartbeatDuration(name: String, duration: Duration) {
            }
        }
        val blobDbManager = object : BlobDbDatabaseManager {
            override suspend fun deleteSyncRecordsForStaleDevices() {
            }
        }
        val testSettings = MapSettings()
        return WatchManager(
            knownWatchDao = knownWatchDao,
            pebbleDeviceFactory = pebbleDeviceFactory,
            createPlatformIdentifier = createPlatformIdentifier,
            connectionScopeFactory = connectionScopeFactory,
            libPebbleCoroutineScope = libPebbleCoroutineScope,
            bluetoothStateProvider = bluetoothStateProvider,
            scanning = HackyProvider { scanning },
            watchConfig = watchConfig,
            clock = Clock.System,
            blePlatformConfig = blePlatformConfig,
            connectionFailureHandler = connectionFailureHandler,
            analytics = analytics,
            blobDbDatabaseManager = blobDbManager,
            settings = testSettings,
            appContext = AppContext(ContextWrapper(null)),
            legacyBtClassicMigrator = LegacyBtClassicMigrator(
                knownWatchDao = knownWatchDao,
                settings = testSettings,
                blePlatformConfig = blePlatformConfig,
            ),
        )
    }

//    @Test
//    fun happyCase() = runTest(timeout = 5.seconds) {
//        val watchManager = create(backgroundScope)
//        val scanResult = PebbleScanResult(transport, 0, null)
//        watchManager.init()
//        yield()
//        watchManager.addScanResult(scanResult)
//        watchManager.requestConnection(transport)
//        watchManager.watches.first { it.any { it is ConnectingPebbleDevice } }
//        watchManager.watches.first { it.any { it is ConnectedPebbleDevice } }
//        assertFalse(exceededMax)
//    }

    @Test
    fun repeatConnections() = runTest(timeout = 5.seconds) {
        val watchManager = create(backgroundScope)
        val scanResult = PebbleScanResult(identifier, name, 0, null)
        watchManager.init()
        yield()
        watchManager.addScanResult(scanResult)
        watchManager.requestConnection(identifier)
        for (i in 1..20) {
            watchManager.watches.first { totalConnections >= i && it.any { it is ConnectingPebbleDevice } }
        }
        assertFalse(exceededMax)
    }

    private fun seededWatch(lastConnected: MillisecondInstant?) = KnownWatchItem(
        transportIdentifier = "addr",
        transportType = TransportType.BluetoothLe,
        name = name,
        // BondedWatchSeeder writes these placeholder values for OS-bonded watches.
        runningFwVersion = UNKNOWN_WATCH_SERIAL_OR_VERSION,
        serial = UNKNOWN_WATCH_SERIAL_OR_VERSION,
        connectGoal = true,
        lastConnected = lastConnected,
    )

    /**
     * A BondedWatchSeeder stub (never connected by this install, so `lastConnected == null`) must
     * be treated as a FIRST connection — otherwise BlobDB.init() skips wiping the watch's blob DBs
     * after a reinstall and stale weather/etc. records linger. Regression test for that.
     */
    @Test
    fun seededWatchIsNotTreatedAsPreviouslyConnected() = runTest(timeout = 5.seconds) {
        seededKnownWatches = listOf(seededWatch(lastConnected = null))
        val watchManager = create(backgroundScope)
        watchManager.init()
        watchManager.watches.first { totalConnections >= 1 && it.any { it is ConnectingPebbleDevice } }
        assertEquals(false, lastPreviouslyConnected)
    }

    @Test
    fun watchWithPriorConnectionIsTreatedAsPreviouslyConnected() = runTest(timeout = 5.seconds) {
        seededKnownWatches = listOf(seededWatch(lastConnected = MillisecondInstant(Instant.fromEpochMilliseconds(1_000))))
        val watchManager = create(backgroundScope)
        watchManager.init()
        watchManager.watches.first { totalConnections >= 1 && it.any { it is ConnectingPebbleDevice } }
        assertEquals(true, lastPreviouslyConnected)
    }

    @Test
    fun knownWatchesPresentOnceLoaded() = runTest(timeout = 5.seconds) {
        seededKnownWatches = listOf(seededWatch(lastConnected = null))
        val watchManager = create(backgroundScope)
        watchManager.init()
        assertEquals(listOf(identifier), watchManager.watches.first().map { it.identifier })
    }

    @Test
    fun watchNotFoundStopsAutoConnectingInsteadOfForgetting() = runTest(timeout = 5.seconds) {
        seededKnownWatches = listOf(seededWatch(lastConnected = MillisecondInstant(Instant.fromEpochMilliseconds(1_000))))
        platformIdentifierFailuresRemaining = PERIPHERAL_NOT_FOUND_MAX_ATTEMPTS
        val watchManager = create(backgroundScope)
        watchManager.init()
        val gaveUp = ConnectionFailureInfo(ConnectionFailureReason.PeripheralNotFound, PERIPHERAL_NOT_FOUND_MAX_ATTEMPTS)
        watchManager.watches.first { watches -> watches.any { it.connectionFailureInfo == gaveUp } }
        delay(1.minutes)
        assertEquals(0, totalConnections)
        assertEquals(emptyList<String>(), removedKnownWatches)

        watchManager.requestConnection(identifier)
        watchManager.watches.first { totalConnections >= 1 && it.any { it is ConnectingPebbleDevice } }
    }
}
