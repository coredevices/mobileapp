package io.rebble.libpebblecommon.connection

import io.rebble.libpebblecommon.chat.ChatAvailability
import io.rebble.libpebblecommon.chat.ChatPhoneNumber
import io.rebble.libpebblecommon.chat.ChatShortcutTask
import io.rebble.libpebblecommon.database.entity.ChatContact
import androidx.paging.PagingSource
import io.ktor.util.PlatformUtils
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.calendar.NewCalendarEvent
import io.rebble.libpebblecommon.calls.Call
import io.rebble.libpebblecommon.connection.bt.BluetoothState
import io.rebble.libpebblecommon.connection.bt.ble.pebble.ReversePpogVersion
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdateTrigger
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdater
import io.rebble.libpebblecommon.connection.endpointmanager.InstalledLanguagePack
import io.rebble.libpebblecommon.connection.endpointmanager.LanguagePackInstallState
import io.rebble.libpebblecommon.connection.endpointmanager.WatchLanguagePack
import io.rebble.libpebblecommon.connection.endpointmanager.musiccontrol.MusicTrack
import io.rebble.libpebblecommon.connection.endpointmanager.timeline.CustomTimelineActionHandler
import io.rebble.libpebblecommon.connection.endpointmanager.timeline.InternalActionHandler
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.dao.AppWithCount
import io.rebble.libpebblecommon.database.dao.ChannelAndCount
import io.rebble.libpebblecommon.database.dao.ContactWithCount
import io.rebble.libpebblecommon.database.dao.DailyMovementAggregate
import io.rebble.libpebblecommon.database.dao.HealthAggregates
import io.rebble.libpebblecommon.database.dao.SpO2Reading
import io.rebble.libpebblecommon.database.dao.WatchPreference
import io.rebble.libpebblecommon.database.entity.AppDataUsageEntity
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import io.rebble.libpebblecommon.database.entity.ChannelGroup
import io.rebble.libpebblecommon.database.entity.ChannelItem
import io.rebble.libpebblecommon.database.entity.HRMonitoringInterval
import io.rebble.libpebblecommon.database.entity.HealthDataEntity
import io.rebble.libpebblecommon.database.entity.HealthGender
import io.rebble.libpebblecommon.database.entity.MuteState
import io.rebble.libpebblecommon.database.entity.NotificationAppItem
import io.rebble.libpebblecommon.database.entity.NotificationEntity
import io.rebble.libpebblecommon.database.entity.NotificationRuleEntity
import io.rebble.libpebblecommon.database.entity.OverlayDataEntity
import io.rebble.libpebblecommon.database.entity.PluginActionLogEntity
import io.rebble.libpebblecommon.database.entity.TimelineNotification
import io.rebble.libpebblecommon.database.entity.TimelinePin
import io.rebble.libpebblecommon.database.entity.TimelineReminder
import io.rebble.libpebblecommon.database.entity.WatchPref
import io.rebble.libpebblecommon.database.entity.WeatherAppEntry
import io.rebble.libpebblecommon.database.entity.LockerAppPermission
import io.rebble.libpebblecommon.health.HealthDebugStats
import io.rebble.libpebblecommon.health.HealthSettings
import io.rebble.libpebblecommon.image.PebbleBitmap
import io.rebble.libpebblecommon.js.PKJSApp
import io.rebble.libpebblecommon.locker.AppBasicProperties
import io.rebble.libpebblecommon.locker.AppPlatform
import io.rebble.libpebblecommon.locker.AppProperties
import io.rebble.libpebblecommon.locker.AppType
import io.rebble.libpebblecommon.locker.LockerWrapper
import io.rebble.libpebblecommon.metadata.WatchColor
import io.rebble.libpebblecommon.metadata.WatchHardwarePlatform
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.music.MusicAction
import io.rebble.libpebblecommon.music.PlaybackState
import io.rebble.libpebblecommon.music.RepeatType
import io.rebble.libpebblecommon.notification.NotificationDecision
import io.rebble.libpebblecommon.notification.VibePattern
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.permissions.PluginDefinedPermission
import io.rebble.libpebblecommon.plugin.ActionResult
import io.rebble.libpebblecommon.plugin.ConfigMessageTarget
import io.rebble.libpebblecommon.plugin.IconPixelSize
import io.rebble.libpebblecommon.permissions.AppPermissionStatus
import io.rebble.libpebblecommon.permissions.InstallReview
import io.rebble.libpebblecommon.permissions.PermissionDecisionRecord
import io.rebble.libpebblecommon.permissions.RequestedPermissions
import io.rebble.libpebblecommon.plugin.PluginCaller
import io.rebble.libpebblecommon.plugin.NativePlugin
import io.rebble.libpebblecommon.plugin.PluginErrors
import io.rebble.libpebblecommon.plugin.PluginMetadata
import io.rebble.libpebblecommon.plugin.SourceUpdate
import io.rebble.libpebblecommon.permissions.PermissionDecision
import io.rebble.libpebblecommon.plugin.files.FileAccessMode
import io.rebble.libpebblecommon.plugin.files.FileEntryKind
import io.rebble.libpebblecommon.plugin.files.FileHandleInfo
import io.rebble.libpebblecommon.protocolhelpers.PebblePacket
import io.rebble.libpebblecommon.services.DailySleep
import io.rebble.libpebblecommon.services.FirmwareVersion
import io.rebble.libpebblecommon.services.WatchInfo
import io.rebble.libpebblecommon.services.appmessage.AppMessageData
import io.rebble.libpebblecommon.services.appmessage.AppMessageResult
import io.rebble.libpebblecommon.util.GeolocationPositionResult
import io.rebble.libpebblecommon.weather.WeatherLocationData
import io.rebble.libpebblecommon.web.LockerEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.io.files.Path
import kotlinx.serialization.json.JsonObject
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.uuid.Uuid

