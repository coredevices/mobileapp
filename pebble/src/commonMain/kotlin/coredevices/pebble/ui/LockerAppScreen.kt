package coredevices.pebble.ui

import CommonRoutes
import PlatformShareLauncher
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import coil3.compose.AsyncImage
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.health
import coreapp.pebble.generated.resources.locker_add_app_failed
import coreapp.pebble.generated.resources.locker_add_to_watch
import coreapp.pebble.generated.resources.locker_banner
import coreapp.pebble.generated.resources.locker_capability_health_description
import coreapp.pebble.generated.resources.locker_capability_location
import coreapp.pebble.generated.resources.locker_capability_location_description
import coreapp.pebble.generated.resources.locker_capability_timeline
import coreapp.pebble.generated.resources.locker_capability_timeline_description
import coreapp.pebble.generated.resources.locker_capability_web_sign_in
import coreapp.pebble.generated.resources.locker_capability_web_sign_in_description
import coreapp.pebble.generated.resources.locker_changelog
import coreapp.pebble.generated.resources.locker_developer_title
import coreapp.pebble.generated.resources.locker_dismiss
import coreapp.pebble.generated.resources.locker_external_link
import coreapp.pebble.generated.resources.locker_heart_failed
import coreapp.pebble.generated.resources.locker_hearts
import coreapp.pebble.generated.resources.locker_load_failed
import coreapp.pebble.generated.resources.locker_loading_app
import coreapp.pebble.generated.resources.locker_move_to_top
import coreapp.pebble.generated.resources.locker_share
import coreapp.pebble.generated.resources.locker_show_in_launcher
import coreapp.pebble.generated.resources.locker_no_connected_watch
import coreapp.pebble.generated.resources.locker_no_settings
import coreapp.pebble.generated.resources.locker_not_compatible_with
import coreapp.pebble.generated.resources.locker_not_on_watch
import coreapp.pebble.generated.resources.locker_on_watch
import coreapp.pebble.generated.resources.locker_property_battery_impact
import coreapp.pebble.generated.resources.locker_property_changelog
import coreapp.pebble.generated.resources.locker_property_companion
import coreapp.pebble.generated.resources.locker_property_contact_developer
import coreapp.pebble.generated.resources.locker_property_description
import coreapp.pebble.generated.resources.locker_property_developer
import coreapp.pebble.generated.resources.locker_property_get_help
import coreapp.pebble.generated.resources.locker_property_plugin_code
import coreapp.pebble.generated.resources.locker_property_source_code
import coreapp.pebble.generated.resources.locker_property_store
import coreapp.pebble.generated.resources.locker_property_version
import coreapp.pebble.generated.resources.locker_property_website_link
import coreapp.pebble.generated.resources.locker_remove_app_message
import coreapp.pebble.generated.resources.locker_remove_app_title
import coreapp.pebble.generated.resources.locker_remove_heart_failed
import coreapp.pebble.generated.resources.locker_removed_app
import coreapp.pebble.generated.resources.locker_removing_app
import coreapp.pebble.generated.resources.locker_report_bug
import coreapp.pebble.generated.resources.locker_running_on_watch
import coreapp.pebble.generated.resources.locker_screenshot
import coreapp.pebble.generated.resources.locker_send_message
import coreapp.pebble.generated.resources.locker_settings_failed
import coreapp.pebble.generated.resources.locker_settings_page_broken
import coreapp.pebble.generated.resources.locker_start_app
import coreapp.pebble.generated.resources.locker_start_watchface
import coreapp.pebble.generated.resources.locker_sync_failed
import coreapp.pebble.generated.resources.locker_type_plugin
import coreapp.pebble.generated.resources.locker_type_watchapp
import coreapp.pebble.generated.resources.locker_type_watchface
import coreapp.pebble.generated.resources.locker_unknown_version
import coreapp.pebble.generated.resources.locker_version_sideloaded
import coreapp.pebble.generated.resources.locker_view
import coreapp.pebble.generated.resources.locker_view_source
import coreapp.pebble.generated.resources.locker_waiting_to_sync
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.add
import coreapp.util.generated.resources.remove
import coredevices.database.AppstoreSource
import coredevices.database.AppstoreSourceDao
import coredevices.pebble.Platform
import coredevices.pebble.rememberLibPebble
import coredevices.pebble.services.AppstoreService
import coredevices.pebble.services.PEBBLE_FEED_URL
import coredevices.pebble.services.SettingsPageState
import coredevices.pebble.services.isPebbleFeed
import coredevices.pebble.services.pluginMetadata
import coredevices.ui.ConfirmDialog
import coredevices.ui.PebbleElevatedButton
import io.ktor.http.URLProtocol
import io.ktor.http.parseUrl
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.PebbleIdentifier
import io.rebble.libpebblecommon.locker.AppCapability
import io.rebble.libpebblecommon.locker.AppType
import io.rebble.libpebblecommon.locker.SystemApps
import io.rebble.libpebblecommon.locker.orderIndexForInsert
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.permissions.InstallReview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format.Padding
import kotlinx.datetime.format.char
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.parameter.parametersOf
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.flowOf
import kotlin.uuid.Uuid

private val logger = Logger.withTag("LockerAppScreen")

/** App store developer id of Pebble's own apps (eric@repebble.com). */
private const val PEBBLE_DEVELOPER_ID = "52d8a44faef8d590d3000029"

