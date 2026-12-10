package coredevices.pebble.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BrowseGallery
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.touchlab.kermit.Logger
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.apps
import coreapp.pebble.generated.resources.faces
import coreapp.pebble.generated.resources.locker_made_for
import coreapp.pebble.generated.resources.locker_my_apps
import coreapp.pebble.generated.resources.locker_my_plugins
import coreapp.pebble.generated.resources.locker_my_watchfaces
import coreapp.pebble.generated.resources.locker_not_compatible
import coreapp.pebble.generated.resources.locker_not_natively_compatible
import coreapp.pebble.generated.resources.locker_order
import coreapp.pebble.generated.resources.locker_order_manually
import coreapp.pebble.generated.resources.locker_order_recently_used
import coreapp.pebble.generated.resources.locker_plugins
import coreapp.pebble.generated.resources.locker_remove_app_failed
import coreapp.pebble.generated.resources.locker_removing_app
import coreapp.pebble.generated.resources.locker_selected
import coreapp.pebble.generated.resources.locker_show_incompatible
import coreapp.pebble.generated.resources.locker_sideloaded_file
import coreapp.pebble.generated.resources.locker_unknown_app_store
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.settings
import coredevices.database.AppstoreSource
import coredevices.database.AppstoreSourceDao
import coredevices.database.HeartsDao
import coredevices.pebble.Platform
import coredevices.pebble.account.FirestoreLocker
import coredevices.pebble.account.FirestoreLockerEntry
import coredevices.pebble.rememberLibPebble
import coredevices.pebble.rememberWatches
import coredevices.pebble.services.AppstoreCache
import coredevices.pebble.services.PEBBLE_FEED_URL
import coredevices.pebble.services.PebbleAccountProvider
import coredevices.pebble.services.PebbleWebServices
import coredevices.pebble.services.SettingsPageState
import coredevices.pebble.services.StoreApplication
import coredevices.pebble.services.StoreCategory
import coredevices.pebble.services.StoreChangelogEntry
import coredevices.pebble.services.StoreSearchResult
import coredevices.pebble.services.isLoggedIn
import coredevices.pebble.services.isRebbleFeed
import coredevices.pebble.services.toLockerEntry
import coredevices.ui.PebbleElevatedButton
import io.rebble.libpebblecommon.SystemAppIDs.KICKSTART_APP_UUID
import io.rebble.libpebblecommon.connection.CommonConnectedDevice
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.KnownPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.database.entity.CompanionApp
import io.rebble.libpebblecommon.locker.AppCapability
import io.rebble.libpebblecommon.locker.AppPlatform
import io.rebble.libpebblecommon.locker.AppType
import io.rebble.libpebblecommon.locker.LockerWrapper
import io.rebble.libpebblecommon.locker.SystemApps
import io.rebble.libpebblecommon.locker.findCompatiblePlatform
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.permissions.InstallReview
import io.rebble.libpebblecommon.permissions.RequestedPermissions
import io.rebble.libpebblecommon.permissions.isLegacyForHealth
import io.rebble.libpebblecommon.permissions.declaredPermissions
import io.rebble.libpebblecommon.web.LockerEntryCompanionApp
import io.rebble.libpebblecommon.web.LockerEntryCompatibility
import io.rebble.libpebblecommon.web.LockerEntryCompatibilityWatchPlatformDetails
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import theme.coreOrange
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlin.uuid.Uuid

private val logger = Logger.withTag("LockerUtil")

@Composable
private fun firestoreLockerContents(): List<FirestoreLockerEntry>? {
    val firestoreLocker: FirestoreLocker = koinInject()
    val firestoreLockerContents by firestoreLocker.locker.collectAsState()
    return firestoreLockerContents
}

@Composable
private fun appstoreSources(): List<AppstoreSource>? {
    val appstoreSourceDao: AppstoreSourceDao = koinInject()
    val appstoreSources by appstoreSourceDao.getAllSources().collectAsState(null)
    return appstoreSources
}

private fun LockerWrapper.findStoreSource(
    firestoreLockerContents: List<FirestoreLockerEntry>?,
    appstoreSources: List<AppstoreSource>?,
): AppstoreSource? {
    val firestoreEntry = firestoreLockerContents?.find { entry ->
        entry.uuid == properties.id
    } ?: return null
    return appstoreSources?.find { source ->
        source.url == firestoreEntry.appstoreSource
    }
}

@Composable
fun appstoreCategories(
    appType: AppType?,
    sources: List<AppstoreSource>?
): Map<AppstoreSource, List<StoreCategory>>? {
    val cache: AppstoreCache = koinInject()
    if (sources == null || appType == null) {
        return null
    }
    val categories by produceState<Map<AppstoreSource, List<StoreCategory>>?>(null) {
        value = sources.associateWith { it.cachedCategoriesOrDefaults(appType, cache) }
    }
    return categories
}

@Composable
fun currentHearts(): Map<Int, Set<String>>? {
    val heartsDao: HeartsDao = koinInject()
    val hearts by heartsDao.getAllHeartsFlow().map { list ->
        buildMap {
            for (h in list) getOrPut(h.sourceId) { mutableSetOf() }.add(h.appId)
        }
    }.collectAsState(null)
    return hearts
}