public class FakeLibPebble : LibPebble {
    override fun init() {
        // No-op
    }

    override val watches: Flow<List<PebbleDevice>> = MutableStateFlow(fakeWatches())
    override val connectionEvents: Flow<PebbleConnectionEvent> = MutableSharedFlow()

    override fun watchesDebugState(): String {
        return ""
    }

    override val config: StateFlow<LibPebbleConfig> = MutableStateFlow(LibPebbleConfig())

    override fun updateConfig(config: LibPebbleConfig) {
        // No-op
    }

    override suspend fun sendNotification(
        notification: TimelineNotification,
        actionHandlers: Map<UByte, CustomTimelineActionHandler>?
    ) {
        // No-op
    }

    override suspend fun markNotificationRead(itemId: Uuid) {
        // No-op
    }

    override suspend fun replyToDisplayedNotification(text: String, at: Instant): DisplayedNotificationReplyResult =
        DisplayedNotificationReplyResult.Unsupported

    override fun canReplyToDisplayedNotification(at: Instant): Boolean = false

    override suspend fun sendPing(cookie: UInt) {
        // No-op
    }

    override suspend fun launchApp(uuid: Uuid) {
        // No-op
    }

    override suspend fun stopApp(uuid: Uuid) {
        // No-op
    }

    override fun doStuffAfterPermissionsGranted() {
        // No-op
    }

    override fun checkForFirmwareUpdates(force: Boolean) {
    }

    override suspend fun updateTimeIfNeeded() {
    }

    // Scanning interface
    override val bluetoothEnabled: StateFlow<BluetoothState> =
        MutableStateFlow(BluetoothState.Enabled)

    override val isScanningBle: StateFlow<Boolean> = MutableStateFlow(false)
    override val isScanningClassic: StateFlow<Boolean> = MutableStateFlow(false)

    override fun startBleScan() {
        // No-op
    }

    override fun stopBleScan() {
        // No-op
    }

    override fun startClassicScan() {
        // No-op
    }

    override fun stopClassicScan() {
        // No-op
    }

    override fun addQemuWatch(address: String, connect: Boolean) {
        // No-op
    }

    // RequestSync interface
    override fun requestLockerSync(): Deferred<Unit> {
        return CompletableDeferred(Unit)
    }

    // LockerApi interface
    override suspend fun sideloadApp(pbwPath: Path, loadOnWatch: Boolean, granted: Map<String, Boolean?>): Boolean {
        // No-op
        return true
    }

    override fun getAllLockerBasicInfo(): Flow<List<AppBasicProperties>> {
        return flow { emit(emptyList()) }
    }

    override fun getAllLockerUuids(): Flow<List<Uuid>> {
        return flow { emit(emptyList()) }
    }

    internal val locker: MutableStateFlow<List<LockerWrapper>> = MutableStateFlow(fakeLockerEntries)

    override fun getLocker(
        type: AppType,
        searchQuery: String?,
        limit: Int
    ): Flow<List<LockerWrapper>> {
        return locker
    }

    override fun appPermissionStatuses(id: Uuid?): Flow<List<AppPermissionStatus>?> = flowOf(emptyList())

    override fun appDataUsage(days: Int): Flow<List<AppDataUsageEntity>> = flowOf(emptyList())

    override fun pluginActionLog(targetUuid: Uuid?, callerUuid: Uuid?): Flow<List<PluginActionLogEntity>> = flowOf(emptyList())

    override fun getLockerApp(id: Uuid): Flow<LockerWrapper?> {
        return flow { emit(fakeLockerEntries.first()) }
    }

    override suspend fun appConfigPageUrl(uuid: Uuid): String? = null

    override suspend fun setAppOrder(id: Uuid, order: Int) {

    }

    override suspend fun setAppHiddenInLauncher(id: Uuid, hidden: Boolean) {
    }

    override suspend fun waitUntilAppSyncedToWatch(
        id: Uuid,
        identifier: PebbleIdentifier,
        timeout: Duration,
    ): Boolean = true

    override suspend fun removeApp(id: Uuid): Boolean = true
    override suspend fun reviewSideload(pbwPath: Path): InstallReview? = null
    override suspend fun getAppFile(uuid: Uuid, name: String): String? = null

    override suspend fun reviewInstall(appUuid: Uuid, appName: String, requested: RequestedPermissions): InstallReview? = null

    override suspend fun addAppToLocker(app: LockerEntry, granted: Map<String, Boolean?>) {
    }

    override suspend fun addAppsToLocker(apps: List<LockerEntry>, permissions: Map<Uuid, Map<String, PermissionDecisionRecord>>) {
    }

    override suspend fun clearSideloaded(id: Uuid) {
    }

