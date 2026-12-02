package coredevices.coreapp.di

import AppUpdateTracker
import CoreAppVersion
import NextBugReportContext
import com.russhwolf.settings.Settings
import coredevices.CoreBackgroundSync
import coredevices.EnableExperimentalDevices
import coredevices.analytics.CoreAnalytics
import coredevices.analytics.HeartbeatMetricsSource
import coredevices.analytics.RealCoreAnalytics
import coredevices.api.EngDashOtaApi
import coredevices.api.EngDashOtaApiImpl
import coredevices.api.WisprFlowAuth
import coredevices.coreapp.CommonAppDelegate
import coredevices.coreapp.plugins.AppstorePluginStore
import coredevices.pebble.config.ConfigPageClosedListener
import coredevices.ring.agent.builtin_servlets.bugreport.BugReporter
import coredevices.ring.agent.integrations.providers.DefaultDestinationPrompter
import coredevices.pebble.health.HealthSyncTracker
import coredevices.pebble.health.PlatformHealthSync
import coredevices.coreapp.push.PushMessaging
import coredevices.coreapp.ui.navigation.CoreDeepLinkHandler
import coredevices.coreapp.ui.screens.BugReportProcessor
import coredevices.coreapp.ui.screens.OnboardingViewModel
import coredevices.coreapp.util.FileLogWriter
import coredevices.database.CoreDatabase
import coredevices.database.UserConfigDao
import coredevices.database.SyncTaskDao
import coredevices.database.getCoreRoomDatabase
import coredevices.firestore.UsersDao
import coredevices.firestore.UsersDaoImpl
import coredevices.ring.agent.pebble_plugin.PluginStore
import coredevices.util.AppResumed
import coredevices.util.CoreConfig
import coredevices.util.CoreConfigFlow
import coredevices.util.CoreConfigHolder
import coredevices.util.DoneInitialOnboarding
import coredevices.util.SecondaryProfileWarning
import coredevices.util.OAuthRedirectHandler
import coredevices.util.models.ModelManager
import coredevices.util.sync.SyncHandler
import coredevices.util.sync.SyncManager
import coredevices.util.transcription.CactusModelPathProvider
import coredevices.util.transcription.CactusTranscriptionService
import coredevices.util.transcription.HybridTranscriptionService
import coredevices.util.transcription.KirinkiTranscriptionService
import coredevices.util.transcription.LocalTranscriptionService
import coredevices.util.transcription.PlatformSpeechRecognizer
import coredevices.util.transcription.TranscriptionService
import coredevices.util.transcription.WisprFlowRESTTranscriptionService
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.FirebaseFirestoreSettings
import dev.gitlive.firebase.firestore.firestore
import dev.gitlive.firebase.firestore.firestoreSettings
import dev.gitlive.firebase.firestore.persistentCacheSettings
import io.rebble.libpebblecommon.plugin.PhoneNetworkMonitor
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module
import theme.RealThemeProvider
import theme.ThemeProvider

val utilModule = module {
    single<FirebaseFirestore> {
        Firebase.firestore.apply {
            settings = firestoreSettings {
                cacheSettings = persistentCacheSettings {
                    sizeBytes = FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED
                }
            }
        }
    }

    singleOf(::FileLogWriter)
    singleOf(::BugReportProcessor)
    single { BugReporter(get<BugReportProcessor>()::newVoiceBugReport) }
    singleOf(::NextBugReportContext)
    singleOf(::CommonAppDelegate) bind CoreBackgroundSync::class
    singleOf(::PushMessaging)
    singleOf(::CoreDeepLinkHandler)
    singleOf(::RealThemeProvider) bind ThemeProvider::class
    single { Settings() }
    viewModelOf(::OnboardingViewModel)
    singleOf(::EnableExperimentalDevices)
    singleOf(::AppResumed)
    singleOf(::DoneInitialOnboarding)
    single { SecondaryProfileWarning(get(), get<coredevices.util.Platform>().isSecondaryProfile) }
    singleOf(::AppUpdateTracker)
    single { RealCoreAnalytics(get(), get(), get(), metricsSources = { getAll<HeartbeatMetricsSource>() }) } bind CoreAnalytics::class
    single { getCoreRoomDatabase(get()) }
    single { get<CoreDatabase>().analyticsDao() }
    single { get<CoreDatabase>().appstoreSourceDao() }
    single { get<CoreDatabase>().appstoreCollectionDao() }
    single { get<CoreDatabase>().weatherLocationDao() }
    single { get<CoreDatabase>().heartsDao() }
    single { get<CoreDatabase>().memfaultChunkDao() }
    single { get<CoreDatabase>().analyticsHeartbeatDao() }
    single { get<CoreDatabase>().syncTaskDao() }
    single { SyncManager(store = get<SyncTaskDao>(), handlers = { getAll<SyncHandler>() }, scheduler = get()) }
    single { UserConfigDao { get() } }
    single { CoreConfigHolder(defaultValue = CoreConfig(), get(), get()) }
    single { CoreConfigFlow(get<CoreConfigHolder>().config) }
    single { ModelManager(get(), get(), getOrNull()) }
    singleOf(::OAuthRedirectHandler)
    singleOf(::AppstorePluginStore) bind PluginStore::class
    single { ConfigPageClosedListener(get<DefaultDestinationPrompter>()::configPageClosed) }
    singleOf(::WisprFlowAuth)
    single {
        CactusTranscriptionService(
            get(),
            getOrNull<CactusModelPathProvider>() ?: object : CactusModelPathProvider {
                override suspend fun getSTTModelPath(modelName: String, version: String): String = throw IllegalStateException("CactusModelPathProvider not available")
                override suspend fun getLMModelPath(): String = throw IllegalStateException("CactusModelPathProvider not available")
                override fun isModelDownloaded(modelName: String): Boolean = false
                override fun getDownloadedModels(): List<String> = emptyList()
                override fun getIncompatibleModels(): List<String> = emptyList()
                override fun deleteModel(modelName: String) {}
                override fun getModelSizeBytes(modelName: String): Long = 0L
                override fun initTelemetry() {}
            },
            get(),
            getOrNull<coredevices.util.transcription.InferenceBoost>() ?: coredevices.util.transcription.NoOpInferenceBoost(),
            get(),
        )
    }
    singleOf(::PlatformSpeechRecognizer)
    single {
        HybridTranscriptionService(get(), get(), get(), get(), get(), get(), get(), getOrNull<PhoneNetworkMonitor>()?.connection)
    } binds arrayOf(TranscriptionService::class, LocalTranscriptionService::class)
    singleOf(::WisprFlowRESTTranscriptionService)
    singleOf(::KirinkiTranscriptionService)
    single<UsersDao> { UsersDaoImpl({ get() }, get(), get(), get(), get()) }
    singleOf(::HealthSyncTracker)
    single { PlatformHealthSync(get(), get(), get(), lazy { get() }, get()) }
    single { EngDashOtaApiImpl(appVersion = get<CoreAppVersion>().version) } bind EngDashOtaApi::class
}