fun Map<Int, Set<String>>?.hasHeart(sourceId: Int?, appId: String?): Boolean {
    if (sourceId == null || appId == null) {
        return false
    }
    return this?.get(sourceId)?.contains(appId) ?: false
}

@Composable
fun loadLockerEntries(
    type: AppType,
    searchQuery: String,
    watchType: WatchType,
    showIncompatible: Boolean,
    showScaled: Boolean,
    limit: Int,
): List<CommonApp>? {
    val libPebble = rememberLibPebble()
    val lockerQuery = remember(
        type,
        searchQuery,
    ) {
        libPebble.getLocker(
            type = type,
            searchQuery = searchQuery,
            limit = limit,
        )
    }
    val entries by lockerQuery.collectAsState(null)
    val appstoreSources = appstoreSources()
    val firestoreLockerContents = firestoreLockerContents()
    val categories = appstoreCategories(type, appstoreSources)
    if (entries == null || appstoreSources == null || categories == null) {
        return null
    }
    return remember(
        entries,
        watchType,
        appstoreSources,
        firestoreLockerContents,
        showIncompatible,
        showScaled,
    ) {
        entries?.mapNotNull {
            val appstoreSource = it.findStoreSource(firestoreLockerContents, appstoreSources)
            val app = it.asCommonApp(watchType, appstoreSource, categories[appstoreSource])
            if (!showIncompatible && !app.isCompatible) {
                return@mapNotNull null
            }
            if (!showScaled && !app.isNativelyCompatible) {
                return@mapNotNull null
            }
            app
        }
    }
}

@Composable
fun CommonApp.isHearted(): Boolean? {
    val heartsDao: HeartsDao = koinInject()
    if (appstoreSource == null || storeId == null) {
        return null
    }
    val hearted by heartsDao.isHeartedFlow(sourceId = appstoreSource.id, appId = storeId)
        .collectAsState(null)
    return hearted
}

@Composable
fun loadActiveWatchface(watchType: WatchType): CommonApp? {
    val libPebble = rememberLibPebble()
    val fallback = loadLockerEntry(KICKSTART_APP_UUID, watchType)
    val lockerEntry by libPebble.activeWatchface.collectAsState()
    return lockerEntry?.load(watchType) ?: fallback
}

@Composable
fun loadActiveWatchapp(watchType: WatchType): CommonApp? {
    val connectedWatch = connectedWatch() as? ConnectedPebbleDevice ?: return null
    val uuid by connectedWatch.runningApp.collectAsState()
    val lockerEntry = loadLockerEntry(uuid, watchType)
    if (lockerEntry?.type == AppType.Watchapp) return lockerEntry
    return null
}

@Composable
fun loadLockerEntry(uuid: Uuid?, watchType: WatchType): CommonApp? {
    if (uuid == null) {
        return null
    }
    val libPebble = rememberLibPebble()
    val lockerEntry by libPebble.getLockerApp(uuid).collectAsState(null)
    return lockerEntry?.load(watchType)
}

@Composable
fun allCollectionUuids(): List<Uuid>? {
    val libPebble = rememberLibPebble()
    val allCollectionUuids by libPebble.getAllLockerUuids().collectAsState(null)
    return allCollectionUuids
}

@Composable
fun CommonApp.inMyCollection(): Boolean {
    val collectionUuids = allCollectionUuids()
    return remember(this, collectionUuids) {
        when (commonAppType) {
            is CommonAppType.Locker -> true
            is CommonAppType.System -> true
            is CommonAppType.Store -> {
                uuid in collectionUuids.orEmpty()
            }
        }
    }
}

@Composable
private fun LockerWrapper.load(watchType: WatchType): CommonApp? {
    val appstoreSources = appstoreSources()
    val firestoreLockerContents = firestoreLockerContents()
    val categories = appstoreCategories(properties.type, appstoreSources)
    if (appstoreSources == null || categories == null) {
        return null
    }
    return remember(this, watchType, appstoreSources, firestoreLockerContents) {
        val appstoreSource = findStoreSource(firestoreLockerContents, appstoreSources)
        logger.v { "appstoreSource = $appstoreSource" }
        asCommonApp(watchType, appstoreSource, categories[appstoreSource])
    }
}

@Composable
fun CommonApp.SettingsButton(
    navBarNav: NavBarNav,
    topBarParams: TopBarParams,
    connected: Boolean,
) {
    if (hasSettings()) {
        val libPebble = rememberLibPebble()
        val scope = rememberCoroutineScope()
        val settingsEnabled =
            remember(
                this,
                connected
            ) {
                // A plugin's config page is phone-side, so it doesn't need the app synced or a watch.
                type == AppType.Plugin || hasPlugin ||
                    isCompatible && isSynced() && (connected || commonAppType is CommonAppType.System)
            }

        PebbleElevatedButton(
            text = stringResource(UtilRes.string.settings),
            onClick = {
                scope.launch {
                    showSettings(navBarNav, libPebble, topBarParams)
                }
            },
            enabled = settingsEnabled,
            icon = Icons.Default.Settings,
            contentDescription = stringResource(UtilRes.string.settings),
            primaryColor = false,
            modifier = Modifier.padding(5.dp),
        )
    }
}