    override suspend fun mayLoadInConfigPage(uuid: Uuid, url: String): Boolean = true

    override suspend fun configPageDomains(uuid: Uuid): List<String>? = null

    override fun restoreSystemAppOrder() {
    }

    override val activeWatchface: StateFlow<LockerWrapper?>
        get() = MutableStateFlow(fakeLockerEntry())

    private val _notificationApps = MutableStateFlow(fakeNotificationApps)

    override fun notificationApps(): Flow<List<AppWithCount>> =
        _notificationApps.map { it.map { AppWithCount(it, 44) } }

    override fun notificationAppChannelCounts(packageName: String): Flow<List<ChannelAndCount>> =
        MutableStateFlow(emptyList())

    override fun mostRecentNotificationsFor(
        pkg: String?,
        channelId: String?,
        contactId: String?,
        limit: Int
    ): Flow<List<NotificationEntity>> = flow {
        emit(fakeNotifications)
    }

    override fun mostRecentNotificationParticipants(limit: Int): Flow<List<String>> {
        return flow {
            emit(
                listOf(
                    "Alice",
                    "Bob Smith",
                    "Charlie Johnson",
                    "David Williams",
                    "Eve Jones",
                )
            )
        }
    }

    private val fakeNotifications by lazy { fakeNotifications() }

    private fun fakeNotifications(): List<NotificationEntity> {
        return buildList {
            for (i in 1..25) {
                add(fakeNotification())
            }
        }
    }

    private fun fakeNotification(): NotificationEntity {
        return NotificationEntity(
            pkg = randomName(),
            key = randomName(),
            groupKey = randomName(),
            channelId = randomName(),
            timestamp = Instant.DISTANT_PAST.asMillisecond(),
            title = randomName(),
            body = randomName(),
            decision = NotificationDecision.SendToWatch,
        )
    }

    override fun updateNotificationAppMuteState(packageName: String?, muteState: MuteState) {
        // No-op
    }

    override fun updateNotificationAppState(
        packageName: String,
        vibePatternName: String?,
        colorName: String?,
        iconName: String?,
    ) {
        TODO("Not yet implemented")
    }

    override fun notificationRulesForApp(packageName: String): Flow<List<NotificationRuleEntity>> =
        emptyFlow()

    override fun upsertNotificationRule(rule: NotificationRuleEntity) {
        // No-op
    }

    override fun deleteNotificationRule(rule: NotificationRuleEntity) {
        // No-op
    }

    override fun updateNotificationChannelMuteState(
        packageName: String,
        channelId: String,
        muteState: MuteState
    ) {
        // No-op
    }

    override fun updateNotificationAppAllowDuplicates(packageName: String, allowDuplicates: Boolean) {
        // No-op
    }

    override fun updateNotificationAppSendImages(packageName: String, sendImages: Boolean) {
        // No-op
    }

    override suspend fun getAppIcon(packageName: String): PebbleBitmap? {
        // Return a green square as a placeholder
        return PebbleBitmap(48, 48, IntArray(48 * 48) { 0xFF00FF00.toInt() })
    }

    // CallManagement interface
    override val currentCall: MutableStateFlow<Call?> = MutableStateFlow(null)

    // Calendar interface
    override fun calendars(): Flow<List<CalendarEntity>> {
        return emptyFlow()
    }

    override fun updateCalendarEnabled(calendarId: Int, enabled: Boolean) {
        // No-op
    }

    override fun updateCalendarIcon(calendarId: Int, iconCode: String?) {
        // No-op
    }

    override suspend fun createEvent(calendarId: Int, event: NewCalendarEvent): String? = null

    override suspend fun defaultCalendar(): CalendarEntity? = null

    // OtherPebbleApps interface
    override fun otherPebbleCompanionAppsInstalled(): StateFlow<List<OtherPebbleApp>> =
        MutableStateFlow(emptyList())

    override suspend fun getAccountToken(appUuid: Uuid): String? {
        return ""
    }

    override val userFacingErrors: Flow<UserFacingError>
        get() = flow { }

    override fun getContactsWithCounts(
        searchTerm: String,
        onlyNotified: Boolean,
        onlyWithPhoneNumber: Boolean,
    ): PagingSource<Int, ContactWithCount> {
        return TODO()
    }

    override fun getContact(id: String): Flow<ContactWithCount?> {
        TODO("Not yet implemented")
    }

    override fun updateContactState(
        contactId: String,
        muteState: MuteState,
        vibePatternName: String?,
    ) {
    }

    override suspend fun getContactImage(lookupKey: String): PebbleBitmap? {
        return null
    }

    override val analyticsEvents: Flow<AnalyticsEvent>
        get() = flow { }
    override val heartbeatCounterIncrements: Flow<String>
        get() = flow { }
    override val heartbeatDurations: Flow<HeartbeatDuration>
        get() = flow { }
    override val healthSettings: Flow<HealthSettings>
        get() = flow { emit(HealthSettings(
            heightMm = 1700,
            weightDag = 7000,
            trackingEnabled = false,
            activityInsightsEnabled = false,
            sleepInsightsEnabled = false,
            ageYears = 35,
            gender = HealthGender.Female,
            imperialUnits = false,
            hrmEnabled = true,
            hrmMeasurementInterval = HRMonitoringInterval.TenMin,
            hrmActivityTrackingEnabled = false,
            restingHr = 70,
            elevatedHr = 100,
            maxHr = 190,
            hrZone1Threshold = 130,
            hrZone2Threshold = 154,
            hrZone3Threshold = 172,
        )) }

