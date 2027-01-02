package coredevices.pebble

import co.touchlab.kermit.Logger
import com.algolia.client.api.SearchClient
import com.viktormykhailiv.kmp.health.HealthManagerFactory
import coredevices.pebble.account.BootConfigProvider
import coredevices.pebble.account.FirestoreKnownWatchesDao
import coredevices.pebble.account.FirestoreKnownWatchesSync
import coredevices.pebble.account.FirestoreLocker
import coredevices.pebble.account.FirestoreLockerDao
import coredevices.pebble.account.LibPebbleLockerProxy
import coredevices.pebble.account.PebbleAccount
import coredevices.pebble.account.PebbleTokenProvider
import coredevices.pebble.account.PermissionDecisionSync
import coredevices.pebble.account.PermissionSettingsSync
import coredevices.pebble.account.RealBootConfigProvider
import coredevices.pebble.account.RealFirestoreKnownWatchesSync
import coredevices.pebble.account.RealFirestoreLocker
import coredevices.pebble.account.RealPebbleAccount
import coredevices.pebble.firmware.BatteryChargedNotifier
import coredevices.pebble.firmware.Cohorts
import coredevices.pebble.firmware.FirmwareUpdateCheck
import coredevices.pebble.firmware.FirmwareUpdateUiTracker
import coredevices.pebble.firmware.RealBatteryChargedNotifier
import coredevices.pebble.firmware.RealFirmwareUpdateUiTracker
import coredevices.pebble.firmware.postWatchFullyChargedNotification
import io.rebble.libpebblecommon.voice.SpeexAudioFrameDecoder
import coredevices.pebble.services.AppstoreCache
import coredevices.pebble.services.AppstoreService
import coredevices.pebble.services.AppstoreSourceInitializer
import coredevices.pebble.services.BundledAppMigration
import coredevices.pebble.services.EngDashOta
import coredevices.pebble.services.HybridTranscription
import coredevices.pebble.services.LanguagePackRepository
import coredevices.pebble.services.PluginSourceLoader
import coredevices.pebble.services.Memfault
import coredevices.pebble.services.AnalyticsHeartbeatQueue
import coredevices.pebble.services.AnalyticsIngest
import coredevices.pebble.services.ContactDeveloperApi
import coredevices.pebble.services.MemfaultChunkQueue
import coredevices.pebble.services.NullTranscriptionProvider
import coredevices.pebble.services.PebbleAccountProvider
import coredevices.pebble.services.PebbleBootConfigService
import coredevices.pebble.services.PebbleHttpClient
import coredevices.pebble.services.PebbleWebServices
import coredevices.pebble.services.RealAppstoreCache
import coredevices.pebble.services.RealPebbleWebServices
import coredevices.pebble.services.RebbleAsrService
import coredevices.pebble.services.RebbleAsrTranscription
import coredevices.pebble.services.STTRouter
import coredevices.pebble.ui.AppStoreCollectionScreenViewModel
import coredevices.pebble.ui.AppstoreSettingsScreenViewModel
import coredevices.pebble.ui.ContactsViewModel
import coredevices.pebble.ui.LockerAppViewModel
import coredevices.pebble.ui.LockerViewModel
import coredevices.pebble.ui.ModelManagementScreenViewModel
import coredevices.pebble.ui.NativeLockerAddUtil
import coredevices.pebble.ui.AppReplacements
import coredevices.pebble.ui.NotificationAppScreenViewModel
import coredevices.pebble.ui.NotificationAppsScreenViewModel
import coredevices.pebble.ui.NotificationScreenViewModel
import coredevices.pebble.ui.SharedLockerViewModel
import coredevices.pebble.ui.TopChartsViewModel
import coredevices.pebble.ui.HealthViewModel
import coredevices.pebble.ui.WatchHomeViewModel
import coredevices.pebble.ui.WatchOnboardingFinished
import coredevices.pebble.ui.WatchPrefsEditTarget
import coredevices.pebble.ui.WatchSettingsScreenViewModel
import coredevices.pebble.weather.OpenWeather25Interceptor
import coredevices.pebble.weather.TimeoutPlatformGeocoder
import coredevices.pebble.weather.WeatherFetcher
import coredevices.pebble.config.ConfigPageSessions
import coredevices.pebble.config.VisibleConfigPage
import coredevices.pebble.plugin.HostedPluginOAuthApi
import coredevices.pebble.weather.WeatherPlugin
import coredevices.pebble.plugin.PreferencesPlugin
import coredevices.pebble.weather.YahooWeatherInterceptor
import coredevices.pebble.permissions.PermissionRequestNotifier
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import dev.jordond.compass.geocoder.Geocoder
import dev.jordond.compass.geocoder.mobile.MobilePlatformGeocoder
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.rebble.libpebblecommon.BleConfig
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.NotificationConfig
import io.rebble.libpebblecommon.WatchConfig
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.HealthDataApi
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.LibPebble3
import io.rebble.libpebblecommon.connection.NotificationApps
import io.rebble.libpebblecommon.connection.Plugins
import io.rebble.libpebblecommon.plugin.PluginOAuthApi
import io.rebble.libpebblecommon.connection.TokenProvider
import io.rebble.libpebblecommon.connection.Weather
import io.rebble.libpebblecommon.connection.WebServices
import io.rebble.libpebblecommon.database.entity.LockerAppPermission
import io.rebble.libpebblecommon.js.InjectedPKJSHttpInterceptors
import io.rebble.libpebblecommon.permissions.PermissionDecisionRecord
import io.rebble.libpebblecommon.util.SystemGeolocation
import io.rebble.libpebblecommon.voice.AudioFrameDecoder
import io.rebble.libpebblecommon.voice.TranscriptionProvider
import io.rebble.libpebblecommon.web.LockerEntry
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.uuid.Uuid