@Composable
fun CommonApp.CompatibilityWarning(topBarParams: TopBarParams) {
    if (!isCompatible) {
        val incompatibleText = stringResource(Res.string.locker_not_compatible)
        IconButton(
            modifier = Modifier.size(16.dp).padding(top = 1.dp, end = 6.dp, bottom = 5.dp),
            onClick = {
                topBarParams.showSnackbar(incompatibleText)
            },
        ) {
            Icon(
                Icons.Filled.Block,
                contentDescription = incompatibleText,
                modifier = Modifier.fillMaxSize(),
                tint = coreOrange,
            )
        }
    } else if (!isNativelyCompatible) {
        val scaledText = stringResource(Res.string.locker_not_natively_compatible)
        IconButton(
            modifier = Modifier.size(16.dp).padding(top = 1.dp, end = 6.dp, bottom = 5.dp),
            onClick = {
                topBarParams.showSnackbar(scaledText)
            },
        ) {
            Icon(
                Icons.Filled.AspectRatio,
                contentDescription = scaledText,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

fun WatchType.modelDescription() = when (this) {
    WatchType.APLITE -> "Pebble"
    WatchType.BASALT -> "Pebble Time"
    WatchType.CHALK -> "Pebble Time Round"
    WatchType.DIORITE -> "Pebble 2"
    WatchType.EMERY -> "Pebble Time 2"
    WatchType.FLINT -> "Pebble 2 Duo"
    WatchType.GABBRO -> "Pebble Round 2"
}

@Composable
fun lastConnectedWatch(): KnownPebbleDevice? {
    val watches = rememberWatches()
    val lastConnectedWatch = remember(watches) {
        watches.orEmpty().sortedWith(PebbleDeviceComparator).filterIsInstance<KnownPebbleDevice>()
            .firstOrNull()
    }
    return lastConnectedWatch
}

@Composable
fun connectedWatch(): CommonConnectedDevice? {
    val libPebble = rememberLibPebble()
    val watchesFiltered = remember {
        libPebble.watches.map { it.filterIsInstance<CommonConnectedDevice>() }
    }
    val watches by watchesFiltered.collectAsState(null)
    val lastConnectedWatch = remember(watches) {
        watches?.firstOrNull()
    }
    return lastConnectedWatch
}

private suspend fun AppstoreSource.cachedCategoriesOrDefaultsForType(
    appType: AppType,
    cache: AppstoreCache
): List<StoreCategory> {
    return cache.readCategories(appType, this) ?: when (appType) {
        AppType.Watchface -> DEFAULT_CATEGORIES_FACES
        AppType.Watchapp -> DEFAULT_CATEGORIES_APPS
        AppType.Plugin -> emptyList()
    }
}

suspend fun AppstoreSource.cachedCategoriesOrDefaults(
    appType: AppType?,
    cache: AppstoreCache
): List<StoreCategory> {
    return when (appType) {
        null -> cachedCategoriesOrDefaultsForType(
            AppType.Watchapp,
            cache
        ) + cachedCategoriesOrDefaultsForType(AppType.Watchface, cache)

        else -> cachedCategoriesOrDefaultsForType(appType, cache)
    }
}

data class CommonApp(
    val title: String,
    val developerName: String,
    val uuid: Uuid,
    val androidCompanion: CompanionApp?,
    val commonAppType: CommonAppType,
    val type: AppType,
    val category: String?,
    val version: String?,
    val listImageUrl: String?,
    val listImageTintable: Boolean = false,
    val screenshotImageUrl: String?,
    val isCompatible: Boolean,
    val isNativelyCompatible: Boolean,
    val hearts: Int?,
    val description: String?,
    val developerId: String?,
    val categorySlug: String?,
    val storeId: String?,
    val sourceLink: String?,
    val appstoreSource: AppstoreSource?,
    val capabilities: List<AppCapability>,
    val hasPlugin: Boolean = false,
)

interface CommonAppTypeLocal {
    val order: Int
}

sealed class CommonAppType {
    data class Locker(
        val sideloaded: Boolean,
        val configurable: Boolean,
        val sync: Boolean,
        override val order: Int,
        val hiddenInLauncher: Boolean = false,
    ) : CommonAppType(), CommonAppTypeLocal

    data class Store(
        val storeApp: StoreApplication?,
        val storeSource: AppstoreSource,
        val headerImageUrl: String?,
        val allScreenshotUrls: List<String>,
        val addHeartUrl: String?,
        val removeHeartUrl: String?,
        val publishedDate: Instant?,
        val developerLink: String?,
        val changelog: List<StoreChangelogEntry>,
        val settingsPageState: SettingsPageState?,
        val contactable: Boolean,
    ) : CommonAppType()

    data class System(
        val app: SystemApps,
        override val order: Int,
    ) : CommonAppType(), CommonAppTypeLocal
}

fun LockerWrapper.asCommonApp(
    watchType: WatchType?,
    appstoreSource: AppstoreSource?,
    categories: List<StoreCategory>?,
): CommonApp {
    val compatiblePlatform = findCompatiblePlatform(watchType)
    val anyPlatform = properties.platforms.firstOrNull()
    return CommonApp(
        title = properties.title,
        developerName = properties.developerName,
        uuid = properties.id,
        androidCompanion = properties.androidCompanion,
        commonAppType = when (this) {
            is LockerWrapper.NormalApp -> CommonAppType.Locker(
                sideloaded = sideloaded,
                configurable = configurable,
                sync = sync,
                order = properties.order,
                hiddenInLauncher = hiddenInLauncher,
            )

            is LockerWrapper.SystemApp -> CommonAppType.System(
                app = systemApp,
                order = properties.order,
            )
        },
        type = properties.type,
        category = properties.category,
        version = properties.version,
        listImageUrl = compatiblePlatform?.listImageUrl ?: anyPlatform?.listImageUrl,
        listImageTintable = (compatiblePlatform ?: anyPlatform)?.listImageTintable == true,
        screenshotImageUrl = compatiblePlatform?.screenshotImageUrl
            ?: anyPlatform?.screenshotImageUrl,
        // Plugins run on the phone, so they're compatible with any (or no) connected watch.
        isCompatible = properties.type == AppType.Plugin || compatiblePlatform.isCompatible(),
        hearts = when (this) {
            is LockerWrapper.NormalApp -> properties.hearts
            is LockerWrapper.SystemApp -> null
        },
        description = compatiblePlatform?.description ?: anyPlatform?.description,
        isNativelyCompatible = when (this) {
            is LockerWrapper.NormalApp -> {
                when {
                    properties.type == AppType.Plugin -> true
                    watchType != null && watchType.performsScaling() -> properties.platforms.any { it.watchType == watchType }
                    else -> true
                }
            }

            is LockerWrapper.SystemApp -> true
        },
        developerId = properties.developerId,
        categorySlug = categories?.firstOrNull { it.name == properties.category }?.slug,
        storeId = properties.storeId,
        sourceLink = properties.sourceLink,
        appstoreSource = appstoreSource,
        capabilities = properties.capabilities,
        hasPlugin = this is LockerWrapper.NormalApp && hasPlugin,
    )
}

fun WatchType.performsScaling(): Boolean = when (this) {
    WatchType.EMERY, WatchType.GABBRO -> true
    else -> false
}

fun WatchType.shortName(): String = when (this) {
    WatchType.APLITE -> "OG"
    WatchType.BASALT -> "PT"
    WatchType.CHALK -> "PTR"
    WatchType.DIORITE -> "P2"
    WatchType.FLINT -> "P2D"
    WatchType.EMERY -> "PT2"
    WatchType.GABBRO -> "PR2"
}

fun StoreApplication.asCommonApp(
    watchType: WatchType,
    platform: Platform,
    source: AppstoreSource,
    categories: List<StoreCategory>,
): CommonApp? {
    val appType = AppType.fromString(type)
    if (appType == null) {
        logger.w { "StoreApplication.asCommonApp() unknown type: $type" }
        return null
    }
    if (latestRelease == null) {
        logger.w { "StoreApplication.asCommonApp() missing latestRelease" }
        return null
    }
    return CommonApp(
        title = title,
        developerName = author,
        uuid = Uuid.parse(uuid ?: return null),
        androidCompanion = companions.android?.asCompanionApp(),
        commonAppType = CommonAppType.Store(
            storeSource = source,
            storeApp = this,
            headerImageUrl = headerImage,
            allScreenshotUrls = screenshotImages.mapNotNull { it.values.firstOrNull() },
            addHeartUrl = links.addHeart,
            removeHeartUrl = links.removeHeart,
            publishedDate = latestRelease.publishedDate ?: publishedDate,
            developerLink = website,
            changelog = changelog,
            settingsPageState = latestRelease.settingsPageState,
            contactable = contactable,
        ),
        type = appType,
        category = category,
        version = latestRelease.version,
        listImageUrl = listImage.values.firstOrNull(),
        listImageTintable = iconTintable,
        screenshotImageUrl = screenshotImages.firstOrNull()?.values?.firstOrNull(),
        isCompatible = appType == AppType.Plugin || compatibility.isCompatible(watchType, platform),
        hearts = hearts,
        description = description,
        isNativelyCompatible = when {
            appType == AppType.Plugin -> true
            watchType.performsScaling() -> {
                when {
                    // If store doesn't report binary info, mark as compatible
                    hardwarePlatforms == null -> true
                    // If store has binary info, only natively compatible if there is a matching binary
                    else -> hardwarePlatforms.any { it.name == watchType.codename && it.pebbleProcessInfoFlags != null }
                }
            }

            else -> true
        },
        storeId = id,
        developerId = developerId,
        sourceLink = this.source,
        categorySlug = categories.firstOrNull { it.id == categoryId }?.slug,
        appstoreSource = source,
        capabilities = AppCapability.fromString(capabilities),
        hasPlugin = plugin != null,
    )
}


fun StoreSearchResult.asCommonApp(
    watchType: WatchType,
    platform: Platform,
    source: AppstoreSource,
): CommonApp? {
    val appType = AppType.fromString(type)
    if (appType == null) {
        logger.w { "StoreApplication.asCommonApp() unknown type: $type" }
        return null
    }
    val screenshotWatchType = watchType.getBestVariant(assetCollections.map { it.hardwarePlatform })
    val screenshotPlatform =
        screenshotWatchType?.let { assetCollections.find { it.hardwarePlatform == screenshotWatchType.codename } }
    return CommonApp(
        title = title,
        developerName = author,
        uuid = Uuid.parse(uuid),
        androidCompanion = null,
        commonAppType = CommonAppType.Store(
            storeSource = source,
            storeApp = null,
            headerImageUrl = null,
            allScreenshotUrls = emptyList(),
            addHeartUrl = null,
            removeHeartUrl = null,
            developerLink = null,
            publishedDate = null,
            changelog = emptyList(),
            settingsPageState = null,
            contactable = false,
        ),
        type = appType,
        category = category,
        version = null,
        listImageUrl = listImage,
        listImageTintable = iconTintable,
        screenshotImageUrl = screenshotPlatform?.screenshots?.firstOrNull()
            ?: screenshotImages.firstOrNull(),
        isCompatible = appType == AppType.Plugin || compatibility.isCompatible(watchType, platform),
        hearts = hearts,
        description = description,
        isNativelyCompatible = when {
            appType == AppType.Plugin -> true
            watchType.performsScaling() -> {
                val platformCompatibility = compatibility.findPlatform(watchType)
                // Mark as compatible if API doesn't set the field
                platformCompatibility?.hasBinary == null || platformCompatibility.hasBinary == true
            }

            else -> true
        },
        storeId = id,
        developerId = null,
        sourceLink = null,
        categorySlug = null,
        appstoreSource = source,
        capabilities = emptyList(),
    )
}

fun AppType.icon(): ImageVector = when (this) {
    AppType.Watchface -> Icons.Filled.BrowseGallery
    AppType.Watchapp -> Icons.Filled.AutoAwesomeMotion
    AppType.Plugin -> Icons.Filled.Power
}

fun CommonAppType.canStartApp(): Boolean = when (this) {
    is CommonAppType.Locker -> true
    is CommonAppType.Store -> false
    is CommonAppType.System -> true
}

/** The listing doesn't say whether the app has PKJS, so assume it does. */
internal fun StoreApplication.requestedPermissions() = RequestedPermissions(
    declared = declaredPermissions(usesPermissions, manifestVersion ?: 1),
    hasPkjs = true,
    hasCompanionApp = companions.android != null || companions.ios != null,
    hasAndroidCompanion = companions.android != null,
    pebbleKit2Packages = pebbleKit2Packages,
    hasHealth = AppCapability.Health.code in capabilities.orEmpty(),
    legacyForHealth = isLegacyForHealth(hardwarePlatforms.orEmpty().mapNotNull { it.sdkVersion }),
)

class NativeLockerAddUtil(
    private val libPebble: LibPebble,
    private val pebbleAccountProvider: PebbleAccountProvider,
    private val webServices: PebbleWebServices,
    private val firestoreLocker: FirestoreLocker,
) {
    /** Null if there's nothing to ask. */
    suspend fun review(app: CommonAppType.Store): InstallReview? {
        val storeApp = app.storeApp ?: return null
        val uuid = storeApp.uuid ?: return null
        return libPebble.reviewInstall(Uuid.parse(uuid), storeApp.title, storeApp.requestedPermissions())
    }

    suspend fun addAppToLocker(
        app: CommonAppType.Store,
        source: AppstoreSource,
        granted: Map<String, Boolean?>,
    ): Boolean {
        val storeApp = app.storeApp
        if (storeApp == null || storeApp.uuid == null) {
            logger.w { "storeApp is null or has no uuid" }
            return false
        }
        // Replacing an app from elsewhere is only for AppReplacements, which erases its data first.
        if (installedElsewhere(libPebble, firestoreLocker, Uuid.parse(storeApp.uuid), source.url) != null) {
            logger.w { "Not adding ${storeApp.uuid}: it's installed from somewhere else" }
            return false
        }
        val useLegacyLockerApiToAdd = pebbleAccountProvider.isLoggedIn() && source.isRebbleFeed()
        val lockerEntry = if (useLegacyLockerApiToAdd) {
            webServices.addToLegacyLockerWithResponse(storeApp.uuid)?.application
        } else {
            storeApp.toLockerEntry(source.url, timelineToken = null)
        }
        if (lockerEntry == null) {
            logger.w { "failed to add to locker" }
            return false
        }
        libPebble.addAppToLocker(lockerEntry, granted)
        // Don't delay return for this
        GlobalScope.launch {
            webServices.addToLocker(
                app,
                timelineToken = lockerEntry.userToken,
            )
        }
        return true
    }

    suspend fun removeFromLocker(
        source: AppstoreSource?,
        uuid: Uuid,
    ): Boolean {
        val removed = libPebble.removeApp(uuid)
        if (source == null) {
            return removed
        }
        if (pebbleAccountProvider.isLoggedIn()) {
            webServices.removeFromLegacyLocker(uuid)
        }
        return removed
    }
}

/** An installed app that a same-UUID app from somewhere else would replace, erasing its data. */
data class ReplacedApp(
    val uuid: Uuid,
    val title: String,
    val installedSource: AppstoreSource?,
    val installedFrom: String,
    val newFrom: String,
)

class AppReplacements(
    private val libPebble: LibPebble,
    private val firestoreLocker: FirestoreLocker,
    private val appstoreSourceDao: AppstoreSourceDao,
    private val nativeLockerAddUtil: NativeLockerAddUtil,
) {
    /** Whether [check] can tell where an installed [uuid] came from: its store is only known once the locker has loaded. */
    fun canCheck(uuid: Uuid): Flow<Boolean> =
        combine(libPebble.getLockerApp(uuid), firestoreLocker.locker) { installed, locker ->
            installed !is LockerWrapper.NormalApp || installed.sideloaded || locker != null
        }

    /** [newSource] is null for a sideload. Null if nothing is installed, or it came from the same place. */
    suspend fun check(uuid: Uuid, newSource: AppstoreSource?): ReplacedApp? {
        val (installed, installedSourceUrl) = installedElsewhere(libPebble, firestoreLocker, uuid, newSource?.url) ?: return null
        val installedSource = appstoreSourceDao.getAllSources().first().firstOrNull { it.url == installedSourceUrl }
        val installedFrom = when (installedSourceUrl) {
            null -> getString(Res.string.locker_sideloaded_file)
            UNKNOWN_SOURCE -> getString(Res.string.locker_unknown_app_store)
            else -> installedSource?.title ?: installedSourceUrl
        }
        return ReplacedApp(uuid, installed.properties.title, installedSource, installedFrom, newSource?.title ?: getString(Res.string.locker_sideloaded_file))
    }

    /**
     * Removes [replaced] with its data, then runs [then]. Removing a sideload can bring back the user's
     * store copy of it, which goes to [onStillInstalled] instead. Outlives the calling screen: removing
     * waits for the watch.
     */
    fun replace(
        replaced: ReplacedApp,
        newSource: AppstoreSource?,
        snackbars: SnackbarDisplay,
        onStillInstalled: (ReplacedApp) -> Unit,
        onFailed: () -> Unit = {},
        then: suspend () -> Unit,
    ) {
        GlobalScope.launch {
            snackbars.showSnackbar(getString(Res.string.locker_removing_app, replaced.title))
            if (!nativeLockerAddUtil.removeFromLocker(replaced.installedSource, replaced.uuid)) {
                snackbars.showSnackbar(getString(Res.string.locker_remove_app_failed, replaced.title))
                onFailed()
                return@launch
            }
            val stillInstalled = check(replaced.uuid, newSource)
            if (stillInstalled == null) then() else onStillInstalled(stillInstalled)
        }
    }

}

private const val UNKNOWN_SOURCE = ""

/** The installed [uuid] and the URL of its store, if it came from somewhere other than [newSourceUrl] (null: a sideload). */
private suspend fun installedElsewhere(
    libPebble: LibPebble,
    firestoreLocker: FirestoreLocker,
    uuid: Uuid,
    newSourceUrl: String?,
): Pair<LockerWrapper.NormalApp, String?>? {
    val installed = libPebble.getLockerApp(uuid).first() as? LockerWrapper.NormalApp ?: return null
    val installedSourceUrl = installedSourceUrl(uuid, installed.sideloaded, firestoreLocker.locker.value)
    return (installed to installedSourceUrl).takeIf { installedSourceUrl != newSourceUrl }
}

/** Null for a sideloaded app; a store the locker doesn't name matches no store. */
internal fun installedSourceUrl(uuid: Uuid, sideloaded: Boolean, locker: List<FirestoreLockerEntry>?): String? =
    if (sideloaded) null else locker?.firstOrNull { it.uuid == uuid }?.appstoreSource ?: UNKNOWN_SOURCE

fun CommonApp.showOnMainLockerScreen(): Boolean = when (commonAppType) {
    is CommonAppType.Locker, is CommonAppType.Store -> true
    // Don't show system apps here (they'd always take up all the horizontal space). Show system
    // watchfaces.
    is CommonAppType.System -> type == AppType.Watchface
}

fun CommonApp.isSynced(): Boolean = when (commonAppType) {
    is CommonAppType.Locker -> commonAppType.sync
    is CommonAppType.Store -> false
    is CommonAppType.System -> true
}

/**
 * Our store only publishes [AppCapability.WebSignIn] for our own apps, so it counts only for a pbw
 * downloaded from our store. Debug builds also trust sideloaded copies, for developing them.
 */
fun LockerWrapper.mayUseWebSignIn(debugBuild: Boolean): Boolean {
    if (AppCapability.WebSignIn !in properties.capabilities) return false
    if (debugBuild) return true
    return this is LockerWrapper.NormalApp && !sideloaded && properties.pbwUrl?.startsWith("$PEBBLE_FEED_URL/") == true
}

fun LockerWrapper.isSynced(): Boolean = when (this) {
    is LockerWrapper.NormalApp -> sync
    is LockerWrapper.SystemApp -> true
}

fun AppPlatform?.isCompatible(): Boolean = this != null

fun LockerEntryCompanionApp.asCompanionApp(): CompanionApp = CompanionApp(
    id = id,
    icon = icon,
    name = name,
    url = url,
    required = required,
    pebblekitVersion = pebblekitVersion,
)

fun AppType.myCollectionName(): StringResource = when (this) {
    AppType.Watchface -> Res.string.locker_my_watchfaces
    AppType.Watchapp -> Res.string.locker_my_apps
    AppType.Plugin -> Res.string.locker_my_plugins
}

fun AppType.shortName(): StringResource = when (this) {
    AppType.Watchface -> Res.string.faces
    AppType.Watchapp -> Res.string.apps
    AppType.Plugin -> Res.string.locker_plugins
}

private var hasShownScrollHint = false

@Composable
fun AppsFilterRow(
    selectedType: MutableState<AppType>?,
    sharedLockerViewModel: SharedLockerViewModel,
    showWatchfaceOrderSetting: Boolean,
) {
    val tabTypes = AppType.entries
    val scrollState = rememberScrollState()
    LaunchedEffect(hasShownScrollHint) {
        if (!hasShownScrollHint && scrollState.maxValue > 0) {
            hasShownScrollHint = true
            // Wait a small bit for the layout to settle and user to focus
            delay(500.milliseconds)

            // Scroll right 60dp (approximate)
            scrollState.animateScrollTo(
                value = 150,
                animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing)
            )
            // Wait a moment at the "peek" position
            delay(200)
            // Scroll back to start
            scrollState.animateScrollTo(
                value = 0,
                animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing)
            )
        }
    }
    Column(
        modifier = Modifier.padding(top = 0.dp, bottom = 4.dp, start = 12.dp, end = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (selectedType != null) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().height(37.dp),
            ) {
                tabTypes.forEachIndexed { index, appType ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = tabTypes.size
                        ),
                        selected = selectedType.value == appType,
                        onClick = { selectedType.value = appType },
                        icon = { },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(0.dp)
                            ) {
                                Icon(
                                    appType.icon(),
                                    contentDescription = stringResource(appType.shortName()),
                                    modifier = Modifier.size(22.dp).padding(0.dp)
                                )
                                Spacer(modifier = Modifier.width(7.dp))
                                Text(
                                    stringResource(appType.shortName()),
                                    lineHeight = 13.sp,
                                    modifier = Modifier.padding(0.dp),
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = LocalTextStyle.current.fontSize),
                                )
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                        modifier = Modifier.padding(0.dp)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(scrollState),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (sharedLockerViewModel.watchType.value.performsScaling()) {
                val madeForText = stringResource(Res.string.locker_made_for, sharedLockerViewModel.watchType.value.shortName())
                FilterChip(
                    selected = !sharedLockerViewModel.showScaled.value,
                    onClick = {
                        sharedLockerViewModel.showScaled.value =
                            !sharedLockerViewModel.showScaled.value
                    },
                    label = { Text(madeForText) },
                    modifier = Modifier.padding(horizontal = 4.dp),
                    leadingIcon = if (!sharedLockerViewModel.showScaled.value) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Done,
                                contentDescription = madeForText,
                                modifier = Modifier.size(FilterChipDefaults.IconSize)
                            )
                        }
                    } else {
                        null
                    },
                )
            }
            if (showWatchfaceOrderSetting) {
                val orderExpanded = remember { mutableStateOf(false) }
                val selectedOrderMode = remember(sharedLockerViewModel.orderWatchfacesByLastUsed.value) {
                    WatchfaceFilterMode.from(sharedLockerViewModel.orderWatchfacesByLastUsed.value)
                }
                Box(modifier = Modifier.padding(horizontal = 4.dp)) {
                    FilterChip(
                        onClick = { orderExpanded.value = !orderExpanded.value },
                        label = { Text(stringResource(Res.string.locker_order)) },
                        selected = false,
                        leadingIcon = {
                            Icon(
                                imageVector = selectedOrderMode.icon,
                                contentDescription = stringResource(selectedOrderMode.description),
                            )
                        },
                    )
                    DropdownMenu(
                        expanded = orderExpanded.value,
                        onDismissRequest = { orderExpanded.value = false }
                    ) {
                        val libPebble = rememberLibPebble()
                        WatchfaceFilterMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                onClick = {
                                    val config = libPebble.config.value
                                    libPebble.updateConfig(
                                        config.copy(
                                            watchConfig = config.watchConfig.copy(
                                                orderWatchfacesByLastUsed = mode.orderWatchfacesByLastUsed,
                                            )
                                        )
                                    )
                                    orderExpanded.value = false
                                },
                                text = { Text(stringResource(mode.description)) },
                                trailingIcon = {
                                    Icon(
                                            imageVector = mode.icon,
                                            contentDescription = stringResource(mode.description),
                                        )
                                },
                                leadingIcon = if (mode == selectedOrderMode) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Done,
                                            contentDescription = stringResource(Res.string.locker_selected),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                } else { null },
                            )
                        }
                    }
                }
            }
            if (sharedLockerViewModel.showWatchTypeDropdown.value) {
                val watchTypeExpanded = remember { mutableStateOf(false) }
                Box(modifier = Modifier.padding(horizontal = 4.dp)) {
                    FilterChip(
                        onClick = { watchTypeExpanded.value = !watchTypeExpanded.value },
                        label = { Text(sharedLockerViewModel.watchType.value.modelDescription()) },
                        selected = false,
                    )
                    DropdownMenu(
                        expanded = watchTypeExpanded.value,
                        onDismissRequest = { watchTypeExpanded.value = false }
                    ) {
                        WatchType.entries.forEach { watchType ->
                            DropdownMenuItem(
                                onClick = { sharedLockerViewModel.watchType.value = watchType },
                                text = { Text(watchType.modelDescription()) },
                                leadingIcon = if (watchType ==  sharedLockerViewModel.watchType.value) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Done,
                                            contentDescription = stringResource(Res.string.locker_selected),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                } else { null },
                            )
                        }
                    }
                }
            }
            FilterChip(
                selected = sharedLockerViewModel.showIncompatible.value,
                onClick = {
                    sharedLockerViewModel.showIncompatible.value =
                        !sharedLockerViewModel.showIncompatible.value
                },
                label = { Text(stringResource(Res.string.locker_show_incompatible)) },
                modifier = Modifier.padding(horizontal = 4.dp),
                leadingIcon = if (sharedLockerViewModel.showIncompatible.value) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Done,
                            contentDescription = stringResource(Res.string.locker_show_incompatible),
                            modifier = Modifier.size(FilterChipDefaults.IconSize)
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}

