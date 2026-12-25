package coredevices

import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import coredevices.haversine.CollectionIndexStorage
import coredevices.haversine.KMPHaversineDebugDelegate
import coredevices.haversine.KMPHaversineHacksDelegate
import coredevices.indexai.agent.ServletRepository
import coredevices.indexai.agent.ToolCallValidator
import coredevices.indexai.agent.systemone.SystemOneAgent
import coredevices.libindex.database.BasePreferences
import coredevices.libindex.di.libIndexModule
import coredevices.ring.BuildKonfig
import coredevices.ring.agent.IndexAgentCactus
import coredevices.ring.model.CactusModelProvider
import coredevices.ring.transcription.InferenceBoostProvider
import coredevices.ring.transcription.NoOpInferenceBoostProvider
import coredevices.util.transcription.CactusModelPathProvider
import coredevices.ring.agent.AgentFactory
import coredevices.ring.agent.ChatMode
import coredevices.ring.agent.DefaultCaptureType
import coredevices.ring.agent.LLMLocationProvider
import coredevices.ring.agent.IndexActionsRepository
import coredevices.ring.agent.IndexAgentNenya
import coredevices.ring.agent.IntentAgentRouter
import coredevices.ring.agent.NenyaSystemOneAgent
import coredevices.ring.agent.RecordingIntentClassifier
import coredevices.ring.agent.SearchAgentNenya
import coredevices.ring.agent.SystemOneToolCallValidator
import coredevices.ring.agent.BuiltinServletRepository
import coredevices.ring.agent.ShareActionHandler
import coredevices.ring.agent.ShortcutActionHandler
import coredevices.ring.agent.confirmation.AgentUserConfirmation
import coredevices.ring.agent.pebble_plugin.PluginGrant
import coredevices.ring.agent.confirmation.RealAgentUserConfirmation
import coredevices.ring.agent.builtin_servlets.calendar.TargetCalendarSeeder
import coredevices.ring.agent.builtin_servlets.reminders.BuiltInReminderFeedItems
import coredevices.ring.agent.builtin_servlets.reminders.BuiltInReminderIntegration
import coredevices.pebble.ui.IndexTabBadge
import coredevices.ring.agent.integrations.providers.DefaultDestinationPrompter
import coredevices.ring.agent.integrations.providers.IntegrationProviderRepository
import coredevices.ring.agent.integrations.providers.LegacyDestinations
import coredevices.ring.agent.builtin_servlets.reminders.createBuiltInReminderIntegration
import coredevices.ring.agent.integrations.DelegatedIntegrationItems
import coredevices.ring.agent.integrations.GTasksIntegration
import coredevices.ring.agent.integrations.UIEmailIntegration
import coredevices.ring.api.ApiConfig
import coredevices.ring.api.GoogleTasksApi
import coredevices.ring.api.NenyaClient
import coredevices.ring.api.NenyaClientImpl
import coredevices.ring.api.NotionApi
import coredevices.ring.audio.M4aEncoder
import coredevices.ring.database.Preferences
import coredevices.ring.database.PreferencesImpl
import coredevices.ring.database.room.Migrate33To34
import coredevices.ring.database.room.Migrate36To37
import coredevices.ring.database.room.Migrate43To44
import coredevices.ring.database.room.RingDatabase
import coredevices.ring.database.room.SeedDefaultPluginGrants
import coredevices.ring.database.room.repository.McpServerRepository
import coredevices.ring.database.room.repository.PluginGrantRepository
import coredevices.ring.database.room.repository.IndexWebhookDeliveryRepository
import coredevices.ring.database.room.repository.RecordingProcessingTaskRepository
import coredevices.ring.database.room.repository.ItemRepository
import coredevices.ring.database.room.repository.ListRepository
import coredevices.ring.database.room.repository.RecordingRepository
import coredevices.ring.reminders.ReminderCompleter
import coredevices.ring.reminders.ReminderDeepLinkResolver
import coredevices.ring.reminders.ReminderReconciler
import coredevices.ring.service.indexfeed.DefaultListsBootstrap
import coredevices.ring.service.indexfeed.GeofenceLocationSyncService
import coredevices.ring.service.indexfeed.IndexFeedSyncService
import coredevices.ring.service.indexfeed.ItemFactory
import coredevices.libindex.database.repository.RingTransferRepository
import coredevices.ring.external.indexwebhook.IndexWebhookApi
import coredevices.ring.external.indexwebhook.IndexWebhookApiImpl
import coredevices.ring.external.indexwebhook.IndexWebhookDeliveryQueue
import coredevices.ring.external.indexwebhook.IndexWebhookPreferences
import coredevices.ring.external.indexwebhook.IndexWebhookSigningSecretStorage
import coredevices.ring.external.indexwebhook.IndexWebhookRunRepository
import coredevices.ring.agent.integrations.obsidian.ObsidianPreferences
import coredevices.ring.firestoreModule
import coredevices.ring.mcpModule
import coredevices.ring.service.FirestoreRingDebugDelegate
import coredevices.ring.service.IndexButtonActionHandler
import coredevices.ring.service.IndexButtonSequenceRecorder
import coredevices.ring.service.button.GestureRoutingPreferences
import coredevices.ring.service.BrokenRingPairingDetector
import coredevices.ring.service.IndexNotificationManager
import coredevices.libindex.database.PrefsCollectionIndexStorage
import coredevices.ring.agent.AgentNenya
import coredevices.ring.api.NenyaModel
import coredevices.ring.service.RecordingBackgroundScope
import coredevices.ring.service.RingPairing
import coredevices.ring.service.RingSync
import coredevices.ring.service.recordings.RecordingPreprocessor
import coredevices.ring.service.recordings.RecordingProcessingQueue
import coredevices.ring.service.recordings.RecordingProcessor
import coredevices.ring.service.recordings.button.RecordingOperationFactory
import coredevices.ring.backup.BackupExporter
import coredevices.ring.backup.BackupImporter
import coredevices.ring.backup.BackupManager
import coredevices.ring.encryption.DocumentEncryptor
import coredevices.ring.encryption.EncryptionManager
import coredevices.ring.service.RingHacksDelegate
import coredevices.ring.storage.RealRecordingStorage
import coredevices.ring.storage.RecordingStorage
import coredevices.ring.storage.RecordingUploadSyncHandler
import coredevices.ring.util.trace.RingTraceSession
import coredevices.ring.util.trace.TraceSessionExporter
import coredevices.ring.viewmodelModule
import coredevices.util.CommonBuildKonfig
import coredevices.ring.bugreport.IndexRebootLogStore
import coredevices.ring.battery.RingBatteryLifeRepository
import coredevices.ring.battery.RingBatteryLifeStore
import coredevices.ring.bugreport.RingRssiStatistics
import coredevices.analytics.HeartbeatMetricsSource
import coredevices.ring.bugreport.IndexSettingsSummary
import coredevices.ring.database.room.repository.GeofenceLocationRepository
import coredevices.util.PermissionRequester
import coredevices.util.sync.SyncHandler
import coredevices.util.Platform
import coredevices.util.isAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import io.rebble.libpebblecommon.connection.LibPebble
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module