    override fun updateHealthSettings(healthSettings: HealthSettings) {}

    override suspend fun updateImperialUnits(imperialUnits: Boolean) {}

    override suspend fun getHealthDebugStats(): HealthDebugStats {
        return HealthDebugStats(
            totalSteps30Days = 0L,
            averageStepsPerDay = 0,
            totalSleepSeconds30Days = 0L,
            averageSleepSecondsPerDay = 0,
            todaySteps = 0L,
            lastNightSleepHours = null,
            latestDataTimestamp = null,
            daysOfData = 0,
            weekdayTypicalSteps = emptyMap(),
            weekdayTypicalSleep = emptyMap(),
        )
    }

    override fun requestHealthData(fullSync: Boolean) {
        // No-op for fake implementation
    }

    override fun sendHealthAveragesToWatch() {
        // No-op for fake implementation
    }

    override val healthDataUpdated: SharedFlow<Unit> = MutableStateFlow(Unit)

    override suspend fun getCurrentPosition(
        maximumAge: Duration?,
        timeout: Duration?,
        highAccuracy: Boolean,
    ): GeolocationPositionResult {
        TODO("Not yet implemented")
    }

    override suspend fun watchPosition(
        interval: Duration,
        highAccuracy: Boolean,
    ): Flow<GeolocationPositionResult> {
        TODO("Not yet implemented")
    }

    override fun insertOrReplace(pin: TimelinePin) {
    }

    override fun delete(pinUuid: Uuid) {
    }

    override suspend fun insertOrReplace(reminder: TimelineReminder) {
    }

    override suspend fun deleteReminder(reminderUuid: Uuid) {
    }

    override fun setActionHandler(internalType: String, handler: InternalActionHandler) {
    }

    override fun vibePatterns(): Flow<List<VibePattern>> {
        return flow {
            emit(
                listOf(
                    VibePattern("Test", listOf(100, 200, 300), false),
                    VibePattern("Test2", listOf(100, 200, 300), false),
                    VibePattern("Test3", listOf(100, 200, 300), false),
                )
            )
        }
    }

    override fun addCustomVibePattern(
        name: String,
        pattern: List<Long>
    ) {
        TODO("Not yet implemented")
    }

    override fun deleteCustomPattern(name: String) {
        TODO("Not yet implemented")
    }

    private val _watchPrefs = MutableStateFlow(
        WatchPref.enumeratePrefs().map { WatchPreference(it, null) }
    )

    override val watchPrefs: Flow<List<WatchPreference<*>>> = _watchPrefs.asStateFlow()

    override fun setWatchPref(watchPref: WatchPreference<*>) {
        _watchPrefs.update { current ->
            val index = current.indexOfFirst { it.pref.id == watchPref.pref.id }
            if (index != -1) {
                current.toMutableList().apply { set(index, watchPref) }
            } else {
                current + watchPref
            }
        }
    }

    private val watchPrefOverrides = MutableStateFlow<Map<String, List<WatchPreference<*>>>>(emptyMap())

    override fun watchPrefOverrides(watch: PebbleIdentifier): Flow<List<WatchPreference<*>>> =
        watchPrefOverrides.map { it[watch.asString].orEmpty() }

    override fun setWatchPrefOverride(watch: PebbleIdentifier, watchPref: WatchPreference<*>) {
        watchPrefOverrides.update { all ->
            val current = all[watch.asString].orEmpty().filterNot { it.pref == watchPref.pref }
            all + (watch.asString to current + watchPref)
        }
    }

    override fun clearWatchPrefOverride(watch: PebbleIdentifier, pref: WatchPref<*>) {
        watchPrefOverrides.update { all ->
            all + (watch.asString to all[watch.asString].orEmpty().filterNot { it.pref == pref })
        }
    }

    override fun updateWeatherData(weatherData: List<WeatherLocationData>) {
    }

    override val currentWeather: Flow<List<WeatherAppEntry>> = flowOf(emptyList())

    override fun registerPlugin(plugin: NativePlugin) {
    }

    override fun unregisterPlugin(pluginUuid: Uuid) {
    }

    override val disabledBuiltInPlugins: StateFlow<Set<Uuid>> = MutableStateFlow(emptySet())

    override fun setBuiltInPluginEnabled(pluginUuid: Uuid, enabled: Boolean) {
    }

    override fun activePermissionRequests(): Flow<List<LockerAppPermission>> = flowOf(emptyList())
    override val appsWithPendingPermissionRequests: StateFlow<Set<Uuid>> = MutableStateFlow(emptySet())


    override suspend fun setPermissionDecisions(appUuid: Uuid, decisions: Map<String, Boolean>) {
    }

    override suspend fun markPermissionRequestsSeen(appUuid: Uuid, permissions: Collection<String>) {
    }

    override fun pluginPermissions(): Flow<Map<String, PluginDefinedPermission>> = flowOf(emptyMap())

    override fun permissionDecisions(): Flow<List<LockerAppPermission>> = flowOf(emptyList())