enum class WatchfaceFilterMode(
    val orderWatchfacesByLastUsed: Boolean,
    val icon: ImageVector,
    val description: StringResource,
) {
    MostRecent(true, Icons.Default.Schedule, Res.string.locker_order_recently_used),
    Manual(false, Icons.Default.Reorder, Res.string.locker_order_manually),
    ;

    companion object {
        fun from(orderWatchfacesByLastUsed: Boolean): WatchfaceFilterMode = entries.first { it.orderWatchfacesByLastUsed == orderWatchfacesByLastUsed }
    }
}

fun LockerEntryCompatibility.isCompatible(watchType: WatchType, platform: Platform): Boolean {
    if (platform == Platform.IOS && !ios.supported) return false
    if (platform == Platform.Android && !android.supported) return false
    val appVariants = buildSet {
        if (aplite.supported) add(WatchType.APLITE)
        if (basalt.supported) add(WatchType.BASALT)
        if (chalk.supported) add(WatchType.CHALK)
        if (diorite.supported) add(WatchType.DIORITE)
        if (emery.supported) add(WatchType.EMERY)
        if (flint?.supported == true) add(WatchType.FLINT)
        if (gabbro?.supported == true) add(WatchType.GABBRO)
    }
    return watchType.getCompatibleAppVariants().intersect(appVariants).isNotEmpty()
}

