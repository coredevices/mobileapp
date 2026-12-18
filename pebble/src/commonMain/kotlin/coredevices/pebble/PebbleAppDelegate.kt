package coredevices.pebble

import co.touchlab.kermit.Logger
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.firmware_update_watch_result_starting
import com.russhwolf.settings.Settings
import coredevices.analytics.CoreAnalytics
import coredevices.analytics.heartbeatWatchConnectGoalName
import coredevices.analytics.heartbeatWatchConnectedName
import coredevices.database.WeatherLocationDao
import coredevices.database.insertDefaultWeatherLocationOnce
import coredevices.firestore.UsersDao
import coredevices.pebble.firmware.BatteryChargedNotifier
import coredevices.pebble.firmware.FIRMWARE_UPDATE_NOW_WATCH_ACTION
import coredevices.pebble.firmware.FirmwareUpdateUiTracker
import coredevices.pebble.services.AppstoreSourceInitializer
import coredevices.pebble.services.BundledAppMigration
import coredevices.pebble.services.LanguagePackRepository
import coredevices.pebble.services.AnalyticsHeartbeatQueue
import coredevices.pebble.services.MemfaultChunkQueue
import coredevices.pebble.services.PebbleWebServices
import coredevices.pebble.weather.WeatherFetcher
import coredevices.pebble.weather.WeatherPlugin
import coredevices.pebble.plugin.PreferencesPlugin
import coredevices.util.AppResumed
import coredevices.util.DoneInitialOnboarding
import coredevices.util.PermissionRequester
import coredevices.util.setWatchNotificationActionHandler
import coredevices.pebble.permissions.PermissionRequestNotifier
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.crashlytics.crashlytics
import io.rebble.libpebblecommon.connection.BleDiscoveredPebbleDevice
import io.rebble.libpebblecommon.connection.CommonConnectedDevice
import io.rebble.libpebblecommon.connection.ConnectedPebble
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.ConnectedPebbleDeviceInRecovery
import io.rebble.libpebblecommon.connection.ConnectingPebbleDevice
import io.rebble.libpebblecommon.connection.KnownPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.PebbleDevice
import io.rebble.libpebblecommon.connection.Plugins
import io.rebble.libpebblecommon.metadata.WatchHardwarePlatform
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.io.files.Path
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

