package io.rebble.libpebblecommon.di

import io.rebble.libpebblecommon.chat.ChatHistory
import io.rebble.libpebblecommon.chat.ChatImages
import io.rebble.libpebblecommon.chat.ChatManager
import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import io.rebble.libpebblecommon.BleConfigFlow
import io.rebble.libpebblecommon.ErrorTracker
import io.rebble.libpebblecommon.Housekeeping
import io.rebble.libpebblecommon.LibPebbleAnalytics
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleConfigFlow
import io.rebble.libpebblecommon.LibPebbleConfigHolder
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.NotificationConfigFlow
import io.rebble.libpebblecommon.RealLibPebbleAnalytics
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.calendar.PhoneCalendarSyncer
import io.rebble.libpebblecommon.calls.MissedCallSyncer
import io.rebble.libpebblecommon.connection.AnalyticsEvents
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.connection.ConnectionFailureHandler
import io.rebble.libpebblecommon.connection.Contacts
import io.rebble.libpebblecommon.connection.CreatePlatformIdentifier
import io.rebble.libpebblecommon.connection.LegacyBtClassicMigrator
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.LibPebble3
import io.rebble.libpebblecommon.connection.Negotiator
import io.rebble.libpebblecommon.connection.NotificationApps
import io.rebble.libpebblecommon.connection.PebbleBleIdentifier
import io.rebble.libpebblecommon.connection.PebbleBtClassicIdentifier
import io.rebble.libpebblecommon.connection.PebbleConnector
import io.rebble.libpebblecommon.connection.PebbleDeviceFactory
import io.rebble.libpebblecommon.connection.PebbleIdentifier
import io.rebble.libpebblecommon.connection.PebbleProtocolHandler
import io.rebble.libpebblecommon.connection.PebbleProtocolRunner
import io.rebble.libpebblecommon.connection.PebbleProtocolStreams
import io.rebble.libpebblecommon.connection.PebbleSocketIdentifier
import io.rebble.libpebblecommon.connection.PlatformIdentifier
import io.rebble.libpebblecommon.connection.RealConnectionFailureHandler
import io.rebble.libpebblecommon.connection.RealCreatePlatformIdentifier
import io.rebble.libpebblecommon.connection.RealPebbleConnector
import io.rebble.libpebblecommon.connection.RealPebbleProtocolHandler
import io.rebble.libpebblecommon.connection.RealScanning
import io.rebble.libpebblecommon.connection.RequestSync
import io.rebble.libpebblecommon.connection.Scanning
import io.rebble.libpebblecommon.connection.Timeline
import io.rebble.libpebblecommon.connection.TokenProvider
import io.rebble.libpebblecommon.connection.TransportConnector
import io.rebble.libpebblecommon.connection.WatchConnector
import io.rebble.libpebblecommon.connection.WatchManager
import io.rebble.libpebblecommon.connection.WatchPrefs
import io.rebble.libpebblecommon.connection.Watches
import io.rebble.libpebblecommon.connection.WebServices
import io.rebble.libpebblecommon.connection.bt.BluetoothStateProvider
import io.rebble.libpebblecommon.connection.bt.RealBluetoothStateProvider
import io.rebble.libpebblecommon.connection.bt.ble.pebble.BatteryWatcher
import io.rebble.libpebblecommon.connection.bt.ble.pebble.ConnectionParams
import io.rebble.libpebblecommon.connection.bt.ble.pebble.ConnectivityWatcher
import io.rebble.libpebblecommon.connection.bt.ble.pebble.Mtu
import io.rebble.libpebblecommon.connection.bt.ble.pebble.PebbleBle
import io.rebble.libpebblecommon.connection.bt.ble.pebble.PebblePairing
import io.rebble.libpebblecommon.connection.bt.ble.pebble.PpogClient
import io.rebble.libpebblecommon.connection.bt.ble.pebble.PpogPacketSenderProxy
import io.rebble.libpebblecommon.connection.bt.ble.pebble.PpogServer
import io.rebble.libpebblecommon.connection.bt.ble.pebble.PreConnectScanner
import io.rebble.libpebblecommon.connection.bt.ble.ppog.PPoG
import io.rebble.libpebblecommon.connection.bt.ble.ppog.PPoGPacketSender
import io.rebble.libpebblecommon.connection.bt.ble.ppog.PPoGStream
import io.rebble.libpebblecommon.connection.bt.ble.transport.GattConnector
import io.rebble.libpebblecommon.connection.bt.ble.transport.GattServerManager
import io.rebble.libpebblecommon.connection.bt.ble.transport.bleScanner
import io.rebble.libpebblecommon.connection.bt.ble.transport.impl.KableGattConnector
import io.rebble.libpebblecommon.connection.bt.classic.pebble.PebbleBtClassic
import io.rebble.libpebblecommon.connection.qemu.QemuTransport
import io.rebble.libpebblecommon.connection.devconnection.CloudpebbleProxyProtocolVersion
import io.rebble.libpebblecommon.connection.devconnection.DevConnectionCloudpebbleProxy
import io.rebble.libpebblecommon.connection.devconnection.DevConnectionManager
import io.rebble.libpebblecommon.connection.devconnection.DevConnectionResumer
import io.rebble.libpebblecommon.connection.devconnection.DevConnectionServer
import io.rebble.libpebblecommon.connection.endpointmanager.AppFetchProvider
import io.rebble.libpebblecommon.connection.endpointmanager.AppOrderManager
import io.rebble.libpebblecommon.connection.endpointmanager.CompanionAppLifecycleManager
import io.rebble.libpebblecommon.connection.endpointmanager.DebugPebbleProtocolSender
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdater
import io.rebble.libpebblecommon.connection.endpointmanager.LanguagePackInstaller
import io.rebble.libpebblecommon.connection.endpointmanager.LastFirmwareUpdateStates
import io.rebble.libpebblecommon.connection.endpointmanager.PendingFirmwareInstalls
import io.rebble.libpebblecommon.connection.endpointmanager.RealFirmwareUpdater
import io.rebble.libpebblecommon.connection.endpointmanager.RealLanguagePackInstaller
import io.rebble.libpebblecommon.voice.AudioFrameDecoder
import io.rebble.libpebblecommon.voice.SpeexAudioFrameDecoder
import io.rebble.libpebblecommon.connection.endpointmanager.audio.VoiceSessionManager
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.BlobDB
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.BlobDbDaos
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.RealTimeProvider
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.TimeProvider
import io.rebble.libpebblecommon.connection.endpointmanager.musiccontrol.MusicControlManager
import io.rebble.libpebblecommon.connection.endpointmanager.phonecontrol.PhoneControlManager
import io.rebble.libpebblecommon.connection.endpointmanager.putbytes.PutBytesSession
import io.rebble.libpebblecommon.connection.endpointmanager.timeline.ActionOverrides
import io.rebble.libpebblecommon.connection.endpointmanager.timeline.TimelineActionManager
import io.rebble.libpebblecommon.contacts.PhoneContactsSyncer
import io.rebble.libpebblecommon.database.BlobDbDatabaseManager
import io.rebble.libpebblecommon.database.Database
import io.rebble.libpebblecommon.database.RealBlobDbDatabaseManager
import io.rebble.libpebblecommon.database.dao.HealthSettingsEntryRealDao
import io.rebble.libpebblecommon.database.dao.LockerEntryRealDao
import io.rebble.libpebblecommon.database.dao.NotificationAppRealDao
import io.rebble.libpebblecommon.database.dao.RealWatchPrefs
import io.rebble.libpebblecommon.database.dao.TimelineNotificationRealDao
import io.rebble.libpebblecommon.database.entity.HealthSettingsEntryDao
import io.rebble.libpebblecommon.database.entity.LockerEntryDao
import io.rebble.libpebblecommon.database.entity.NotificationAppItemDao
import io.rebble.libpebblecommon.database.entity.TimelineNotificationDao
import io.rebble.libpebblecommon.database.getRoomDatabase
import io.rebble.libpebblecommon.datalogging.Datalogging
import io.rebble.libpebblecommon.datalogging.HealthDataProcessor
import io.rebble.libpebblecommon.health.Health
import io.rebble.libpebblecommon.js.HttpInterceptorManager
import io.rebble.libpebblecommon.js.InjectedPKJSHttpInterceptors
import io.rebble.libpebblecommon.js.JsTokenUtil
import io.rebble.libpebblecommon.js.RemoteTimelineEmulator
import io.rebble.libpebblecommon.js.createHttpClient
import io.rebble.libpebblecommon.imaging.ImagingService
import io.rebble.libpebblecommon.locker.AppFileReader
import io.rebble.libpebblecommon.locker.Locker
import io.rebble.libpebblecommon.locker.LockerPBWCache
import io.rebble.libpebblecommon.locker.StaticLockerPBWCache
import io.rebble.libpebblecommon.locker.WebSyncManagerProvider
import io.rebble.libpebblecommon.metadata.WatchColor
import io.rebble.libpebblecommon.notification.ContactsApi
import io.rebble.libpebblecommon.notification.NotificationApi
import io.rebble.libpebblecommon.notification.RespectDoNotDisturbMigrator
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.plugin.JsPluginFactory
import io.rebble.libpebblecommon.plugin.CalendarPlugin
import io.rebble.libpebblecommon.plugin.FindMyPhonePlugin
import io.rebble.libpebblecommon.plugin.PhoneStatePlugin
import io.rebble.libpebblecommon.permissions.AppDataUsage
import io.rebble.libpebblecommon.permissions.AppDataUsageApi
import io.rebble.libpebblecommon.permissions.AppPermissions
import io.rebble.libpebblecommon.permissions.DataUsageRecorder
import io.rebble.libpebblecommon.permissions.RunningApps
import io.rebble.libpebblecommon.permissions.InstalledApps
import io.rebble.libpebblecommon.permissions.LockerInstalledApps
import io.rebble.libpebblecommon.plugin.PlatformPlugins
import io.rebble.libpebblecommon.plugin.NativePlugin
import io.rebble.libpebblecommon.plugin.LockerPluginLoader
import io.rebble.libpebblecommon.plugin.PluginOAuthApi
import io.rebble.libpebblecommon.plugin.PluginActionLog
import io.rebble.libpebblecommon.plugin.PluginActionLogApi
import io.rebble.libpebblecommon.plugin.PluginActionRecorder
import io.rebble.libpebblecommon.plugin.PluginClient
import io.rebble.libpebblecommon.plugin.PluginLogs
import io.rebble.libpebblecommon.plugin.PluginRegistry
import io.rebble.libpebblecommon.plugin.PluginSources
import io.rebble.libpebblecommon.plugin.files.PluginFileAccess
import io.rebble.libpebblecommon.plugin.files.PluginFileSystem
import io.rebble.libpebblecommon.plugin.files.platformPluginFileSystem
import io.rebble.libpebblecommon.plugin.WatchStatePlugin
import io.rebble.libpebblecommon.plugin.WatchSettingsPlugin
import io.rebble.libpebblecommon.services.ChatHistoryService
import io.rebble.libpebblecommon.services.AppFetchService
import io.rebble.libpebblecommon.services.AppReorderService
import io.rebble.libpebblecommon.services.AudioStreamService
import io.rebble.libpebblecommon.services.DataLoggingService
import io.rebble.libpebblecommon.services.GetBytesService
import io.rebble.libpebblecommon.services.HealthService
import io.rebble.libpebblecommon.services.LogDumpService
import io.rebble.libpebblecommon.services.MusicService
import io.rebble.libpebblecommon.services.PhoneControlService
import io.rebble.libpebblecommon.services.PutBytesService
import io.rebble.libpebblecommon.services.ScreenshotService
import io.rebble.libpebblecommon.services.SystemService
import io.rebble.libpebblecommon.services.VoiceService
import io.rebble.libpebblecommon.services.app.AppRunStateService
import io.rebble.libpebblecommon.services.appmessage.AppMessageService
import io.rebble.libpebblecommon.services.blobdb.BlobDBService
import io.rebble.libpebblecommon.services.blobdb.TimelineService
import io.rebble.libpebblecommon.time.createTimeChanged
import io.rebble.libpebblecommon.timeline.TimelineApi
import io.rebble.libpebblecommon.util.PrivateLogger
import io.rebble.libpebblecommon.voice.TranscriptionProvider
import io.rebble.libpebblecommon.weather.WeatherManager
import io.rebble.libpebblecommon.web.FirmwareDownloader
import io.rebble.libpebblecommon.web.FirmwareUpdateManager
import io.rebble.libpebblecommon.web.RealFirmwareUpdateManager
import io.rebble.libpebblecommon.web.WebSyncManager
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import org.koin.core.Koin
import org.koin.core.component.KoinComponent
import org.koin.core.module.Module
import org.koin.core.module.dsl.scopedOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.scope.Scope
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal data class ConnectionScopeProperties(
    val identifier: PebbleIdentifier,
    val scope: ConnectionCoroutineScope,
    val platformIdentifier: PlatformIdentifier,
    val color: WatchColor,
)