fun LockerEntryCompatibility.findPlatform(watchType: WatchType): LockerEntryCompatibilityWatchPlatformDetails? {
    return when (watchType) {
        WatchType.APLITE -> aplite
        WatchType.BASALT -> basalt
        WatchType.CHALK -> chalk
        WatchType.DIORITE -> diorite
        WatchType.EMERY -> emery
        WatchType.FLINT -> flint
        WatchType.GABBRO -> gabbro
    }
}

val DEFAULT_CATEGORIES_FACES = listOf(
    StoreCategory(
        applicationIds = emptyList(),
        color = "ffffff",
        icon = emptyMap(),
        id = "528d3ef2dc7b5f580700000a",
        links = mapOf("apps" to "/api/v1/apps/category/faces"),
        name = "Faces",
        slug = "faces"
    ),
)

val DEFAULT_CATEGORIES_APPS = listOf(
    StoreCategory(
        applicationIds = emptyList(),
        color = "3db9e6",
        icon = mapOf("88x88" to "https://assets2.rebble.io/88x88/0QTBuPgXR8GAOMW0fJaA"),
        id = "5261a8fb3b773043d500000c",
        links = mapOf("apps" to "/api/v1/apps/category/daily"),
        name = "Daily",
        slug = "daily"
    ),
    StoreCategory(
        applicationIds = emptyList(),
        color = "fdbf37",
        icon = mapOf("88x88" to "https://assets2.rebble.io/88x88/Lhxn2MNYQruUOPNkreOs"),
        id = "5261a8fb3b773043d500000f",
        links = mapOf("apps" to "/api/v1/apps/category/tools-and-utilities"),
        name = "Tools & Utilities",
        slug = "tools-and-utilities"
    ),
    StoreCategory(
        applicationIds = emptyList(),
        color = "FF9000",
        icon = mapOf("88x88" to "https://assets2.rebble.io/88x88/WLi53fwzS2CKqMOAytF7"),
        id = "5261a8fb3b773043d5000001",
        links = mapOf("apps" to "/api/v1/apps/category/notifications"),
        name = "Notifications",
        slug = "notifications"
    ),
    StoreCategory(
        applicationIds = emptyList(),
        color = "fc4b4b",
        icon = mapOf("88x88" to "https://assets2.rebble.io/88x88/TpLgG0W6TT6Pt6Nm3t91"),
        id = "5261a8fb3b773043d5000008",
        links = mapOf("apps" to "/api/v1/apps/category/remotes"),
        name = "Remotes",
        slug = "remotes"
    ),
    StoreCategory(
        applicationIds = emptyList(),
        color = "98D500",
        icon = mapOf("88x88" to "https://assets2.rebble.io/88x88/xeW2tf3BSmWWBRyfmCZn"),
        id = "5261a8fb3b773043d5000004",
        links = mapOf("apps" to "/api/v1/apps/category/health-and-fitness"),
        name = "Health & Fitness",
        slug = "health-and-fitness"
    ),
    StoreCategory(
        applicationIds = emptyList(),
        color = "b57ad3",
        icon = mapOf("88x88" to "https://assets2.rebble.io/88x88/Xji7xwyYSzqR1ANNhTyi"),
        id = "5261a8fb3b773043d5000012",
        links = mapOf("apps" to "/api/v1/apps/category/games"),
        name = "Games",
        slug = "games"
    ),
)