class LockerAppViewModel(
//    private val pebbleWebServices: RealPebbleWebServices,
    private val platform: Platform,
) : ViewModel(), KoinComponent {
//    var storeEntries by mutableStateOf<List<AppVariant>?>(null)
    var addedToLocker by mutableStateOf(false)
    var selectedStoreEntry by mutableStateOf<CommonApp?>(null)
    var hearts by mutableStateOf<Int?>(null)
    var loadingFromStore = false

    fun loadAppFromStore(id: String, watchType: WatchType, source: AppstoreSource, useCache: Boolean) {
        val service = get<AppstoreService> { parametersOf(source) }
        viewModelScope.launch {
            loadingFromStore = true
            val result = service.fetchAppStoreApp(id, watchType, useCache)?.data?.firstOrNull()
//            if (result != null) {
//                storeEntries = getAppVariants(Uuid.parse(result.uuid), watchType, sources)
//            }
            selectedStoreEntry = result?.asCommonApp(
                watchType = watchType,
                platform = platform,
                source = source,
                categories = service.cachedCategoriesOrDefaults(AppType.fromString(result.type)),
            ).also {
                hearts = it?.hearts
            }
            loadingFromStore = false
        }
    }

    fun serviceFor(entry: CommonApp) = get<AppstoreService> { parametersOf(entry.appstoreSource) }

//    private suspend fun getAppVariants(
//        uuid: Uuid,
//        watchType: WatchType,
//        storeSources: List<Pair<String, AppstoreSource>>? = null,
//    ): List<AppVariant> {
//        val sources = storeSources ?: pebbleWebServices.searchUuidInSources(uuid)
//        return sources.map { (id, source) ->
//            val service = get<AppstoreService> { parametersOf(source) }
//            //TODO: Search by uuid instead of id to get all variants, id is source-specific except for OG apps
//            viewModelScope.async(Dispatchers.IO) {
//                val result = service.fetchAppStoreApp(id, watchType)
//                val categories = result?.data?.firstOrNull()?.let { service.fetchCategories(AppType.fromString(it.type)!!) }
//                result?.data?.map { appEntry ->
//                    appEntry.asCommonApp(watchType, platform, source, categories)?.let { app ->
//                        AppVariant(
//                            source = source,
//                            app = app
//                        )
//                    }
//                } ?: emptyList()
//            }
//        }.awaitAll().flatten().filterNotNull().sortedBy { it.app.version ?: "0" }.reversed()
//    }
}

//data class AppVariant(
//    val source: AppstoreSource,
//    val app: CommonApp,
//)

@Composable
private fun appstoreSourceFromId(id: Int?): AppstoreSource? {
    val storeSourceDao: AppstoreSourceDao = koinInject()
    val storeSource by produceState<AppstoreSource?>(null, id) {
        value = id?.let { storeSourceDao.getSourceById(it) }
    }
    return storeSource
}