internal interface ConnectionAnalyticsLogger {
    fun logEvent(name: String, props: Map<String, String>? = null)
}

internal class RealConnectionAnalyticsLogger(
    private val connectionProps: ConnectionScopeProperties,
    private val analytics: LibPebbleAnalytics,
) : ConnectionAnalyticsLogger {
    override fun logEvent(
        name: String,
        props: Map<String, String>?,
    ) {
        analytics.logWatchEvent(connectionProps.color, "watch.$name", props)
    }
}

internal fun LibPebbleAnalytics.logWatchEvent(
    color: WatchColor,
    name: String,
    props: Map<String, String>? = null,
) {
    logEvent(
        "watch.$name", (props ?: emptyMap()) +
                mapOf(
                    "color" to color.jsName,
                    "platform" to color.platform.name,
                )
    )
}

internal interface ConnectionScope {
    val identifier: PebbleIdentifier
    val pebbleConnector: PebbleConnector
    fun close()
    val closed: AtomicBoolean
    val firmwareUpdateManager: FirmwareUpdateManager
    val firmwareUpdater: FirmwareUpdater
    val batteryWatcher: BatteryWatcher
    val analyticsLogger: ConnectionAnalyticsLogger
    val usingBtClassic: Boolean
    val languagePackInstaller: LanguagePackInstaller
}