class PebbleAppDelegate(
    private val libPebble: LibPebble,
    private val firmwareUpdateUiTracker: FirmwareUpdateUiTracker,
    private val permissionsRequester: PermissionRequester,
    private val appResumed: AppResumed,
    private val doneInitialOnboarding: DoneInitialOnboarding,
    private val analytics: CoreAnalytics,
    private val clock: Clock,
    private val weatherLocationDao: WeatherLocationDao,
    private val settings: Settings,
    private val appstoreSourceInitializer: AppstoreSourceInitializer,
    private val usersDao: UsersDao,
    private val platform: Platform,
    private val memfaultChunkQueue: MemfaultChunkQueue,
    private val analyticsHeartbeatQueue: AnalyticsHeartbeatQueue,
    private val pebbleWebServices: PebbleWebServices,
    private val batteryChargedNotifier: BatteryChargedNotifier,
    private val weatherFetcher: WeatherFetcher,
    private val plugins: Plugins,
    private val weatherPlugin: WeatherPlugin,
    private val preferencesPlugin: PreferencesPlugin,
    private val permissionRequestNotifier: PermissionRequestNotifier,
    private val bundledAppMigration: BundledAppMigration,
    private val languagePackRepository: LanguagePackRepository,
    private val libPebbleStringsLoader: LibPebbleStringsLoader,
) {
    private val logger = Logger.withTag("PebbleAppDelegate")

    fun init() {
        logger.d { "init()" }
        plugins.registerPlugin(weatherPlugin)
        plugins.registerPlugin(preferencesPlugin)
        memfaultChunkQueue.startProcessing(GlobalScope)
        analyticsHeartbeatQueue.startProcessing(GlobalScope)
        permissionsRequester.init()
        libPebble.setWatchNotificationActionHandler(
            FIRMWARE_UPDATE_NOW_WATCH_ACTION,
            successTitle = { getString(Res.string.firmware_update_watch_result_starting) },
        ) { identifier ->
            firmwareUpdateUiTracker.updateWatchNow(libPebble, requireNotNull(identifier))
        }
        permissionRequestNotifier.registerWatchActions()
        if (platform == Platform.Android) {
            // We need to init on android synchronously, so that koin graph is ready when e.g.
            // notification listener is created.
            // iOS waits until onboarding is done (see below)
            libPebble.init()
        }
        GlobalScope.launch {
            languagePackRepository.init()
        }
        libPebbleStringsLoader.init()
        GlobalScope.launch {
            appstoreSourceInitializer.initAppstoreSourcesDB()
            weatherLocationDao.insertDefaultWeatherLocationOnce(settings)
            // Don't initialize everything if the user just started the app for the first time and
            // hasn't gone through onboarding yet - it would create permission prompts on ios (we
            // want to control when those are shown).
            doneInitialOnboarding.doneInitialOnboarding.await()
            logger.d { "actually initializing libpebble.." }
            if (platform == Platform.IOS) {
                libPebble.init()
            }
            permissionRequestNotifier.init()
            bundledAppMigration.init()
            if (platform == Platform.Android) {
                // Onboarding on Android grants BT permissions, which may have been missing when
                // libPebble.init() ran synchronously above. Kick off post-permission work now.
                libPebble.doStuffAfterPermissionsGranted()
            }
            GlobalScope.launch {
                usersDao.loginEvents.collect {
                    pebbleWebServices.fetchUserHearts()
                }
            }
            GlobalScope.launch {
                appResumed.appResumed.collect {
                    libPebble.doStuffAfterPermissionsGranted()
                    libPebble.updateTimeIfNeeded()
                    weatherFetcher.fetchIfNotFetchedYet()
                }
            }
            GlobalScope.launch {
                libPebble.analyticsEvents.collect {
                    analytics.logEvent(it.name, it.parameters)
                }
            }
            GlobalScope.launch {
                libPebble.heartbeatCounterIncrements.collect {
                    analytics.incrementHeartbeatCounter(it)
                }
            }
            GlobalScope.launch {
                libPebble.heartbeatDurations.collect {
                    analytics.recordHeartbeatDuration(it.name, it.duration)
                }
            }
            GlobalScope.launch {
                libPebble.watches.mapNotNull { watches ->
                    watches.maxByOrNull { if (it is KnownPebbleDevice) it.lastConnected.epochSeconds else 0 }
                }.filterIsInstance<KnownPebbleDevice>().distinctUntilChanged().collect { device ->
                    Firebase.crashlytics.setCustomKey("last_connected_serial", device.serial)
                    Firebase.crashlytics.setCustomKey(
                        "last_connected_watch_type",
                        device.watchType.revision
                    )
                    Firebase.crashlytics.setCustomKey(
                        "last_connected_watch_firmware",
                        device.runningFwVersion
                    )
                }
            }
            GlobalScope.launch {
                languagePackRepository.autoUpdate(libPebble.watches)
            }
            GlobalScope.launch {
                // Ticks so that the auto-update window opening is noticed.
                val ticks = flow {
                    while (true) {
                        emit(Unit)
                        delay(5.minutes)
                    }
                }
                combine(libPebble.watches, ticks) { watches, _ -> watches }.collect { watches ->
                    watches.filterIsInstance<CommonConnectedDevice>().forEach {
                        firmwareUpdateUiTracker.onConnectedWatch(it)
                    }
                }
            }
            GlobalScope.launch {
                libPebble.watches.collect { watches ->
                    watches.forEach { watch ->
                        if (watch is CommonConnectedDevice) {
                            usersDao.updateLastConnectedWatch(watch.serial)
                            batteryChargedNotifier.onBatteryLevel(
                                watch.identifier,
                                watch.displayName(),
                                watch.batteryLevel,
                            )
                        }
                    }
                    watches.groupBy { it.watchType() }.forEach { (watchType, watches) ->
                        if (watchType == null) {
                            return@forEach
                        }
                        val connected = watches.any { it.isConnected() }
                        analytics.logHeartbeatState(
                            heartbeatWatchConnectedName(watchType),
                            connected,
                            clock.now(),
                        )
                        val connectGoal = watches.any { it.hasConnectGoal() }
                        analytics.logHeartbeatState(
                            heartbeatWatchConnectGoalName(watchType),
                            connectGoal,
                            clock.now(),
                        )
                    }
                }
            }
            GlobalScope.launch {
                libPebble.watches.flatMapLatest { watches ->
                    val flows = watches.filterIsInstance<ConnectedPebble.PKJS>()
                        .map { it.currentPKJSSession }
                    combine(flows) { it.toList() }
                }.collect {
                    val activeSessions = it.filterNotNull()
                    Firebase.crashlytics.setCustomKey("active_pkjs_sessions", activeSessions.size)
                    logger.d { "Active PKJS sessions: ${activeSessions.size}" }
                    activeSessions.take(4).forEachIndexed { index, session ->
                        val uuid = session.uuid.toString()
                        Firebase.crashlytics.setCustomKey(
                            "pkjs_session_${index}_app_uuid",
                            uuid
                        )
                        Firebase.crashlytics.setCustomKey(
                            "pkjs_${uuid}_app",
                            session.appInfo.longName
                        )
                        Firebase.crashlytics.setCustomKey(
                            "pkjs_${uuid}_ready",
                            session.sessionIsReady
                        )
                        logger.d { "PKJS session ${index}: $uuid (${session.appInfo.longName}) is ready: ${session.sessionIsReady}" }
                    }
                }

            }
            GlobalScope.launch {
                libPebble.watches.collect { watches ->
                    val connected = watches.filterIsInstance<CommonConnectedDevice>().firstOrNull()
                    val lastConnectedSerial = if (connected != null) {
                        connected.serial
                    } else {
                        watches.filterIsInstance<KnownPebbleDevice>()
                            .maxByOrNull { it.lastConnected }?.serial
                    }
                    analytics.updateLastConnectedSerial(lastConnectedSerial)
                }
            }
        }
    }

    suspend fun getWatchLogs(): Path? {
        return libPebble.watchesOrEmpty().filterIsInstance<ConnectedPebble.Logs>().firstOrNull()
            ?.gatherLogs()
    }

    suspend fun getCoreDump(): Path? {
        return libPebble.watchesOrEmpty().filterIsInstance<ConnectedPebble.CoreDump>().firstOrNull()
            ?.getCoreDump(unread = false)
    }

    suspend fun getPKJSSessions(): String {
        val sessions = libPebble.watchesOrEmpty().filterIsInstance<ConnectedPebble.PKJS>()
            .mapNotNull { it.currentPKJSSession.value }
        return buildString {
            sessions.forEach {
                appendLine("PKJS Session: ${it.uuid}")
                appendLine("  App: ${it.appInfo.longName} (${it.appInfo.shortName})")
                appendLine("  Ready: ${it.sessionIsReady}")
                appendLine("  Device: ${it.device.watchInfo.serial} ${it.device.watchInfo.platform}")
                appendLine()
            }
        }
    }

    fun onAppResumed() {
        logger.d { "onAppResumed" }
        appResumed.onAppResumed()
    }

    suspend fun performBackgroundWork(scope: CoroutineScope) {
        val jobs = listOf(
            scope.launch {
                // TODO not suspending
                libPebble.checkForFirmwareUpdates(false)
            },
            scope.launch {
                libPebble.requestLockerSync().await()
            },
            scope.launch {
                memfaultChunkQueue.uploadPendingFromDb()
            },
            scope.launch {
                analyticsHeartbeatQueue.uploadPendingFromDb()
            },
            scope.launch {
                languagePackRepository.syncManifest()
            },
        )
        jobs.joinAll()
    }
}

fun PebbleDevice.watchType(): WatchHardwarePlatform? = when (this) {
    is KnownPebbleDevice -> watchType
    is BleDiscoveredPebbleDevice -> pebbleScanRecord.extendedInfo?.hardwarePlatform?.toUByte()
        ?.let {
            WatchHardwarePlatform.fromProtocolNumber(it)
        }

    else -> null
}

fun PebbleDevice.isConnected(): Boolean =
    this is ConnectedPebbleDevice || this is ConnectedPebbleDeviceInRecovery

fun PebbleDevice.hasConnectGoal(): Boolean = isConnected() || this is ConnectingPebbleDevice