    override fun nativePlugins(): Flow<List<PluginMetadata>> = flowOf(emptyList())

    override fun configMessageTarget(pluginUuid: String): ConfigMessageTarget? = null

    override val preferredSourcePlugins: StateFlow<Map<String, Uuid>> = MutableStateFlow(emptyMap())

    override fun setPreferredSourcePlugin(category: String, item: String, pluginUuid: Uuid?) {}

    override fun sourcePlugin(category: String, item: String): PluginMetadata? = null

    override suspend fun pluginFileHandles(appUuid: Uuid): List<FileHandleInfo> = emptyList()

    override suspend fun checkFilePermission(appUuid: Uuid, mode: FileAccessMode): PermissionDecision = PermissionDecision.Denied

    override suspend fun grantPluginFile(appUuid: Uuid, scope: String, mode: FileAccessMode, handle: String): FileHandleInfo? =
        FileHandleInfo(scope, FileEntryKind.File, scope, mode)

    override suspend fun revokePluginFile(appUuid: Uuid, scope: String): Unit = Unit

    override fun getAllPlugins(): List<PluginMetadata> = emptyList()

    override fun observe(
        caller: PluginCaller,
        plugin: PluginMetadata,
        category: String,
        item: String,
        properties: List<String>?,
        iconPixelSize: IconPixelSize?,
        limit: Int?,
    ): Flow<SourceUpdate> = emptyFlow()

    override suspend fun read(
        caller: PluginCaller,
        plugin: PluginMetadata,
        category: String,
        item: String,
        properties: List<String>?,
        timeout: Duration,
    ): SourceUpdate = SourceUpdate.Error(PluginErrors.PLUGIN_UNAVAILABLE, "fake")

    override suspend fun invoke(
        caller: PluginCaller,
        plugin: PluginMetadata,
        action: String,
        args: JsonObject,
        timeout: Duration?,
    ): ActionResult = ActionResult.error(PluginErrors.PLUGIN_UNAVAILABLE, "fake")

    override suspend fun getLatestTimestamp(): Long? = 0

    override suspend fun getSpO2Readings(start: Long, end: Long): List<SpO2Reading> = emptyList()

    override suspend fun getHealthDataAfter(afterTimestamp: Long): List<HealthDataEntity> = emptyList()

    override suspend fun getOverlayEntriesAfter(
        afterTimestamp: Long,
        types: List<Int>
    ): List<OverlayDataEntity> = emptyList()

    override suspend fun getHealthDataForRange(start: Long, end: Long): List<HealthDataEntity> = emptyList<HealthDataEntity>()
    override suspend fun getDailyAggregates(start: Long, end: Long): List<DailyMovementAggregate> = emptyList<DailyMovementAggregate>()
    override suspend fun getTotalHealthData(start: Long, end: Long): HealthAggregates? = null
    override suspend fun getAverageHeartRate(start: Long, end: Long): Double? = null
    override suspend fun getSleepEntries(start: Long, end: Long): List<OverlayDataEntity> = emptyList<OverlayDataEntity>()
    override suspend fun getDailySleepSession(dayStartEpochSec: Long): DailySleep? = null
    override suspend fun getLatestHeartRateReading(): LatestHeartRate? = null
    override suspend fun getRestingHeartRate(dayStartEpochSec: Long): Int? = null
    override suspend fun getHRZoneMinutes(start: Long, end: Long): Map<Int, Long> = emptyMap<Int, Long>()
    override suspend fun getActivitySessions(start: Long, end: Long): List<OverlayDataEntity> = emptyList<OverlayDataEntity>()
    override suspend fun getTypicalSteps(dayOfWeek: Int): List<Long> = emptyList<Long>()
    override suspend fun getTypicalSleepSeconds(): Long = 0L
    override suspend fun populateDebugHealthData() {}

    override val chatAvailability: StateFlow<ChatAvailability> = MutableStateFlow(ChatAvailability.Ready)
    override val chatFavourites: Flow<List<ChatContact>> = flowOf(emptyList())
    override fun addChatFavourite(name: String, number: String) {}
    override fun removeChatFavourite(id: Uuid) {}
    override fun reorderChatFavourites(ids: List<Uuid>) {}
    override suspend fun chatPhoneNumbers(contactLookupKey: String): List<ChatPhoneNumber> = emptyList()
    override suspend fun sendChatMessage(number: String, text: String): Boolean = true
    override suspend fun testChatShortcut(): Boolean = true
    override fun takeChatShortcutTask(): ChatShortcutTask? = null
    override fun reportChatShortcutResult(
        taskId: String,
        success: Boolean,
        shortcutVersion: Int,
        conversations: List<String>,
        messages: List<String>,
    ) {}
}

internal fun fakeWatches(): List<PebbleDevice> {
    return buildList {
        for (i in 1..8) {
            add(fakeWatch())
        }
    }
}