internal class RealConnectionScope(
    private val koinScope: Scope,
    override val identifier: PebbleIdentifier,
    private val coroutineScope: ConnectionCoroutineScope,
    private val uuid: Uuid,
    override val closed: AtomicBoolean = AtomicBoolean(false),
    override val firmwareUpdateManager: FirmwareUpdateManager,
) : ConnectionScope {
    override val pebbleConnector: PebbleConnector = koinScope.get()
    override val firmwareUpdater: FirmwareUpdater = koinScope.get()
    override val batteryWatcher: BatteryWatcher = koinScope.get()
    override val analyticsLogger: ConnectionAnalyticsLogger = koinScope.get()
    override val usingBtClassic: Boolean = identifier is PebbleBtClassicIdentifier
    override val languagePackInstaller: LanguagePackInstaller = koinScope.get()

    override fun close() {
        Logger.d("close ConnectionScope: $koinScope / $uuid")
        coroutineScope.cancel()
        koinScope.close()
    }
}

internal data class PlatformConfig(
    val syncNotificationApps: Boolean,
)

internal interface ConnectionScopeFactory {
    fun createScope(props: ConnectionScopeProperties): ConnectionScope
}

internal class RealConnectionScopeFactory(private val koin: Koin) : ConnectionScopeFactory {
    override fun createScope(props: ConnectionScopeProperties): ConnectionScope {
        val uuid = Uuid.random()
        val scope =
            koin.createScope<ConnectionScope>("${props.identifier.asString}-$uuid", props)
        Logger.d("scope: $scope / $uuid")
        return RealConnectionScope(
            koinScope = scope,
            identifier = props.identifier,
            coroutineScope = props.scope,
            uuid = uuid,
            firmwareUpdateManager = scope.get(),
        )
    }
}