val watchModule = module {
    single {
        Logger.d("watchModule get LibPebble3")
        LibPebble3.create(
            get(),
            get(),
            get(),
            get(),
            flow { emitAll(Firebase.auth.idTokenChanged) }
                .map { try { it?.getIdToken(false) } catch (e: Exception) { Logger.w(e) { "Failed to get ID token" }; null } }
                .stateIn(GlobalScope, started = SharingStarted.Lazily, initialValue = null),
            get(),
            get(),
            get(),
            get<LibPebbleStringsLoader>().strings,
        )
    } binds arrayOf(NotificationApps::class, SystemGeolocation::class)
    singleOf(::LibPebbleStringsLoader)
    singleOf(::WatchPrefsEditTarget)

    singleOf(::HostedPluginOAuthApi) bind PluginOAuthApi::class

    includes(platformWatchModule)

    single { object : PebbleAccountProvider {
        override fun get(): PebbleAccount {
            return this@single.get()
        }
    } } bind PebbleAccountProvider::class
    // Too many params for singleOf
    single { PebbleAppDelegate(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    singleOf(::BundledAppMigration)
    singleOf(::PermissionSettingsSync)
    singleOf(::PermissionDecisionSync)
    singleOf(::RealFirmwareUpdateUiTracker) bind FirmwareUpdateUiTracker::class
    single<BatteryChargedNotifier> {
        val appContext: AppContext = get()
        RealBatteryChargedNotifier(get()) { postWatchFullyChargedNotification(appContext, it) }
    }
    factory<Clock> { Clock.System }
    singleOf(::RealPebbleAccount) bind PebbleAccount::class
    single { FirestoreLockerDao { get() } }
    single { FirestoreKnownWatchesDao { get() } }
    single { HealthManagerFactory().createManager() }
    singleOf(::RealFirestoreLocker) bind FirestoreLocker::class
    singleOf(::RealFirestoreKnownWatchesSync) bind FirestoreKnownWatchesSync::class
    singleOf(::RealAppstoreCache) bind AppstoreCache::class
    single { Geocoder(TimeoutPlatformGeocoder(MobilePlatformGeocoder())) } bind Geocoder::class
    single<HealthDataApi> { get<LibPebble>() }
    // libpebble3 runs an isolated Koin context, so anything it owns reaches the app graph
    // through the LibPebble interface rather than being injected directly.
    single<Plugins> { get<LibPebble>() }
    single<Weather> { get<LibPebble>() }
    single { InjectedPKJSHttpInterceptors(
        listOf(
            get<OpenWeather25Interceptor>(),
            get<YahooWeatherInterceptor>(),
        )
    ) }
    factory { p ->
        AppstoreService(get(), get(), p.get(), get(), get(), get(), get(), get(), get(), get())
    }
    single {
        object : LibPebbleLockerProxy {
            suspend fun activeWatch() = get<LibPebble>().watches.first().filterIsInstance<ConnectedPebbleDevice>().firstOrNull()

            override fun getAllLockerUuids(): Flow<List<Uuid>> {
                return get<LibPebble>().getAllLockerUuids()
            }

            override suspend fun addAppsToLocker(apps: List<LockerEntry>, permissions: Map<Uuid, Map<String, PermissionDecisionRecord>>) {
                get<LibPebble>().addAppsToLocker(apps, permissions)
            }

            override fun requestLockerSync() {
                get<LibPebble>().requestLockerSync()
            }

            override suspend fun permissionDecisions(): List<LockerAppPermission> =
                get<LibPebble>().permissionDecisions().first()

            override suspend fun waitUntilAppSyncedToWatch(
                id: Uuid,
                timeout: Duration
            ): Boolean {
                val watch = activeWatch()
                if (watch == null) {
                    return false
                }
                return get<LibPebble>().waitUntilAppSyncedToWatch(id, watch.identifier, timeout)
            }

            override suspend fun startAppOnWatch(id: Uuid): Boolean {
                get<LibPebble>().launchApp(id)
                return true
            }
        }
    } bind LibPebbleLockerProxy::class
    factoryOf(::RealBootConfigProvider) bind BootConfigProvider::class
    factoryOf(::RealPebbleWebServices) binds arrayOf(WebServices::class, PebbleWebServices::class)
    singleOf(::RealPebbleDeepLinkHandler) bind PebbleDeepLinkHandler::class
    singleOf(::UiWatches)
    factory {
        PebbleHttpClient(pebbleAccount = get(), httpClient = get(), libPebble = lazy { get() })
    } bind PebbleBootConfigService::class
    factoryOf(::LibPebbleConfig)
    singleOf(::Memfault)
    singleOf(::EngDashOta)
    singleOf(::MemfaultChunkQueue)
    singleOf(::AnalyticsIngest)
    singleOf(::AnalyticsHeartbeatQueue)
    singleOf(::ContactDeveloperApi)
    factoryOf(::Cohorts)
    singleOf(::FirmwareUpdateCheck)
    factoryOf(::PebbleFeatures)
    factoryOf(::WeatherFetcher)
    singleOf(::WeatherPlugin)
    singleOf(::PreferencesPlugin)
    singleOf(::ConfigPageSessions)
    singleOf(::LanguagePackRepository)
    singleOf(::PluginSourceLoader)
    factoryOf(::NativeLockerAddUtil)
    factoryOf(::AppReplacements)
    singleOf(::PermissionRequestNotifier)
    singleOf(::VisibleConfigPage)
    singleOf(::WatchOnboardingFinished)
    factoryOf(::AppstoreSourceInitializer)
    factoryOf(::OpenWeather25Interceptor)
    factoryOf(::YahooWeatherInterceptor)
    factoryOf(::PebbleTokenProvider) bind TokenProvider::class
    factoryOf(::NullTranscriptionProvider) bind TranscriptionProvider::class
    factory {
        WatchConfig(multipleConnectedWatchesSupported = false)
    }
    factory { NotificationConfig() }
    factory { BleConfig() }
    single {
        Json {
            // Important that everything uses this - otherwise future additions to web apis will
            // crash the app.
            ignoreUnknownKeys = true
        }
    }

    single {
        HttpClient {
            install(ContentNegotiation) {
                json(json = get())
            }
        }
    }
    singleOf(::RebbleAsrService)
    singleOf(::SpeexAudioFrameDecoder) bind AudioFrameDecoder::class
    single {
        HybridTranscription(
            get(),
            lazy { get<LibPebble>() },
            get(),
            get(),
        )
    }
    singleOf(::RebbleAsrTranscription)
    single {
        STTRouter(
            cactus = get(),
            rebble = get(),
            cactusService = get(),
            coreConfigFlow = get(),
            audioFrameDecoder = get(),
        )
    } bind TranscriptionProvider::class

    viewModelOf(::WatchHomeViewModel)
    viewModelOf(::NotificationScreenViewModel)
    viewModelOf(::NotificationAppScreenViewModel)
    viewModelOf(::NotificationAppsScreenViewModel)
    viewModelOf(::LockerViewModel)
    singleOf(::SharedLockerViewModel)
    singleOf(::TopChartsViewModel)
    viewModelOf(::LockerAppViewModel)
    viewModelOf(::AppstoreSettingsScreenViewModel)
    viewModelOf(::ContactsViewModel)
    viewModelOf(::WatchSettingsScreenViewModel)
    viewModel { p ->
        AppStoreCollectionScreenViewModel(
            get(),
            get(),
            get(),
            p.get(),
            p.get(),
            p.getOrNull()
        )
    }
    viewModelOf(::ModelManagementScreenViewModel)
    viewModelOf(::HealthViewModel)

    single { SearchClient(appId = "7683OW76EQ", apiKey = "252f4938082b8693a8a9fc0157d1d24f") }
}

expect val platformWatchModule: Module

enum class Platform {
    IOS,
    Android,
}