internal fun fakeWatch(connected: Boolean = Random.nextBoolean()): PebbleDevice {
    val num = Random.nextInt(1111, 9999)
    val name = "Core $num"
    val fakeIdentifier = if (PlatformUtils.IS_JVM) {
        randomMacAddress().asPebbleBleIdentifier()
    } else {
        Uuid.random().toString().asPebbleBleIdentifier()
    }
    return if (connected) {
        val updating = Random.nextBoolean()
        val fwupState = if (updating) {
            val fakeUpdate = FirmwareUpdateCheckResult.FoundUpdate(
                version = FirmwareVersion.from(
                    "v4.9.9-core1",
                    isRecovery = false,
                    gitHash = "",
                    timestamp = Instant.DISTANT_PAST,
                    isDualSlot = false,
                    isSlot0 = false,
                )!!,
                url = "",
                notes = "v4.9.9-core1 is great",
                installsDirectly = true,
            )
            FirmwareUpdater.FirmwareUpdateStatus.InProgress(fakeUpdate, MutableStateFlow(0.47f), FirmwareUpdateTrigger.Ui)
        } else {
            FirmwareUpdater.FirmwareUpdateStatus.NotInProgress.Idle()
        }
        val fwupAvailable = if (!updating && Random.nextBoolean()) {
            FirmwareUpdateCheckResult.FoundUpdate(
                version = FirmwareVersion.from(
                    "v4.9.9-core2",
                    isRecovery = false,
                    gitHash = "",
                    timestamp = kotlin.time.Instant.DISTANT_PAST,
                    isDualSlot = false,
                    isSlot0 = false,
                )!!,
                url = "http://something",
                notes = "update!!",
                installsDirectly = true,
            )
        } else {
            null
        }
        FakeConnectedDevice(
            identifier = fakeIdentifier,
            firmwareUpdateAvailable = FirmwareUpdateCheckState(false, fwupAvailable),
            firmwareUpdateState = fwupState,
            name = name,
            nickname = null,
            connectionFailureInfo = null,
        )
    } else {
        object : DiscoveredPebbleDevice {
            override val identifier = fakeIdentifier
            override val name: String = "Fake 1234"
            override val nickname: String? = "Faker 1234"
            override val connectionFailureInfo: ConnectionFailureInfo? = null

            override fun connect() {
            }
        }
    }
}

internal class FakeConnectedDevice(
    override val identifier: PebbleIdentifier,
    override val firmwareUpdateAvailable: FirmwareUpdateCheckState,
    override val firmwareUpdateState: FirmwareUpdater.FirmwareUpdateStatus,
    override val name: String,
    override val nickname: String?,
    override val color: WatchColor = run {
        val white = Random.nextBoolean()
        if (white) {
            WatchColor.Pebble2DuoWhite
        } else {
            WatchColor.Pebble2DuoBlack
        }
    },
    override val watchType: WatchHardwarePlatform = WatchHardwarePlatform.CORE_ASTERIX,
    override val lastConnected: Instant = Instant.DISTANT_PAST,
    override val serial: String = "XXXXXXXXXXXX",
    override val runningFwVersion: String = "v1.2.3-core",
    override val connectionFailureInfo: ConnectionFailureInfo?,
    override val usingBtClassic: Boolean = false,
    override val capabilities: Set<ProtocolCapsFlag> = emptySet()
) : ConnectedPebbleDevice {

    override fun forget() {}
    override fun setNickname(nickname: String?) {
    }

    override fun connect() {}

    override fun disconnect() {}
    override val reversePpogVersion: ReversePpogVersion? = null

    override suspend fun sendPing(cookie: UInt): UInt = cookie

    override fun resetIntoPrf() {}

    override fun createCoreDump() {}
    override fun factoryReset() {}

    override suspend fun sendPPMessage(bytes: ByteArray) {}

    override suspend fun sendPPMessage(ppMessage: PebblePacket) {}

    override val inboundMessages: Flow<PebblePacket> = MutableSharedFlow()
    override val rawInboundMessages: Flow<ByteArray> = MutableSharedFlow()

    override fun sideloadFirmware(path: Path, trigger: FirmwareUpdateTrigger) {}

    override fun updateFirmware(update: FirmwareUpdateCheckResult.FoundUpdate, trigger: FirmwareUpdateTrigger) {}

    override fun checkforFirmwareUpdate(force: Boolean) {}

    override suspend fun launchApp(uuid: Uuid) {}

    override suspend fun stopApp(uuid: Uuid) {}

    override val runningApp: StateFlow<Uuid?> = MutableStateFlow(null)
    override val previousApp: StateFlow<Uuid?> = MutableStateFlow(null)
    override val watchInfo: WatchInfo = WatchInfo(
        runningFwVersion = FirmwareVersion.from(
            runningFwVersion,
            isRecovery = false,
            gitHash = "",
            timestamp = kotlin.time.Instant.DISTANT_PAST,
            isDualSlot = false,
            isSlot0 = false,
        )!!,
        recoveryFwVersion = FirmwareVersion.from(
            runningFwVersion,
            isRecovery = true,
            gitHash = "",
            timestamp = kotlin.time.Instant.DISTANT_PAST,
            isDualSlot = false,
            isSlot0 = false,
        )!!,
        platform = watchType,
        bootloaderTimestamp = kotlin.time.Instant.DISTANT_PAST,
        board = "board",
        serial = serial,
        btAddress = "11:22:33:44:55:66",
        resourceCrc = -9999999,
        resourceTimestamp = kotlin.time.Instant.DISTANT_PAST,
        language = "en-GB",
        languageVersion = 1,
        capabilities = emptySet(),
        isUnfaithful = false,
        healthInsightsVersion = null,
        javascriptVersion = null,
        color = color,
    )

    override suspend fun updateTime() {}
    override suspend fun updateTimeIfNeeded() {}

    override fun inboundAppMessages(appUuid: Uuid): Flow<AppMessageData> {
        return MutableSharedFlow()
    }

    override val transactionSequence: Iterator<UByte> = iterator { }

    override suspend fun sendAppMessage(appMessageData: AppMessageData): AppMessageResult =
        AppMessageResult.ACK(appMessageData.transactionId)

    override suspend fun sendAppMessageResult(appMessageResult: AppMessageResult) {}

    override suspend fun gatherLogs(): Path? = null

    override suspend fun getCoreDump(unread: Boolean): Path? = null

    override suspend fun updateTrack(track: MusicTrack) {}

    override suspend fun updatePlaybackState(
        state: PlaybackState,
        trackPosMs: UInt,
        playbackRatePct: UInt,
        shuffle: Boolean,
        repeatType: RepeatType,
        skipSeeksWithinTrack: Boolean,
    ) {
    }

    override suspend fun updatePlayerInfo(packageId: String, name: String) {}

    override suspend fun updateVolumeInfo(volumePercent: UByte) {}

    override val musicActions: Flow<MusicAction> = MutableSharedFlow()
    override val updateRequestTrigger: Flow<Unit> = MutableSharedFlow()

    @Deprecated("Use more generic currentCompanionAppSession instead and cast if necessary")
    override val currentPKJSSession: StateFlow<PKJSApp?> = MutableStateFlow(null)
    override val currentCompanionAppSessions: StateFlow<List<CompanionApp>> = MutableStateFlow(emptyList())

    override suspend fun startDevConnection(forceLan: Boolean) {}
    override suspend fun stopDevConnection() {}
    override val devConnectionActive: StateFlow<Boolean> = MutableStateFlow(false)
    override val devConnectionError: StateFlow<String?> = MutableStateFlow(null)
    override val batteryLevel: Int? = 50
    override suspend fun takeScreenshot(): PebbleBitmap {
        // Return an orange square as a placeholder
        return PebbleBitmap(144, 168, IntArray(144 * 168) { 0xFFFA4A36.toInt() })
    }

    override suspend fun setActiveLanguage(pack: WatchLanguagePack?): Boolean = false

    override suspend fun listLanguagePacks(): List<WatchLanguagePack> = emptyList()

    override suspend fun removeLanguagePack(pack: WatchLanguagePack): Boolean = false

    override fun installLanguagePack(path: Path, name: String, activate: Boolean) {
    }

    override fun installLanguagePack(url: String, name: String, activate: Boolean) {
    }

    override val languagePackInstallState: LanguagePackInstallState =
        LanguagePackInstallState.Idle()
    override val installedLanguagePack: InstalledLanguagePack? = null

    override suspend fun requestHealthData(fullSync: Boolean): Boolean = true
}