/**
 * Essentially, GlobalScope for libpebble. Use this everywhere that would otherwise use GlobalScope.
 */
internal class LibPebbleCoroutineScope internal constructor(override val coroutineContext: CoroutineContext) : CoroutineScope

/**
 * Per-connection coroutine scope, torn down when the connection ends.
 */
internal class ConnectionCoroutineScope internal constructor(override val coroutineContext: CoroutineContext) : CoroutineScope

/**
 * Lazy/provider for when we need to get out of a circular dependency.
 */
internal class HackyProvider<T>(val getter: () -> T) {
    fun get(): T = getter()
}

internal expect val platformModule: Module

internal val CommonPhoneCapabilities: Set<ProtocolCapsFlag> = setOf(
    ProtocolCapsFlag.SupportsAppRunStateProtocol,
    ProtocolCapsFlag.SupportsInfiniteLogDump,
//    ProtocolCapsFlag.SupportsLocalization,
    ProtocolCapsFlag.SupportsAppDictation,
    ProtocolCapsFlag.Supports8kAppMessage,
    ProtocolCapsFlag.SupportsSettingsSync,
//    ProtocolCapsFlag.SupportsHealthInsights,
//    ProtocolCapsFlag.SupportsUnreadCoreDump,
    ProtocolCapsFlag.SupportsWeatherApp,
//    ProtocolCapsFlag.SupportsRemindersApp,
//    ProtocolCapsFlag.SupportsWorkoutApp,
//    ProtocolCapsFlag.SupportsSmoothFwInstallProgress,
//    ProtocolCapsFlag.SupportsFwUpdateAcrossDisconnection,
)