class HackyPermissionRequesterProvider(val getter: () -> PermissionRequester) {
    fun get(): PermissionRequester = getter()
}

val experimentalModule = module {
    //TODO: remove and init LibIndex as library when its decoupled from global koin
    includes(libIndexModule)
    includes(platformRingModule)
    includes(mcpModule)
    includes(firestoreModule)
    includes(viewmodelModule)

    single {
        val builder: RoomDatabase.Builder<RingDatabase> = get()
        builder
            .addMigrations(
                Migrate33To34(isAndroid = get<Platform>().isAndroid),
                Migrate36To37(isAndroid = get<Platform>().isAndroid),
                Migrate43To44(),
            )
            .addCallback(SeedDefaultPluginGrants)
            .fallbackToDestructiveMigrationOnDowngrade(true)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }
    single {
        get<RingDatabase>().localReminderDao()
    }
    single {
        get<RingDatabase>().cachedRecordingMetadataDao()
    }
    single {
        get<RingDatabase>().ringDebugTransferDao()
    }
    single {
        get<RingDatabase>().localRecordingDao()
    }
    single {
        get<RingDatabase>().recordingEntryDao()
    }
    single {
        get<RingDatabase>().conversationMessageDao()
    }
    single {
        get<RingDatabase>().ringTransferDao()
    }
    single {
        get<RingDatabase>().httpMcpServerDao()
    }
    single {
        get<RingDatabase>().disabledBuiltinMcpDao()
    }
    single {
        get<RingDatabase>().recordingProcessingTaskDao()
    }
    single {
        get<RingDatabase>().indexWebhookDeliveryDao()
    }
    single {
        get<RingDatabase>().traceSessionDao()
    }
    single {
        get<RingDatabase>().traceEntryDao()
    }
    single {
        get<RingDatabase>().cachedItemDao()
    }
    single {
        get<RingDatabase>().cachedListDao()
    }
    single {
        get<RingDatabase>().pluginGrantDao()
    }
    single {
        get<RingDatabase>().agentIterationDao()
    }
    single {
        get<RingDatabase>().ringRssiReadingDao()
    }
    single {
        get<RingDatabase>().localClockDao()
    }
    single {
        get<RingDatabase>().savedGeofenceLocationDao()
    }
    singleOf(::PluginGrantRepository)
    singleOf(::RecordingRepository)
    single {
        RingTransferRepository(get(), get<RingDatabase>())
    }
    singleOf(::RecordingProcessingTaskRepository)
    singleOf(::IndexWebhookDeliveryRepository)
    singleOf(::GeofenceLocationRepository)
    single {
        val builtInReminders = get<BuiltInReminderIntegration>()
        ItemRepository(
            get(),
            cancelReminder = { itemId -> builtInReminders.cancelReminder(itemId) },
            rescheduleReminder = { itemId, message, newTime, notifyBefore ->
                builtInReminders.syncReminder(itemId, message, newTime, notifyBefore)
            },
        )
    }
    singleOf(::ListRepository)
    singleOf(::DefaultListsBootstrap)
    singleOf(::IndexFeedSyncService)
    singleOf(::GeofenceLocationSyncService)
    singleOf(::ItemFactory)
    singleOf(::ReminderDeepLinkResolver)
    singleOf(::ReminderCompleter)
    singleOf(::ReminderReconciler)
    singleOf(::PreferencesImpl) binds arrayOf(Preferences::class, BasePreferences::class)
    singleOf(::RingTraceSession)
    singleOf(::TraceSessionExporter)

    single {
        ApiConfig(
            nenyaUrl = BuildKonfig.NENYA_URL,
            notionOAuthBackendUrl = BuildKonfig.NOTION_OAUTH_BACKEND_URL,
            notionApiUrl = "https://api.notion.com/v1",
            bugUrl = CommonBuildKonfig.BUG_URL,
            version = CommonBuildKonfig.USER_AGENT_VERSION,
            tokenUrl = CommonBuildKonfig.TOKEN_URL,
        )
    }

    singleOf(::NenyaClientImpl) bind NenyaClient::class
    single<SystemOneAgent> { NenyaSystemOneAgent(get()) }
    singleOf(::RecordingIntentClassifier)
    singleOf(::SystemOneToolCallValidator) bind ToolCallValidator::class
    singleOf(::NotionApi)
    singleOf(::GoogleTasksApi)
    singleOf(::M4aEncoder)
    singleOf(::IndexWebhookPreferences)
    singleOf(::IndexWebhookSigningSecretStorage)
    singleOf(::IndexWebhookRunRepository)
    singleOf(::GestureRoutingPreferences)
    singleOf(::ObsidianPreferences)
    single {
        IndexWebhookApiImpl(
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
        )
    } bind IndexWebhookApi::class

    single { RecordingBackgroundScope(CoroutineScope(Dispatchers.IO + SupervisorJob())) }
    single { RecordingProcessingQueue(get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    single { IndexWebhookDeliveryQueue(get(), get(), get(), get(), get(), get(), get(), get()) }
    singleOf(::RecordingOperationFactory)
    singleOf(::RealRecordingStorage) bind RecordingStorage::class
    singleOf(::RecordingUploadSyncHandler) bind SyncHandler::class
    singleOf(::BackupExporter)
    singleOf(::BackupImporter)
    singleOf(::BackupManager)
    singleOf(::DocumentEncryptor)
    singleOf(::EncryptionManager)
    singleOf(::RecordingPreprocessor)
    single { BrokenRingPairingDetector(get<Preferences>()) }
    singleOf(::RingSync)
    single { IndexNotificationManager(get(), get(), get(), get(), get(), get(), get(), get(), getOrNull(), get()) }
    singleOf(::RingPairing)
    singleOf(::IndexSettingsSummary)
    singleOf(::IndexRebootLogStore)
    single { RingBatteryLifeStore(get<RingDatabase>().ringBatteryHistoryDao(), get()) }
    singleOf(::RingBatteryLifeRepository)
    single { RingRssiStatistics(get()) } bind HeartbeatMetricsSource::class
    single {
        ExperimentalDevices(
            watchNotifier = get(),
            ringSync = get(),
            recordingStorage = get(),
            ringDelegate = get(),
            recordingRepository = get(),
            conversationMessageDao = get(),
            agentIterationDao = get(),
            preferences = get(),
            shortcutActionHandler = get(),
            libIndex = get(),
            permissionRequester = get(),
            indexFeedSyncService = get(),
            geofenceLocationSyncService = get(),
            defaultListsBootstrap = get(),
            reminderReconciler = get(),
            indexSettingsSummary = get(),
            rebootLogStore = get(),
            rssiStatistics = get(),
            platform = get(),
            targetCalendarSeeder = get(),
            indexNotificationManager = get(),
            libPebble = get(),
            indexWebhookDeliveryQueue = get(),
            indexServletPlugins = get(),
        )
    }
    single { TargetCalendarSeeder(get(), get<LibPebble>(), get()) }
    singleOf(::PrefsCollectionIndexStorage) bind CollectionIndexStorage::class
    factory { HackyPermissionRequesterProvider { get<PermissionRequester>() } }
    singleOf(::LLMLocationProvider)
    factory { p -> AgentNenya(get(), p.getOrNull() ?: "", p.getOrNull() ?: NenyaModel.Default, p.getOrNull() ?: emptyList()) }
    factory { p ->
        IndexAgentNenya(
            nenyaClient = get(),
            conversation = p.getOrNull() ?: emptyList(),
            captureType = p.getOrNull() ?: DefaultCaptureType.Note,
            toolCallValidator = get<ToolCallValidator>().takeIf { get<Preferences>().actionValidationEnabled.value },
        )
    }
    factory { p -> SearchAgentNenya(get(), get(), get(), p.getOrNull() ?: emptyList()) }
    single { CactusModelProvider() }
    single<CactusModelPathProvider> { get<CactusModelProvider>() }
    factory { p -> IndexAgentCactus(get<CactusModelProvider>(), p.getOrNull() ?: emptyList(), getOrNull<InferenceBoostProvider>() ?: NoOpInferenceBoostProvider()) }
    singleOf(::AgentFactory)
    single {
        IntentAgentRouter(
            classifier = get(),
            sourcePlugins = { get<IndexActionsRepository>().grantedPlugins(PluginGrant.Sources).first() },
            searchAgent = { get<AgentFactory>().createForChatMode(ChatMode.Search) },
        )
    }
    singleOf(::RecordingProcessor)
    singleOf(::IndexButtonActionHandler)
    singleOf(::IndexButtonSequenceRecorder)
    singleOf(::FirestoreRingDebugDelegate) bind KMPHaversineDebugDelegate::class
    singleOf(::RingHacksDelegate) bind KMPHaversineHacksDelegate::class
    singleOf(::McpServerRepository)
    singleOf(::BuiltinServletRepository) bind ServletRepository::class
    factory { GTasksIntegration(get()) }
    factoryOf(::UIEmailIntegration)
    single { createBuiltInReminderIntegration() }
    singleOf(::BuiltInReminderFeedItems)
    singleOf(::DelegatedIntegrationItems)
    single {
        IntegrationProviderRepository(
            get(), get(), get(), get(),
            shoppingPlugins = { get<IndexActionsRepository>().shoppingPlugins.first() },
        )
    }
    single { DefaultDestinationPrompter(get(), get()) }
    single { LegacyDestinations(get(), get()) } bind IndexTabBadge::class
    singleOf(::ShortcutActionHandler)
    singleOf(::ShareActionHandler)
    singleOf(::RealAgentUserConfirmation) bind AgentUserConfirmation::class
}

expect val platformRingModule: Module