internal class FakeConnectedDeviceInRecovery(
    override val identifier: PebbleIdentifier,
    override val firmwareUpdateAvailable: FirmwareUpdateCheckState,
    override val firmwareUpdateState: FirmwareUpdater.FirmwareUpdateStatus,
    override val name: String,
    override val nickname: String?,
    override val color: WatchColor = run {
        val white = Random.nextBoolean()
        if (white) {
            WatchColor.Pebble2DuoWhite
        } else {
            WatchColor.Pebble2DuoBlack
        }
    },
    override val watchType: WatchHardwarePlatform = WatchHardwarePlatform.CORE_ASTERIX,
    override val lastConnected: Instant = Instant.DISTANT_PAST,
    override val serial: String = "XXXXXXXXXXXX",
    override val runningFwVersion: String = "v1.2.3-core",
    override val connectionFailureInfo: ConnectionFailureInfo?,
    override val usingBtClassic: Boolean = false,
    override val capabilities: Set<ProtocolCapsFlag> = emptySet(),
) : ConnectedPebbleDeviceInRecovery {

    override fun forget() {}
    override fun setNickname(nickname: String?) {
    }

    override fun connect() {}

    override fun disconnect() {}
    override val reversePpogVersion: ReversePpogVersion? = null

    override fun sideloadFirmware(path: Path, trigger: FirmwareUpdateTrigger) {}

    override fun updateFirmware(update: FirmwareUpdateCheckResult.FoundUpdate, trigger: FirmwareUpdateTrigger) {}

    override fun checkforFirmwareUpdate(force: Boolean) {}

    override val watchInfo: WatchInfo = WatchInfo(
        runningFwVersion = FirmwareVersion.from(
            runningFwVersion,
            isRecovery = false,
            gitHash = "",
            timestamp = kotlin.time.Instant.DISTANT_PAST,
            isDualSlot = false,
            isSlot0 = false,
        )!!,
        recoveryFwVersion = FirmwareVersion.from(
            runningFwVersion,
            isRecovery = true,
            gitHash = "",
            timestamp = kotlin.time.Instant.DISTANT_PAST,
            isDualSlot = false,
            isSlot0 = false,
        )!!,
        platform = watchType,
        bootloaderTimestamp = kotlin.time.Instant.DISTANT_PAST,
        board = "board",
        serial = serial,
        btAddress = "11:22:33:44:55:66",
        resourceCrc = -9999999,
        resourceTimestamp = kotlin.time.Instant.DISTANT_PAST,
        language = "en-GB",
        languageVersion = 1,
        capabilities = emptySet(),
        isUnfaithful = false,
        healthInsightsVersion = null,
        javascriptVersion = null,
        color = color,
    )

    override suspend fun startDevConnection(forceLan: Boolean) {}
    override suspend fun stopDevConnection() {}
    override val devConnectionActive: StateFlow<Boolean> = MutableStateFlow(false)
    override val devConnectionError: StateFlow<String?> = MutableStateFlow(null)
    override val batteryLevel: Int? = 50

    override suspend fun gatherLogs(): Path? {
        return null
    }

    override suspend fun getCoreDump(unread: Boolean): Path? {
        return null
    }
}