// https://insert-koin.io/docs/reference/koin-core/context-isolation/
private object LibPebbleKoinContext {
    private val koinApp = koinApplication()
    val koin = koinApp.koin
}

internal interface LibPebbleKoinComponent : KoinComponent {
    override fun getKoin(): Koin = LibPebbleKoinContext.koin
}

internal fun initKoin(
    defaultConfig: LibPebbleConfig,
    webServices: WebServices,
    appContext: AppContext,
    tokenProvider: TokenProvider,
    proxyTokenProvider: StateFlow<String?>,
    transcriptionProvider: TranscriptionProvider,
    injectedPKJSHttpInterceptors: InjectedPKJSHttpInterceptors,
    pluginOAuthApi: PluginOAuthApi? = null,
    strings: StateFlow<LibPebbleStrings>,
): Koin {
    val koin = LibPebbleKoinContext.koin
    val libPebbleScope = LibPebbleCoroutineScope(CoroutineName("libpebble3"))
    koin.loadModules(
        listOf(
            module {
                includes(platformModule, pkjsPlatformModule)

                single { LibPebbleConfigHolder(defaultValue = defaultConfig, get(), get()) }
                single { LibPebbleConfigFlow(get<LibPebbleConfigHolder>().config) }
                single { WatchConfigFlow(get<LibPebbleConfigHolder>().config) }
                single { LibPebbleStringsFlow(strings) }
                single { BleConfigFlow(get<LibPebbleConfigHolder>().config) }
                single { NotificationConfigFlow(get<LibPebbleConfigHolder>().config) }

                single { Settings() }
                single { appContext }
                single { webServices }
                single { tokenProvider }
                single { transcriptionProvider }
                singleOf(::SpeexAudioFrameDecoder) bind AudioFrameDecoder::class
                single { injectedPKJSHttpInterceptors }
                single { getRoomDatabase(get(), get()) }
                singleOf(::StaticLockerPBWCache) bind LockerPBWCache::class
                singleOf(::PebbleDeviceFactory)
                single { get<Database>().knownWatchDao() }
                single { get<Database>().lockerEntryDao() } binds arrayOf(LockerEntryDao::class, LockerEntryRealDao::class)
                single { get<Database>().notificationAppDao() } binds arrayOf(NotificationAppItemDao::class, NotificationAppRealDao::class)
                single { get<Database>().timelineNotificationDao() } binds arrayOf(TimelineNotificationDao::class, TimelineNotificationRealDao::class)
                single { get<Database>().timelinePinDao() }
                single { get<Database>().timelineReminderDao() }
                single { get<Database>().calendarDao() }
                single { get<Database>().healthSettingsDao() } binds arrayOf(HealthSettingsEntryDao::class, HealthSettingsEntryRealDao::class)
                single { get<Database>().lockerAppPermissionDao() }
                single { get<Database>().appDataUsageDao() }
                single { get<Database>().pluginActionLogDao() }
                single { get<Database>().notificationsDao() }
                single { get<Database>().contactDao() }
                single { get<Database>().vibePatternDao() }
                single { get<Database>().notificationRuleDao() }
                single { get<Database>().healthDao() }
                single { get<Database>().healthStatDao() }
                singleOf(::HealthDataProcessor)
                single { get<Database>().watchPrefDao() }
                single { get<Database>().weatherAppDao() }
                single { get<Database>().appPrefsDao() }
                single { get<Database>().chatContactDao() }
                single { get<Database>().chatRepliesDao() }
                single { get<Database>().chatNetworkDao() }
                single { get<Database>().chatThreadDao() }
                single { get<Database>().chatMessageDao() }
                singleOf(::ChatManager)
                singleOf(::ChatImages)
                single { ChatHistory(get(), get(), get(), get(), getAll(), get(), get(), get(), get()) }
                singleOf(::LegacyBtClassicMigrator)
                singleOf(::RespectDoNotDisturbMigrator)
                singleOf(::WatchManager) binds arrayOf(WatchConnector::class, Watches::class)
                single { bleScanner(get()) }
                singleOf(::RealScanning) bind Scanning::class
                single { libPebbleScope }
                singleOf(::Locker)
                single<AppFileReader> { get<Locker>() }
                singleOf(::PrivateLogger)
                singleOf(::Housekeeping)
                singleOf(::RemoteTimelineEmulator)
                singleOf(::WeatherManager)
                single { HttpInterceptorManager(get<RemoteTimelineEmulator>(), get<InjectedPKJSHttpInterceptors>(), get()) }
                singleOf(::RealWatchPrefs) bind WatchPrefs::class
                singleOf(::WebSyncManager) bind RequestSync::class
                singleOf(::TimelineApi) bind Timeline::class
                single { WebSyncManagerProvider { get() } }
                single { createTimeChanged(get()) }
                single {
                    LibPebble3(
                        get(),
                        get(),
                        get(),
                        get(), // lockerPluginLoader
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                        get(),
                    )
                } bind LibPebble::class
                single { RealConnectionScopeFactory(koin) } bind ConnectionScopeFactory::class
                singleOf(::RealCreatePlatformIdentifier) bind CreatePlatformIdentifier::class
                singleOf(::GattServerManager)
                singleOf(::NotificationApi) bind NotificationApps::class
                singleOf(::RealBluetoothStateProvider) bind BluetoothStateProvider::class
                singleOf(::RealTimeProvider) bind TimeProvider::class
                singleOf(::DevConnectionServer)
                singleOf(::DevConnectionResumer)
                singleOf(::RealBlobDbDatabaseManager) bind BlobDbDatabaseManager::class
                single {
                    DevConnectionCloudpebbleProxy(
                        libPebble = get(),
                        lastStates = get(),
                        url = "wss://cloudpebble-proxy.repebble.com/device-v2",
                        protocolVersion = CloudpebbleProxyProtocolVersion.V2,
                        scope = get(),
                        token = proxyTokenProvider
                    )
                }
                single { createHttpClient() }
                factory { HackyProvider { get<Scanning>() } }
                factory<Clock> { Clock.System }
                factory<kotlin.time.Clock> { kotlin.time.Clock.System }
                singleOf(::BlobDbDaos)
                singleOf(::ActionOverrides)
                singleOf(::PhoneCalendarSyncer)
                singleOf(::MissedCallSyncer)
                singleOf(::PhoneStatePlugin)
                singleOf(::CalendarPlugin)
                singleOf(::WatchSettingsPlugin)
                singleOf(::WatchStatePlugin)
                singleOf(::FindMyPhonePlugin)
                single<Set<NativePlugin>> {
                    setOf(
                        get<PhoneStatePlugin>(),
                        get<CalendarPlugin>(),
                        get<WatchSettingsPlugin>(),
                        get<WatchStatePlugin>(),
                        get<FindMyPhonePlugin>(),
                    ) + get<PlatformPlugins>().plugins
                }
                singleOf(::PluginRegistry)
                singleOf(::RunningApps)
                singleOf(::LockerInstalledApps) bind InstalledApps::class
                singleOf(::AppPermissions)
                singleOf(::AppDataUsage) binds arrayOf(DataUsageRecorder::class, AppDataUsageApi::class)
                singleOf(::PluginActionLog) binds arrayOf(PluginActionRecorder::class, PluginActionLogApi::class)
                singleOf(::PluginClient)
                single<PluginFileSystem> { platformPluginFileSystem(get(), get()) }
                singleOf(::PluginFileAccess)
                singleOf(::PluginLogs)
                single {
                    PluginSources(
                        get(),
                        { get<AppPermissions>().subjectOf(it) },
                        { app, permission -> get<AppPermissions>().callerKeys(app, permission) },
                        { caller, plugin, request ->
                            get<PluginClient>().observe(caller, plugin, request.category, request.item, request.properties, request.iconPixelSize, request.limit)
                        },
                    )
                }
                single { JsPluginFactory(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), pluginOAuthApi) }
                singleOf(::LockerPluginLoader)
                singleOf(::FirmwareDownloader)
                singleOf(::PendingFirmwareInstalls)
                singleOf(::LastFirmwareUpdateStates)
                singleOf(::JsTokenUtil)
                singleOf(::Datalogging)
                singleOf(::Health)
                singleOf(::ErrorTracker)
                singleOf(::RealConnectionFailureHandler) bind ConnectionFailureHandler::class
                singleOf(::PhoneContactsSyncer)
                singleOf(::ContactsApi) bind Contacts::class
                singleOf(::RealLibPebbleAnalytics) binds arrayOf(
                    LibPebbleAnalytics::class,
                    AnalyticsEvents::class
                )
                factory {
                    Json {
                        // Important that everything uses this - otherwise future additions to web apis will
                        // crash the app.
                        ignoreUnknownKeys = true
                    }
                }

                scope<ConnectionScope> {
                    // Params
                    scoped { get<ConnectionScopeProperties>().scope }
                    scoped { get<ConnectionScopeProperties>().identifier }
                    scoped { get<ConnectionScopeProperties>().identifier as PebbleBleIdentifier }
                    scoped { get<ConnectionScopeProperties>().identifier as PebbleBtClassicIdentifier }
                    scoped { get<ConnectionScopeProperties>().identifier as PebbleSocketIdentifier }
                    scoped { get<ConnectionScopeProperties>().platformIdentifier as PlatformIdentifier.BlePlatformIdentifier }

                    // Connection
                    scopedOf(::KableGattConnector)
                    scopedOf(::PebbleBle)
                    scopedOf(::PebbleBtClassic)
                    scopedOf(::QemuTransport)
                    scopedOf(::RealConnectionAnalyticsLogger) bind ConnectionAnalyticsLogger::class
                    scoped<GattConnector> {
                        when (val id = get<PebbleIdentifier>()) {
                            is PebbleBleIdentifier -> get<KableGattConnector>()
                            is PebbleBtClassicIdentifier -> error("BT Classic does not use GATT: $id")
                            else -> error("GATT not implemented for: $id")
                        }
                    }
                    scoped<TransportConnector> {
                        when (val id = get<PebbleIdentifier>()) {
                            is PebbleBleIdentifier -> get<PebbleBle>()
                            is PebbleBtClassicIdentifier -> get<PebbleBtClassic>()
                            is PebbleSocketIdentifier -> get<QemuTransport>()
                            else -> error("Transport not implemented for: $id")
                        }
                    }
                    scoped {
                        // We ran out of helper function overloads with enough params...
                        RealPebbleConnector(
                            get(), get(), get(),
                            get(), get(), get(),
                            get(), get(), get(),
                            get(), get(), get(),
                            get(), get(), get(),
                            get(), get(), get(),
                            get(), get(), get(),
                            get(), get(), get(),
                            get(), get(), get(),
                            get(), get(), get(), get(), get(), get(),
                            get(), get(), get(),
                        )
                    } bind PebbleConnector::class
                    scopedOf(::PebbleProtocolRunner)
                    scopedOf(::Negotiator)
                    scoped { PebbleProtocolStreams() }
                    scopedOf(::PPoG)
                    scoped { PPoGStream() }
                    scopedOf(::PpogClient)
                    scopedOf(::PpogServer)
                    scopedOf(::PpogPacketSenderProxy) bind PPoGPacketSender::class
                    scopedOf(::ConnectionParams)
                    scopedOf(::Mtu)
                    scopedOf(::ConnectivityWatcher)
                    scopedOf(::BatteryWatcher)
                    scopedOf(::PebblePairing)
                    scopedOf(::RealPebbleProtocolHandler) bind PebbleProtocolHandler::class
                    scopedOf(::PreConnectScanner)

                    // Services
                    scopedOf(::SystemService)
                    scopedOf(::AppRunStateService)
                    scopedOf(::PutBytesService)
                    scopedOf(::BlobDBService)
                    scopedOf(::AppFetchService)
                    scopedOf(::TimelineService)
                    scopedOf(::AppMessageService)
                    scopedOf(::DataLoggingService)
                    scopedOf(::LogDumpService)
                    scopedOf(::GetBytesService)
                    scopedOf(::PhoneControlService)
                    scopedOf(::MusicService)
                    scopedOf(::ImagingService)
                    scopedOf(::ChatHistoryService)
                    scopedOf(::ScreenshotService)
                    scopedOf(::VoiceService)
                    scopedOf(::AudioStreamService)
                    scopedOf(::AppReorderService)
                    scopedOf(::HealthService)

                    // Endpoint Managers
                    scopedOf(::PutBytesSession)
                    scoped { get<TransportConnector>().disconnected }
                    scopedOf(::RealFirmwareUpdater) bind FirmwareUpdater::class
                    scopedOf(::TimelineActionManager)
                    scopedOf(::AppFetchProvider)
                    scopedOf(::DebugPebbleProtocolSender)
                    scopedOf(::CompanionAppLifecycleManager)
                    scopedOf(::BlobDB)
                    scopedOf(::PhoneControlManager)
                    scopedOf(::MusicControlManager)
                    scopedOf(::AppOrderManager)
                    scopedOf(::RealLanguagePackInstaller) bind LanguagePackInstaller::class
                    scopedOf(::RealFirmwareUpdateManager) bind FirmwareUpdateManager::class
                    scoped {
                        DevConnectionManager(
                            transport = get<WatchConfigFlow>().flow.map {
                                if (it.watchConfig.lanDevConnection) {
                                    get<DevConnectionServer>()
                                } else {
                                    get<DevConnectionCloudpebbleProxy>()
                                }
                            }.distinctUntilChanged(),
                            lanServer = get<DevConnectionServer>(),
                            identifier = get(),
                            protocolHandler = get(),
                            companionAppLifecycleManager = get(),
                            pluginLogs = get(),
                            resumer = get(),
                            scope = get(),
                        )
                    }
                    scopedOf(::VoiceSessionManager)


                    // TODO we ccoouulllddd scope this further to inject more things that we still
                    //  pass in as args
                    //  - transport connected = has connected gatt client
                    //  - fully connected = has WatchInfo (more useful)
                }
            }
        )
    )
    return koin
}