@Composable
fun LockerAppScreen(topBarParams: TopBarParams, uuid: Uuid?, navBarNav: NavBarNav, storeId: String?, storeSourceId: Int?) {
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val scope = rememberCoroutineScope()
        val libPebble = rememberLibPebble()
        val lastConnectedWatch = lastConnectedWatch()
        val runningApp by (lastConnectedWatch as? ConnectedPebbleDevice)?.runningApp?.collectAsState(
            null
        ) ?: mutableStateOf(null)
        val appIsRunning = runningApp == uuid
        val connected = lastConnectedWatch is ConnectedPebbleDevice
        val viewModel = koinViewModel<LockerAppViewModel>()
        val sharedViewModel: SharedLockerViewModel = koinInject()
        sharedViewModel.Init()
        var showRemoveConfirmDialog = remember { mutableStateOf(false) }
        var loadingToWatch by remember { mutableStateOf(false) }

        val lockerEntry = loadLockerEntry(uuid, sharedViewModel.watchType.value)
        val entry = remember(lockerEntry, viewModel.selectedStoreEntry) {
            lockerEntry ?: viewModel.selectedStoreEntry
        }
        val storeEntry = viewModel.selectedStoreEntry
        val commonAppStore =
            remember(storeEntry) { storeEntry?.commonAppType as? CommonAppType.Store }
        val storeSource = appstoreSourceFromId(storeSourceId)
        val platform: Platform = koinInject()
        val urlLauncher = LocalUriHandler.current
        val nativeLockerAddUtil: NativeLockerAddUtil = koinInject()
        var adding by remember { mutableStateOf(false) }
        var storeReview by remember { mutableStateOf<InstallReview?>(null) }
        var storeReplacing by remember { mutableStateOf<ReplacedApp?>(null) }
        val appReplacements: AppReplacements = koinInject()

        fun reloadFromStore(useCache: Boolean) {
            if (storeId != null && storeSource != null) {
                viewModel.loadAppFromStore(
                    id = storeId,
                    watchType = sharedViewModel.watchType.value,
                    source = storeSource,
                    useCache = useCache,
                )
            }
        }

        LaunchedEffect(storeId, storeSource, sharedViewModel.watchType.value) {
            reloadFromStore(useCache = true)
        }

        LaunchedEffect(entry) {
            topBarParams.searchAvailable(null)
            topBarParams.actions {
                if (entry != null) {
                    ConfirmDialog(
                        show = showRemoveConfirmDialog,
                        title = stringResource(Res.string.locker_remove_app_title, entry.title),
                        text = stringResource(Res.string.locker_remove_app_message),
                        onConfirm = {
                            // Store apps stay here to show the store listing; nothing to show otherwise
                            if (viewModel.selectedStoreEntry == null) {
                                navBarNav.goBack()
                            }
                            // Don't use local scope: that will die because we moved back
                            GlobalScope.launch {
                                logger.d { "removing app ${entry.uuid}" }
                                topBarParams.showSnackbar(getString(Res.string.locker_removing_app, entry.title))
                                val removed = nativeLockerAddUtil.removeFromLocker(storeSource, entry.uuid)
                                logger.d { "removed = $removed" }
                                topBarParams.showSnackbar(getString(Res.string.locker_removed_app, entry.title))
                            }
                        },
                        confirmText = stringResource(UtilRes.string.remove),
                    )
                }
                val showRemove = entry?.commonAppType is CommonAppType.Locker
                if (showRemove) {
                    TopBarIconButtonWithToolTip(
                        onClick = { showRemoveConfirmDialog.value = true },
                        icon = Icons.Filled.Delete,
                        description = stringResource(UtilRes.string.remove),
                        enabled = !showRemoveConfirmDialog.value,
                    )
                }
            }
            topBarParams.title(entry?.type?.let { getString(it.typeName()) } ?: "")
        }
        PullToRefreshBox(
            isRefreshing = viewModel.loadingFromStore,
            onRefresh = { reloadFromStore(useCache = false) },
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 5.dp)
            ) {
                entry?.let { entry ->
                    val storeUrl = remember(entry.storeId, entry.appstoreSource, storeId, storeSource) {
                        val resolvedStoreId = entry.storeId ?: storeId
                        val resolvedSourceUrl = (entry.appstoreSource ?: storeSource)?.url
                        if (resolvedStoreId != null && resolvedSourceUrl == PEBBLE_FEED_URL) {
                            "https://apps.repebble.com/$resolvedStoreId"
                        } else {
                            null
                        }
                    }
                    if (commonAppStore?.headerImageUrl != null) {
                        AsyncImage(
                            model = commonAppStore.headerImageUrl,
                            contentDescription = stringResource(Res.string.locker_banner),
                            modifier = Modifier.fillMaxWidth().padding(10.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.FillWidth,
                        )
                    }
                    Row {
                        AppImage(
                            entry = entry,
                            modifier = Modifier.padding(10.dp).clip(RoundedCornerShape(12.dp)),
                            size = 140.dp,
                        )
                        Column(modifier = Modifier.padding(horizontal = 5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (entry.type == AppType.Watchapp && !entry.listImageUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = entry.listImageUrl,
                                        contentDescription = null,
                                        modifier = Modifier.size(28.dp),
                                        colorFilter = entry.listImageColorFilter(),
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                }
                                Text(
                                    text = entry.title,
                                    fontSize = 22.sp,
                                    modifier = Modifier.padding(vertical = 5.dp),
                                )
                            }
                            Row {
                                Text(
                                    text = entry.developerName,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    lineHeight = 11.sp,
                                )
                            }
                            val hearts = if (viewModel.hearts != null) {
                                viewModel.hearts
                            } else {
                                entry.hearts
                            }
                            val isHearted = entry.isHearted()
                            if (hearts != null && isHearted != null) {
                                Row(
                                    modifier = Modifier.padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val service = remember(entry) { viewModel.serviceFor(entry) }
                                    val loggedInForHearts = remember(entry) { service.isLoggedIn() }
                                    val addUrl = commonAppStore?.addHeartUrl
                                    val removeUrl = commonAppStore?.removeHeartUrl
                                    var isChanging by remember { mutableStateOf(false) }
                                    val canAddAndRemove =
                                        loggedInForHearts && addUrl != null && removeUrl != null && entry.storeId != null && !isChanging
                                    val icon = remember(entry, isHearted) {
                                        when {
                                            isHearted -> Icons.Outlined.Favorite
                                            else -> Icons.Outlined.FavoriteBorder
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            if (entry.storeId == null) {
                                                return@IconButton
                                            }
                                            scope.launch {
                                                if (canAddAndRemove) {
                                                    if (!isHearted) {
                                                        isChanging = true
                                                        val result =
                                                            service.addHeart(addUrl, entry.storeId)
                                                        isChanging = false
                                                        if (result) {
                                                            viewModel.hearts?.let {
                                                                viewModel.hearts = it + 1
                                                            }
                                                            reloadFromStore(useCache = false)
                                                        } else {
                                                            topBarParams.showSnackbar(getString(Res.string.locker_heart_failed))
                                                        }
                                                    } else {
                                                        isChanging = true
                                                        val result = service.removeHeart(
                                                            removeUrl,
                                                            entry.storeId
                                                        )
                                                        isChanging = false
                                                        if (result) {
                                                            viewModel.hearts?.let {
                                                                viewModel.hearts = it - 1
                                                            }
                                                            reloadFromStore(useCache = false)
                                                        } else {
                                                            topBarParams.showSnackbar(getString(Res.string.locker_remove_heart_failed))
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier.animateContentSize(),
                                        enabled = canAddAndRemove,
                                    ) {
                                        Icon(
                                            icon,
                                            contentDescription = stringResource(Res.string.locker_hearts),
                                            tint = if (isHearted) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                LocalContentColor.current
                                            },
                                        )
                                    }
                                    Text(
                                        text = "$hearts",
                                        modifier = Modifier.padding(start = 5.dp),
                                    )
                                }
                            }
                            if (entry.type == AppType.Watchapp) {
                                entry.category?.let {
                                    Spacer(Modifier.height(5.dp))
                                    FilterChip(
                                        true,
                                        onClick = {
                                            if (entry.categorySlug != null && storeSource != null) {
                                                navBarNav.navigateTo(
                                                    PebbleNavBarRoutes.AppStoreCollectionRoute(
                                                        sourceId = storeSource.id,
                                                        path = "category/${entry.categorySlug}",
                                                        title = entry.category
                                                    )
                                                )
                                            }
                                        },
                                        label = { Text(entry.category) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            val watchName = lastConnectedWatch?.displayName() ?: ""
                            val onWatchText = if (entry.type == AppType.Plugin) {
                                null // Plugins run on the phone; they're never on the watch.
                            } else if (entry.isCompatible && entry.isSynced()) {
                                if (appIsRunning) {
                                    stringResource(Res.string.locker_running_on_watch, watchName)
                                } else {
                                    stringResource(Res.string.locker_on_watch, watchName)
                                }
                            } else if (!entry.isCompatible) {
                                stringResource(Res.string.locker_not_compatible_with, watchName)
                            } else if (entry.commonAppType !is CommonAppType.Store) {
                                stringResource(Res.string.locker_not_on_watch, watchName)
                            } else {
                                null
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                entry.CompatibilityWarning(topBarParams)
                                if (onWatchText != null) {
                                    Text(
                                        onWatchText,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }

                    val connectedIdentifier = lastConnectedWatch?.identifier
                    val showStartApp =
                        entry.isCompatible && entry.commonAppType.canStartApp() && !appIsRunning
                                && !viewModel.addedToLocker && entry.type != AppType.Plugin
                    if (showStartApp) {
                        val text = if (entry.type == AppType.Watchapp) {
                            stringResource(Res.string.locker_start_app)
                        } else {
                            stringResource(Res.string.locker_start_watchface)
                        }
                        PebbleElevatedButton(
                            text = text,
                            onClick = {
                                // Global scope because it could take a second to download/sync/load app
                                GlobalScope.launch {
                                    if (connectedIdentifier != null) {
                                        loadingToWatch = true
                                        libPebble.launchApp(
                                            entry,
                                            topBarParams,
                                            connectedIdentifier
                                        )
                                        loadingToWatch = false
                                    }
                                }
                            },
                            enabled = connected && !loadingToWatch,
                            icon = Icons.Default.PlayCircle,
                            contentDescription = text,
                            primaryColor = true,
                            modifier = Modifier.padding(5.dp),
                        )
                    }
                    if (entry.commonAppType is CommonAppType.Store && !viewModel.addedToLocker) {
//                    val hasUuidConflict = remember(viewModel.storeEntries) { // One store has multiple entries with same uuid
//                        viewModel.storeEntries?.let {
//                            it.distinctBy { it.source.url }.size < it.size
//                        } ?: false
//                    }
//                    var variantsExpanded by remember { mutableStateOf(false) }
                        Row(
                            Modifier.padding(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val storeApp = entry.commonAppType
                            fun addToWatch(granted: Map<String, Boolean?>) {
                                // Global scope because it could take a second to download/sync/load app
                                GlobalScope.launch {
                                    val watch = lastConnectedWatch as? ConnectedPebbleDevice
                                    viewModel.addedToLocker = true
                                    val addResult = nativeLockerAddUtil.addAppToLocker(
                                        storeApp,
                                        storeApp.storeSource,
                                        granted,
                                    )
                                    if (!addResult) {
                                        topBarParams.showSnackbar(getString(Res.string.locker_add_app_failed))
                                        return@launch
                                    }
                                    // A plugin-only app runs on the phone: nothing to sync or open on the watch.
                                    if (watch != null && entry.type != AppType.Plugin) {
                                        libPebble.launchApp(
                                            entry = entry,
                                            snackbarDisplay = topBarParams,
                                            connectedIdentifier = watch.identifier,
                                        )
                                    }
                                }
                            }
                            suspend fun reviewAndAdd() {
                                val review = nativeLockerAddUtil.review(storeApp)
                                if (review == null) addToWatch(emptyMap()) else storeReview = review
                            }
                            storeReview?.let { review ->
                                InstallReviewDialog(review) { granted ->
                                    storeReview = null
                                    if (granted != null) addToWatch(granted) else adding = false
                                }
                            }
                            storeReplacing?.let { replaced ->
                                ReplaceAppDialog(replaced) { replace ->
                                    storeReplacing = null
                                    if (replace) {
                                        appReplacements.replace(
                                            replaced,
                                            newSource = storeApp.storeSource,
                                            snackbars = topBarParams,
                                            onStillInstalled = { storeReplacing = it },
                                            onFailed = { adding = false },
                                        ) { reviewAndAdd() }
                                    } else {
                                        adding = false
                                    }
                                }
                            }
                            val storeUuid = remember(storeApp) { storeApp.storeApp?.uuid?.let(Uuid::parse) }
                            val canCheckReplacement by remember(storeUuid) {
                                storeUuid?.let(appReplacements::canCheck) ?: flowOf(true)
                            }.collectAsState(false)
                            val addText = if (entry.type == AppType.Plugin) stringResource(UtilRes.string.add) else stringResource(Res.string.locker_add_to_watch)
                            PebbleElevatedButton(
                                text = addText,
                                onClick = {
                                    adding = true
                                    scope.launch {
                                        val replaced = storeUuid?.let { appReplacements.check(it, storeApp.storeSource) }
                                        if (replaced == null) reviewAndAdd() else storeReplacing = replaced
                                    }
                                },
                                enabled = !adding && canCheckReplacement,
                                icon = Icons.Default.Add,
                                contentDescription = addText,
                                primaryColor = true,
                                modifier = Modifier.padding(end = 8.dp),
                            )
//                        if (viewModel.storeEntries != null && (viewModel.storeEntries?.size ?: 1) > 1) {
//                            ExposedDropdownMenuBox(
//                                expanded = variantsExpanded,
//                                onExpandedChange = { variantsExpanded = it },
//                                modifier = Modifier.weight(1f)
//                            ) {
//                                val version = entry.version?.let { "v$it" } ?: "Unknown version"
//                                val textContent = if (hasUuidConflict) {
//                                    "${entry.commonAppType.storeSource.title}: ${entry.title} ($version)"
//                                } else {
//                                    "${entry.commonAppType.storeSource.title} ($version)"
//                                }
//                                TextField(
//                                    value = textContent,
//                                    onValueChange = { },
//                                    readOnly = true,
//                                    singleLine = true,
//                                    trailingIcon = {
//                                        ExposedDropdownMenuDefaults.TrailingIcon(
//                                            expanded = variantsExpanded
//                                        )
//                                    },
//                                    modifier = Modifier
//                                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
//                                )
//                                ExposedDropdownMenu(
//                                    expanded = variantsExpanded,
//                                    onDismissRequest = { variantsExpanded = false }
//                                ) {
//                                    logger.d { "Showing ${viewModel.storeEntries!!.size} variants in dropdown" }
//                                    viewModel.storeEntries!!.forEach { variant ->
//                                        DropdownMenuItem(
//                                            text = {
//                                                if (hasUuidConflict) {
//                                                    Text("${variant.source.title}: ${variant.app.title} (${variant.app.version?.let { "v$it" } ?: "Unknown version"})")
//                                                } else {
//                                                    Text("${variant.source.title} (${variant.app.version?.let { "v$it" } ?: "Unknown version"})")
//                                                }
//                                            },
//                                            onClick = {
//                                                viewModel.selectedStoreEntry = variant.app
//                                                variantsExpanded = false
//                                            }
//                                        )
//                                    }
//                                }
//                            }
//                        }
                        }
                    }

                    Row {
                        entry.SettingsButton(
                            navBarNav = navBarNav,
                            topBarParams = topBarParams,
                            connected = connected,
                        )
                        if (entry.commonAppType is CommonAppTypeLocal && entry.commonAppType.order > 0) {
                            PebbleElevatedButton(
                                text = stringResource(Res.string.locker_move_to_top),
                                onClick = {
                                    scope.launch {
                                        libPebble.setAppOrder(entry.uuid, -1)
                                    }
                                },
                                icon = Icons.Default.VerticalAlignTop,
                                contentDescription = stringResource(Res.string.locker_move_to_top),
                                primaryColor = false,
                                modifier = Modifier.padding(5.dp),
                            )
                        }
                    }
                    if (storeUrl != null) {
                        val platformShareLauncher = koinInject<PlatformShareLauncher>()
                        val shareText = stringResource(Res.string.locker_share)
                        PebbleElevatedButton(
                            text = shareText,
                            onClick = {
                                platformShareLauncher.shareUrl(
                                    url = storeUrl,
                                    title = entry.title,
                                )
                            },
                            icon = Icons.Default.Share,
                            contentDescription = shareText,
                            primaryColor = false,
                            modifier = Modifier.padding(5.dp),
                        )
                    }
                    if (commonAppStore?.settingsPageState == SettingsPageState.PageDoesntLoad) {
                        Row {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                )
                            ) {
                                Text(
                                    text = stringResource(Res.string.locker_settings_page_broken),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(15.dp)
                                )
                            }
                        }
                    }
                    val screenshotsToDisplay = remember(storeEntry) {
                        when (storeEntry?.commonAppType) {
                            is CommonAppType.Store -> {
//                            when (entry.type) {
//                                AppType.Watchface -> entry.commonAppType.allScreenshotUrls.drop(1)
//                                AppType.Watchapp -> entry.commonAppType.allScreenshotUrls
//                            }
                                storeEntry.commonAppType.allScreenshotUrls.drop(1)
                            }

                            else -> emptyList()
                        }
                    }
                    if (screenshotsToDisplay.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            contentPadding = PaddingValues(horizontal = 5.dp),
                        ) {
                            items(screenshotsToDisplay, key = { it }) { screenshotUrl ->
                                AsyncImage(
                                    model = screenshotUrl,
                                    contentDescription = stringResource(Res.string.locker_screenshot),
                                    modifier = Modifier.size(110.dp).clip(RoundedCornerShape(7.dp)),
                                )
                            }
                        }
                    }
                    val storeApp = (entry.commonAppType as? CommonAppType.Store)?.storeApp
                    if (entry.commonAppType is CommonAppType.Locker) {
                        AppPermissionsSection(entry.uuid)
                        AppDataUsageSection(entry.uuid)
                        AppActivitySection(entry.uuid, navBarNav)
                    } else if (storeApp != null) {
                        StorePermissionsSection(storeApp.requestedPermissions())
                    } else if (storeEntry?.capabilities?.isNotEmpty() == true) {
                        FlowRow(modifier = Modifier.padding(5.dp)) {
                            storeEntry.capabilities.forEach { permission ->
                                PermissionItem(permission, topBarParams)
                            }
                        }
                    }
                    val pluginMetadata = remember(entry, storeApp) {
                        libPebble.getAllPlugins().firstOrNull { it.pluginUuid == entry.uuid }
                            ?: storeApp?.pluginMetadata()
                    }
                    pluginMetadata?.let { PluginCapabilitiesSection(it) }
                    Spacer(Modifier.height(5.dp))
                    // Shared minimum width for the name column — grows to fit the widest label.
                    var propertyNameWidthPx by remember { mutableIntStateOf(0) }
                    val density = LocalDensity.current
                    val propertyNameModifier = Modifier
                        .widthIn(min = with(density) { propertyNameWidthPx.toDp() })
                        .onSizeChanged {
                            propertyNameWidthPx = maxOf(propertyNameWidthPx, it.width)
                        }
                    if (platform == Platform.Android && entry.androidCompanion != null) {
                        PropertyRow(
                            name = stringResource(Res.string.locker_property_companion),
                            nameModifier = propertyNameModifier,
                            value = entry.androidCompanion.name,
                            onClick = entry.androidCompanion.url?.let { url ->
                                { urlLauncher.open(url); Unit }
                            },
                        )
                    }
                    val description = viewModel.selectedStoreEntry?.description ?: entry.description
                    if (description != null && description.isNotBlank()) {
                        PropertyRow(
                            name = stringResource(Res.string.locker_property_description),
                            nameModifier = propertyNameModifier,
                            value = description,
                            multiRow = true,
                        )
                    }
                    if (entry.type == AppType.Watchapp && entry.commonAppType is CommonAppType.Locker) {
                        val onWatch = entry.commonAppType.sync
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp),
                        ) {
                            Text(
                                text = stringResource(Res.string.locker_show_in_launcher),
                                color = if (onWatch) Color.Unspecified else Color.Gray,
                            )
                            Switch(
                                checked = !entry.commonAppType.hiddenInLauncher,
                                enabled = onWatch,
                                onCheckedChange = { show ->
                                    scope.launch { libPebble.setAppHiddenInLauncher(entry.uuid, !show) }
                                },
                            )
                        }
                    }

                    val developerTitle = stringResource(Res.string.locker_developer_title, entry.developerName)
                    PropertyRow(
                        name = stringResource(Res.string.locker_property_developer),
                        nameModifier = propertyNameModifier,
                        value = entry.developerName,
                        onClick = if (entry.developerId != null && storeSource != null) {
                            {
                                val developerId = entry.developerId
                                navBarNav.navigateTo(
                                    PebbleNavBarRoutes.AppStoreCollectionRoute(
                                        sourceId = storeSource.id,
                                        path = "dev/$developerId",
                                        title = developerTitle
                                    )
                                )
                            }
                        } else {
                            null
                        },
                        onClickIcon = Icons.AutoMirrored.Default.ArrowForward,
                    )
                    entry.version?.let { version ->
                        val versionText =
                            if (entry.commonAppType is CommonAppType.Locker && entry.commonAppType.sideloaded) {
                                stringResource(Res.string.locker_version_sideloaded, version)
                            } else {
                                version
                            }
                        val updatedDateText = if (commonAppStore?.publishedDate != null) {
                            " - ${
                                PUBLISHED_DATE_FORMAT.format(
                                    commonAppStore.publishedDate
                                        .toLocalDateTime(TimeZone.currentSystemDefault())
                                ).uppercase()
                            }"
                        } else {
                            ""
                        }
                        PropertyRow(
                            name = stringResource(Res.string.locker_property_version),
                            nameModifier = propertyNameModifier,
                            value = "$versionText$updatedDateText"
                        )
                    }
                    commonAppStore?.storeApp?.batteryImpact?.takeIf { it.isNotEmpty() }?.let { impacts ->
                        val connected = sharedViewModel.watchType.value.codename
                        val platform = if (connected in impacts) connected else impacts.keys.first()
                        var showDetails by remember { mutableStateOf(false) }
                        val otherWatchText = if (platform != connected) " (${batteryImpactWatchName(platform, short = true)})" else ""
                        PropertyRow(
                            name = stringResource(Res.string.locker_property_battery_impact),
                            nameModifier = propertyNameModifier,
                            value = impacts.getValue(platform).level.capitalized() + otherWatchText,
                            onClick = { showDetails = true },
                            onClickIcon = Icons.Outlined.Info,
                        )
                        if (showDetails) {
                            BatteryImpactDialog(impacts, initialPlatform = platform, onDismiss = { showDetails = false })
                        }
                    }
                    (viewModel.selectedStoreEntry?.sourceLink ?: entry.sourceLink)?.let { sourceLink ->
                        if (sourceLink.isNotEmpty()) {
                            PropertyRow(
                                name = stringResource(Res.string.locker_property_source_code),
                                nameModifier = propertyNameModifier,
                                value = stringResource(Res.string.locker_external_link),
                                onClick = { urlLauncher.open(sourceLink) }
                            )
                        }
                    }
                    pluginMetadata?.scriptPath?.let { script ->
                        val installed = entry.commonAppType is CommonAppType.Locker
                        val pbwUrl = storeApp?.latestRelease?.pbwFile
                        if (installed || pbwUrl != null) {
                            PropertyRow(
                                name = stringResource(Res.string.locker_property_plugin_code),
                                nameModifier = propertyNameModifier,
                                value = stringResource(Res.string.locker_view_source),
                                onClick = {
                                    navBarNav.navigateTo(
                                        PebbleNavBarRoutes.PluginSourceRoute(
                                            uuid = entry.uuid.toString().takeIf { installed },
                                            pbwUrl = pbwUrl,
                                            script = script,
                                            title = entry.title,
                                        )
                                    )
                                },
                                onClickIcon = Icons.AutoMirrored.Default.ArrowForward,
                            )
                        }
                    }

                    commonAppStore?.developerLink?.let { developerLink ->
                        if (developerLink.isNotEmpty()) {
                            PropertyRow(
                                name = stringResource(Res.string.locker_property_website_link),
                                nameModifier = propertyNameModifier,
                                value = stringResource(Res.string.locker_external_link),
                                onClick = { urlLauncher.open(developerLink) }
                            )
                        }
                    }
                    val contactStoreId = entry.storeId
                    if (entry.developerId == PEBBLE_DEVELOPER_ID) {
                        // Pebble's own apps: file a bug report instead of messaging the developer.
                        // Plugins run on the phone, so they're an Index report unless a watch is connected.
                        PropertyRow(
                            name = stringResource(Res.string.locker_property_get_help),
                            nameModifier = propertyNameModifier,
                            value = stringResource(Res.string.locker_report_bug),
                            onClick = {
                                navBarNav.navigateTo(
                                    CommonRoutes.BugReport(pebble = entry.type != AppType.Plugin || connected)
                                )
                            },
                            onClickIcon = Icons.AutoMirrored.Default.ArrowForward,
                        )
                    } else if (
                        commonAppStore?.contactable == true &&
                        commonAppStore.storeSource.isPebbleFeed() &&
                        contactStoreId != null
                    ) {
                        PropertyRow(
                            name = stringResource(Res.string.locker_property_contact_developer),
                            nameModifier = propertyNameModifier,
                            value = stringResource(Res.string.locker_send_message),
                            onClick = {
                                navBarNav.navigateTo(
                                    PebbleRoutes.ContactDeveloperRoute(
                                        appId = contactStoreId,
                                        appTitle = entry.title,
                                    )
                                )
                            },
                            onClickIcon = Icons.AutoMirrored.Default.ArrowForward,
                        )
                    }
                    commonAppStore?.changelog?.let { changelog ->
                        if (changelog.isNotEmpty()) {
                            val show = remember { mutableStateOf(false) }
                            PropertyRow(
                                name = stringResource(Res.string.locker_property_changelog),
                                nameModifier = propertyNameModifier,
                                value = stringResource(Res.string.locker_view),
                                onClick = { show.value = true },
                                onClickIcon = Icons.AutoMirrored.Default.ArrowForward,
                            )
                            if (show.value) {
                                AlertDialog(
                                    onDismissRequest = {
                                        show.value = false
                                    },
                                    title = { Text(stringResource(Res.string.locker_changelog)) },
                                    text = {
                                        LazyColumn {
                                            items(changelog) { item ->
                                                Row(modifier = Modifier.padding(5.dp)) {
                                                    Text(
                                                        item.version ?: stringResource(Res.string.locker_unknown_version),
                                                        fontSize = 20.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                    Spacer(modifier = Modifier.weight(1f))
                                                    val date = remember(item.publishedDate) {
                                                        item.publishedDate?.let {
                                                            PUBLISHED_DATE_FORMAT.format(
                                                                it.toLocalDateTime(TimeZone.currentSystemDefault())
                                                            ).uppercase()
                                                        } ?: ""
                                                    }
                                                    Text(
                                                        date,
                                                        fontSize = 20.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                                Text(
                                                    item.releaseNotes ?: "\n",
                                                    modifier = Modifier.padding(5.dp)
                                                )
                                            }
                                        }
                                    },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            show.value = false
                                        }) { Text(stringResource(Res.string.locker_dismiss)) }
                                    }
                                )
                            }
                        }
                    }

                    storeSource?.let { storeSource ->
                        val onClick = storeUrl?.let { url ->
                            {
                                urlLauncher.open(url)
                                Unit
                            }
                        }
                        PropertyRow(
                            name = stringResource(Res.string.locker_property_store),
                            nameModifier = propertyNameModifier,
                            value = storeSource.title,
                            onClick = onClick,
                        )
                    }
                }
            }
        }
    }
}

fun UriHandler.open(url : String): Boolean {
    val urlParsed = parseUrl(url)
    if (urlParsed != null && urlParsed.protocolOrNull in listOf(URLProtocol.HTTP, URLProtocol.HTTPS)) {
        try {
            openUri(url)
            return true
        } catch (e: Exception) {
            // No browser / VIEW handler installed (Android Go, stripped ROMs, DPC policy).
            logger.w(e) { "Failed to open URL: $url" }
            return false
        }
    } else {
        logger.w { "Not opening invalid URL: $url" }
        return false
    }
}

@Composable
private fun PropertyRow(
    name: String,
    value: String,
    onClick: (() -> Unit)? = null,
    onClickIcon: ImageVector = Icons.AutoMirrored.Default.Launch,
    multiRow: Boolean = false,
    nameModifier: Modifier = Modifier,
) {
    Row(modifier = Modifier.padding(5.dp).let{
        if (onClick != null) {
            it.then(Modifier.clickable(onClick = onClick))
        } else {
            it
        }
    }) {
        Text(
            text = name,
            color = Color.Gray,
            modifier = nameModifier,
            maxLines = 1
        )
        if (!multiRow) {
            Text(text = value, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
        }
        if (onClick != null) {
            Icon(
                imageVector = onClickIcon,
                contentDescription = null,
                modifier = Modifier.padding(start = 4.dp).align(Alignment.CenterVertically)
            )
        }
    }
    if (multiRow) {
        Text(text = value, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
fun PermissionItem(permission: AppCapability, topBarParams: TopBarParams) {
    val description = stringResource(permission.description())
    AssistChip(
        onClick = {
            topBarParams.showSnackbar(description)
        },
        label = { Text(stringResource(permission.name())) },
        leadingIcon = { Icon(permission.icon(), null) },
        modifier = Modifier.padding(horizontal = 6.dp)
    )
}

fun AppCapability.icon(): ImageVector = when (this) {
    AppCapability.Health -> Icons.Default.HealthAndSafety
    AppCapability.Location -> Icons.Default.LocationSearching
    AppCapability.Timeline -> Icons.Default.LocationOn
    AppCapability.WebSignIn -> Icons.Default.AccountCircle
}

fun AppCapability.name(): StringResource = when (this) {
    AppCapability.Health -> Res.string.health
    AppCapability.Location -> Res.string.locker_capability_location
    AppCapability.Timeline -> Res.string.locker_capability_timeline
    AppCapability.WebSignIn -> Res.string.locker_capability_web_sign_in
}

fun AppCapability.description(): StringResource = when (this) {
    AppCapability.Health -> Res.string.locker_capability_health_description
    AppCapability.Location -> Res.string.locker_capability_location_description
    AppCapability.Timeline -> Res.string.locker_capability_timeline_description
    AppCapability.WebSignIn -> Res.string.locker_capability_web_sign_in_description
}

private fun AppType.typeName(): StringResource = when (this) {
    AppType.Watchface -> Res.string.locker_type_watchface
    AppType.Watchapp -> Res.string.locker_type_watchapp
    AppType.Plugin -> Res.string.locker_type_plugin
}

suspend fun LibPebble.launchApp(
    entry: CommonApp,
    snackbarDisplay: SnackbarDisplay,
    connectedIdentifier: PebbleIdentifier
): Boolean {
    logger.d { "launchApp: ${entry.uuid} - ${entry.title}" }
    val typeText = getString(entry.type.typeName())
    if (!entry.isSynced()) {
        try {
            withTimeout(15.seconds) {
                snackbarDisplay.showSnackbar(getString(Res.string.locker_waiting_to_sync, typeText))
                setAppOrder(entry.uuid, orderIndexForInsert(entry.type))
            }
        } catch (_: TimeoutCancellationException) {
            logger.w { "timed out waiting for order change to sync to watch" }
            snackbarDisplay.showSnackbar(getString(Res.string.locker_sync_failed, typeText))
            return false
        }
    }
    if (!waitUntilAppSyncedToWatch(entry.uuid, connectedIdentifier, 15.seconds)) {
        logger.w { "timed out waiting for blobdb item to sync to watch" }
        snackbarDisplay.showSnackbar(getString(Res.string.locker_sync_failed, typeText))
        return false
    }
    // Give it a small bit of time to settle
    delay(0.5.seconds)
    snackbarDisplay.showSnackbar(getString(Res.string.locker_loading_app, typeText))
    val launched = withTimeoutOrNull(30.seconds) {
        launchApp(entry.uuid)
        true
    }
    logger.d { "launched = $launched" }
    if (launched == null) {
        snackbarDisplay.showSnackbar(getString(Res.string.locker_load_failed, typeText))
        return false
    }
    return true
}

fun SnackbarHostState.showSnackbar(scope: CoroutineScope, message: String) {
    scope.launch {
        showSnackbar(message)
    }
}

fun CommonApp.hasSettings(): Boolean = when (commonAppType) {
    is CommonAppType.Locker -> commonAppType.configurable
    is CommonAppType.System -> commonAppType.app == SystemApps.Chat
    is CommonAppType.Store -> false
}

suspend fun CommonApp.showSettings(
    navBarNav: NavBarNav,
    libPebble: LibPebble,
    topBarParams: TopBarParams,
) {
    when (commonAppType) {
        is CommonAppType.Locker -> {
            val watch = libPebble.watches.first().filterIsInstance<ConnectedPebbleDevice>()
                .firstOrNull()
            if (type == AppType.Plugin || hasPlugin && (watch == null || !isCompatible)) {
                // A plugin's config page is phone-side; no watch or PKJS session to launch.
                val url = libPebble.appConfigPageUrl(uuid) ?: run {
                    topBarParams.showSnackbar(getString(Res.string.locker_no_settings, title))
                    return
                }
                WatchappSettingsUrlCache.put(uuid.toString(), url)
                navBarNav.navigateTo(
                    CommonRoutes.WatchappSettingsRoute(uuid = uuid.toString(), title = title)
                )
                return
            }
            //TODO: Handle multiple watches connected, selector?
            if (watch == null) {
                logger.w("No connected watch found, cannot show settings")
                topBarParams.showSnackbar(getString(Res.string.locker_no_connected_watch))
                return
            }
            val session = if (watch.currentPKJSSession.value?.uuid == uuid) {
                watch.currentPKJSSession.value
            } else {
                logger.d("Launching app $uuid for pkjs settings...")
                libPebble.launchApp(this, topBarParams, watch.identifier)
                watch.currentPKJSSession.first { it?.uuid == uuid }
            }
            if (session?.uuid != uuid) {
                logger.e("PKJS session UUID mismatch: expected $uuid, got ${session?.uuid}")
                topBarParams.showSnackbar(getString(Res.string.locker_settings_failed, title))
            } else {
                logger.d { "Opening app settings for $uuid" }
                val url = libPebble.appConfigPageUrl(uuid) ?: session.requestConfigurationUrl()
                url ?: run {
                    logger.e("No configuration URL returned for app $uuid")
                    topBarParams.showSnackbar(getString(Res.string.locker_settings_failed, title))
                    return
                }
                logger.d { "Got app settings URL" }
                WatchappSettingsUrlCache.put(uuid.toString(), url)
                navBarNav.navigateTo(
                    CommonRoutes.WatchappSettingsRoute(
                        uuid = uuid.toString(),
                        title = title,
                    )
                )
            }
        }

        is CommonAppType.System -> if (commonAppType.app == SystemApps.Chat) {
            navBarNav.navigateTo(
                PebbleNavBarRoutes.WatchSettingsCategoryRoute(Section.Chat.name, TopLevelType.Phone.name)
            )
        }

        is CommonAppType.Store -> Unit
    }
}

private val PUBLISHED_DATE_FORMAT = LocalDateTime.Format {
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    day(Padding.NONE)
    char(',')
    char(' ')
    year()
}