private val fakeNotificationApps by lazy { fakeNotificationApps() }

internal fun fakeNotificationApps(): List<NotificationAppItem> {
    return buildList {
        for (i in 1..50) {
            add(fakeNotificationApp())
        }
    }
}

internal fun fakeNotificationApp(): NotificationAppItem {
    return NotificationAppItem(
        name = randomName(),
        packageName = randomName(),
        muteState = if (Random.nextBoolean()) MuteState.Always else MuteState.Never,
        channelGroups = if (Random.nextBoolean()) emptyList() else fakeChannelGroups(),
        stateUpdated = Instant.DISTANT_PAST.asMillisecond(),
        lastNotified = Instant.DISTANT_PAST.asMillisecond(),
        vibePatternName = null,
        colorName = null,
        iconCode = null,
        allowDuplicates = false,
    )
}

internal fun fakeChannelGroups(): List<ChannelGroup> {
    return buildList {
        for (i in 1..Random.nextInt(2, 5)) {
            add(
                ChannelGroup(
                    id = randomName(),
                    name = randomName(),
                    channels = fakeChannels(),
                )
            )
        }
    }
}

internal fun fakeChannels(): List<ChannelItem> {
    return buildList {
        for (i in 1..Random.nextInt(1, 8)) {
            add(
                ChannelItem(
                    id = randomName(),
                    name = randomName(),
                    muteState = if (Random.nextBoolean()) MuteState.Always else MuteState.Never,
                )
            )
        }
    }
}

internal val fakeLockerEntries: List<LockerWrapper> by lazy { fakeLockerEntries() }

internal fun fakeLockerEntries(): List<LockerWrapper> {
    return buildList {
        for (i in 1..40) {
            add(fakeLockerEntry())
        }
    }
}

internal fun randomName(): String {
    val length = Random.nextInt(5, 20)
    val allowedChars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    return (1..length)
        .map { allowedChars[Random.nextInt(0, allowedChars.length)] }
        .joinToString("")
}

internal fun randomMacAddress(): String {
    val allowedChars = "0123456789ABCDEF"
    return (1..6).joinToString(":") {
        (1..2).map {
            allowedChars[Random.nextInt(
                0,
                allowedChars.length
            )]
        }.joinToString("")
    }
}

internal fun fakeLockerEntry(): LockerWrapper {
    val appType = if (Random.nextBoolean()) AppType.Watchface else AppType.Watchapp
    return LockerWrapper.NormalApp(
        properties = AppProperties(
            id = Uuid.random(),
            type = appType,
            title = randomName(),
            developerName = "Core Devices",
            platforms = listOf(
                AppPlatform(
                    watchType = WatchType.CHALK,
                    screenshotImageUrl = "https://assets2.rebble.io/180x180/ZiFWSDWHTwearl6RNBNA",
                    listImageUrl = "https://assets2.rebble.io/exact/180x180/LVK5AGVeS1ufpR8NNk7C",
                    iconImageUrl = "",
                ),
                AppPlatform(
                    watchType = WatchType.DIORITE,
                    screenshotImageUrl = "https://assets2.rebble.io/144x168/u8q7BQv0QjGkLXy4WydA",
                    listImageUrl = "https://assets2.rebble.io/exact/144x168/LVK5AGVeS1ufpR8NNk7C",
                    iconImageUrl = "",
                ), AppPlatform(
                    watchType = WatchType.BASALT,
                    screenshotImageUrl = "https://assets2.rebble.io/144x168/LVK5AGVeS1ufpR8NNk7C",
                    listImageUrl = "https://assets2.rebble.io/exact/144x168/LVK5AGVeS1ufpR8NNk7C",
                    iconImageUrl = "",
                ),
                AppPlatform(
                    watchType = WatchType.APLITE,
                    screenshotImageUrl = "https://assets2.rebble.io/144x168/7fNxWcZ3RZ2clRNWA68Q",
                    listImageUrl = "https://assets2.rebble.io/exact/144x168/LVK5AGVeS1ufpR8NNk7C",
                    iconImageUrl = "",
                )
            ),
            version = "1.0",
            hearts = 50,
            category = "fun stuff",
            iosCompanion = null,
            androidCompanion = null,
            order = 0,
            developerId = "123",
            sourceLink = "https://example.com",
            storeId = "6962e51d29173c0009b18f8e",
            capabilities = emptyList(),
        ),
        sideloaded = false,
        configurable = Random.nextBoolean(),
        sync = true,
        hasPlugin = false,
    )
}
