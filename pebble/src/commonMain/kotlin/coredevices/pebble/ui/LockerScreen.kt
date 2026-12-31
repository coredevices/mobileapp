package coredevices.pebble.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.paging.filter
import co.touchlab.kermit.Logger
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.russhwolf.settings.Settings
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.apps
import coreapp.pebble.generated.resources.install_review_title
import coreapp.pebble.generated.resources.locker_active
import coreapp.pebble.generated.resources.locker_clear_filters
import coreapp.pebble.generated.resources.locker_configure_feeds
import coreapp.pebble.generated.resources.locker_from_my_apps
import coreapp.pebble.generated.resources.locker_from_my_watchfaces
import coreapp.pebble.generated.resources.locker_from_store
import coreapp.pebble.generated.resources.locker_in_my_collection
import coreapp.pebble.generated.resources.locker_loading
import coreapp.pebble.generated.resources.locker_plugin_settings
import coreapp.pebble.generated.resources.locker_see_all
import coreapp.pebble.generated.resources.locker_sideload_message
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.cancel
import coreapp.util.generated.resources.install
import coredevices.database.AppstoreCollectionDao
import coredevices.database.AppstoreSource
import coredevices.database.AppstoreSourceDao
import coredevices.database.TOP_CHARTS_COLLECTION_SLUG
import coredevices.libindex.LibIndex
import coredevices.libindex.device.KnownIndexDevice
import coredevices.pebble.PebbleDeepLinkHandler
import coredevices.pebble.Platform
import coredevices.pebble.rememberLibPebble
import coredevices.pebble.rememberWatches
import coredevices.pebble.services.AppStoreHome
import coredevices.pebble.services.AppStoreHomeResult
import coredevices.pebble.services.PebbleWebServices
import coredevices.pebble.services.SearchPagingSource
import coredevices.pebble.services.StoreCategory
import coredevices.pebble.services.isPebbleFeed
import coredevices.ui.PebbleElevatedButton
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.KnownPebbleDevice
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.disk.pbw.PbwApp
import io.rebble.libpebblecommon.permissions.InstallReview
import io.rebble.libpebblecommon.plugin.PluginMetadata
import io.rebble.libpebblecommon.locker.AppType
import io.rebble.libpebblecommon.locker.SystemApps
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.util.getTempFilePath
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import rememberOpenDocumentLauncher
import theme.coreDarkGreen
import kotlin.uuid.Uuid

const val REBBLE_LOGIN_URI = "https://boot.rebble.io"

private val logger = Logger.withTag("LockerScreen")

private data class SearchParams(
    val query: String,
    val appType: AppType,
    val watchType: WatchType,
    val platform: Platform,
)

class SharedLockerViewModel : ViewModel() {
    val showIncompatible = mutableStateOf(false)
    val showScaled = mutableStateOf(true)
    val orderWatchfacesByLastUsed = mutableStateOf(true)
    val watchType = mutableStateOf(WatchType.EMERY)
    val showWatchTypeDropdown = mutableStateOf(false)
    private val haveSetWatchType = mutableStateOf(false)

    @Composable
    fun Init() {
        val libPebble = rememberLibPebble()
        val config by libPebble.config.collectAsState()
        orderWatchfacesByLastUsed.value = config.watchConfig.orderWatchfacesByLastUsed
        val lastConnectedWatch = lastConnectedWatch()
        if (lastConnectedWatch != null) {
            if (lastConnectedWatch is ConnectedPebbleDevice) {
                watchType.value = lastConnectedWatch.watchType.watchType
            } else if (!haveSetWatchType.value) {
                // Only set value for "last connected" once (will inherit if actually connected +
                // don't want to override manual selection)
                watchType.value = lastConnectedWatch.watchType.watchType
            }
            haveSetWatchType.value = true
        }
        showWatchTypeDropdown.value = lastConnectedWatch !is ConnectedPebbleDevice
    }
}

class LockerViewModel(
    private val pebbleWebServices: PebbleWebServices,
    private val storeSourceDao: AppstoreSourceDao,
) : ViewModel() {
    val storeHomeAllFeeds = mutableStateMapOf<AppType, List<AppStoreHomeResult>>()
    var searchPager by mutableStateOf<Flow<PagingData<CommonApp>>?>(null)
        private set
    private var lastSearchParams: SearchParams? = null
    val searchState = SearchState()
    // Held here, not remembered in the composable: the screen is disposed when navigating into an
    // app's detail page, which would otherwise discard the scroll position.
    val mainListState = LazyListState()
    val searchListState = LazyListState()
    val searchGridState = LazyGridState()
    val type = mutableStateOf(AppType.Watchface)
    var defaultType = AppType.Watchface
    var storeIsRefreshing by mutableStateOf(false)
    var lockerIsRefreshing by mutableStateOf(false)

    fun refreshStore(platform: WatchType, useCache: Boolean): Deferred<Unit> {
        storeIsRefreshing = true
        val finishedAll: List<Deferred<Unit>> = AppType.entries.map {
            val finished = CompletableDeferred<Unit>()
            viewModelScope.launch {
                try {
                    var latest = emptyList<AppStoreHomeResult>()
                    pebbleWebServices.appStoreHomes(it, platform, enabledOnly = true, useCache = useCache)
                        .flowOn(Dispatchers.IO)
                        .collect { result ->
                            latest = result
                            // Keep showing what a refresh hasn't reached yet.
                            val answered = result.map { home -> home.source.id }.toSet()
                            storeHomeAllFeeds[it] = result +
                                storeHomeAllFeeds[it].orEmpty().filter { home -> home.source.id !in answered }
                        }
                    if (latest.isNotEmpty()) {
                        storeHomeAllFeeds[it] = latest
                    }
                } finally {
                    finished.complete(Unit)
                }
            }
            finished
        }
        return viewModelScope.async {
            finishedAll.awaitAll()
            storeIsRefreshing = false
        }
    }

    fun startLockerRefresh(libPebble: LibPebble, watchType: WatchType) {
        lockerIsRefreshing = true
        logger.v { "set isRefreshing to true" }
        val lockerFinished = libPebble.requestLockerSync()
        refreshStore(watchType, useCache = false)
        viewModelScope.launch {
            try {
                lockerFinished.await()
            } finally {
                lockerIsRefreshing = false
            }
        }
    }

    private var refreshingStores: List<Int>? = null

    fun maybeRefreshStore(watchType: WatchType) {
        viewModelScope.launch {
            val currentEnabledStores = storeSourceDao.getAllEnabledSources().map { it.id }
            // Part-way through a refresh, only some stores have loaded.
            if (storeIsRefreshing && refreshingStores == currentEnabledStores) return@launch
            val loadedStores = storeHomeAllFeeds.values.firstOrNull()?.map { it.source.id }
            if (loadedStores == null || loadedStores != currentEnabledStores) {
                logger.v { "refreshing store" }
                refreshingStores = currentEnabledStores
                refreshStore(watchType, useCache = true)
            }
        }
    }

    fun searchStore(search: String, watchType: WatchType, platform: Platform, appType: AppType) {
        val params = SearchParams(search, appType, watchType, platform)
        if (params == lastSearchParams && searchPager != null) return
        lastSearchParams = params
        searchPager = Pager(
            config = PagingConfig(pageSize = 20, enablePlaceholders = false),
            pagingSourceFactory = { SearchPagingSource(pebbleWebServices, search, appType, watchType, platform) },
        ).flow.cachedIn(viewModelScope)
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LockerScreen(
    navBarNav: NavBarNav,
    topBarParams: TopBarParams,
) {
    Box(modifier = Modifier.background(MaterialTheme.colorScheme.background).imePadding()) {
        val viewModel = koinViewModel<LockerViewModel>()
        val sharedViewModel: SharedLockerViewModel = koinInject()
        val topChartsViewModel: TopChartsViewModel = koinInject()
        sharedViewModel.Init()
        val scope = rememberCoroutineScope()
        val libPebble = rememberLibPebble()
        val lastConnectedWatch = lastConnectedWatch()
        val appContext = koinInject<AppContext>()
        var sideloadReview by remember { mutableStateOf<PendingSideload?>(null) }
        // Outlives this screen: installing waits for the watch to sync.
        fun install(path: Path, granted: Map<String, Boolean?>) =
            GlobalScope.launch { libPebble.sideloadApp(path, granted = granted) }
        val appReplacements: AppReplacements = koinInject()
        var sideloadReplacing by remember { mutableStateOf<Pair<Path, ReplacedApp>?>(null) }
        var sideloadUnconfirmed by remember { mutableStateOf<Pair<Path, String>?>(null) }
        suspend fun reviewAndInstall(path: Path, confirmAs: String? = null) {
            val review = libPebble.reviewSideload(path)
            when {
                review != null -> sideloadReview = PendingSideload(path, review)
                confirmAs != null -> sideloadUnconfirmed = path to confirmAs
                else -> install(path, emptyMap())
            }
        }
        fun sideload(path: Path, fromOutsideApp: Boolean) {
            scope.launch {
                val info = withContext(Dispatchers.IO) {
                    try {
                        PbwApp(path).info
                    } catch (e: Exception) {
                        null
                    }
                }
                val replaced = info?.let { Uuid.parseOrNull(it.uuid) }?.let { appReplacements.check(it, newSource = null) }
                if (replaced == null) {
                    val name = info?.run { longName.ifBlank { shortName } } ?: path.name
                    reviewAndInstall(path, confirmAs = name.takeIf { fromOutsideApp })
                } else {
                    sideloadReplacing = path to replaced
                }
            }
        }
        sideloadUnconfirmed?.let { (path, name) ->
            AlertDialog(
                onDismissRequest = { sideloadUnconfirmed = null },
                title = { Text(stringResource(Res.string.install_review_title, name)) },
                text = { Text(stringResource(Res.string.locker_sideload_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        sideloadUnconfirmed = null
                        install(path, emptyMap())
                    }) { Text(stringResource(UtilRes.string.install)) }
                },
                dismissButton = {
                    TextButton(onClick = { sideloadUnconfirmed = null }) { Text(stringResource(UtilRes.string.cancel)) }
                },
            )
        }
        sideloadReview?.let { pending ->
            InstallReviewDialog(pending.review) { granted ->
                sideloadReview = null
                if (granted != null) install(pending.path, granted)
            }
        }
        sideloadReplacing?.let { (path, replaced) ->
            ReplaceAppDialog(replaced) { replace ->
                sideloadReplacing = null
                if (replace) {
                    appReplacements.replace(
                        replaced,
                        newSource = null,
                        snackbars = topBarParams,
                        onStillInstalled = { sideloadReplacing = path to it },
                    ) { reviewAndInstall(path) }
                }
            }
        }
        val deepLinks: PebbleDeepLinkHandler = koinInject()
        val pendingAppSideload by deepLinks.pendingAppSideload.collectAsState()
        LaunchedEffect(pendingAppSideload) {
            pendingAppSideload?.let {
                deepLinks.consumePendingAppSideload()
                sideload(it, fromOutsideApp = true)
            }
        }
        val rings by koinInject<LibIndex>().rings.collectAsState()
        val watches = rememberWatches() ?: return@Box
        val defaultType = if (
            rings.any { it is KnownIndexDevice } && watches.none { it is KnownPebbleDevice }
        ) AppType.Plugin else AppType.Watchface
        LaunchedEffect(defaultType) {
            if (viewModel.defaultType != defaultType) {
                viewModel.defaultType = defaultType
                viewModel.type.value = defaultType
            }
        }
        val pendingLockerTab by deepLinks.pendingLockerTab.collectAsState()
        LaunchedEffect(pendingLockerTab) {
            pendingLockerTab?.let {
                deepLinks.consumePendingLockerTab()
                viewModel.type.value = it
            }
        }
        val launchInstallAppDialog = rememberOpenDocumentLauncher {
            it?.firstOrNull()?.let { file ->
                val tempAppPath = getTempFilePath(appContext, "sideload-${Uuid.random()}.pbw")
                SystemFileSystem.sink(tempAppPath).use { sink ->
                    file.source().use { source ->
                        source.transferTo(sink)
                    }
                }
                sideload(tempAppPath, fromOutsideApp = false)
            }
        }
        val openInstallAppDialog = remember(launchInstallAppDialog) {
            {
                launchInstallAppDialog(listOf("*/*"))
            }
        }
        val platform: Platform = koinInject()
        val title = stringResource(Res.string.apps)
        val collectionsDao: AppstoreCollectionDao = koinInject()
        val collections by collectionsDao.getAllCollectionsFlow().collectAsState(null)
        if (collections == null) {
            return
        }
        val storeHomeForType = viewModel.storeHomeAllFeeds[viewModel.type.value]
        val storeHome = remember(storeHomeForType, collections, viewModel.type.value) {
            val collectionRules = collections!!.groupBy { it.sourceId }
            storeHomeForType?.map { (source, home) ->
                val sourceRules = collectionRules[source.id].orEmpty().filter { it.type == viewModel.type.value }
                val homeFiltered = home.let {
                    it.copy(collections = it.collections.filter { col ->
                        sourceRules.firstOrNull { it.slug == col.slug }?.enabled ?: false
                    })
                }
                val categories = homeFiltered.categories.filter{
                    it.slug != "index"
                }.chunked(2)
                val showTopCharts = source.isPebbleFeed() &&
                    sourceRules.firstOrNull { it.slug == TOP_CHARTS_COLLECTION_SLUG }?.enabled ?: true
                StoreHomeDisplay(source, homeFiltered, categories, showTopCharts)
            } ?: emptyList()
        }
        val settings: Settings = koinInject()
        val showDebugOptions = settings.showDebugOptions()
        var pluginsHelpDismissed by remember { mutableStateOf(settings.pluginsHelpDismissed()) }
        LaunchedEffect(showDebugOptions) {
            topBarParams.actions {
                if (showDebugOptions) {
                    TopBarIconButtonWithToolTip(
                        onClick = openInstallAppDialog,
                        icon = Icons.Filled.UploadFile,
                        description = "Sideload App",
                    )
                }
            }
        }

        LaunchedEffect(Unit) {
            topBarParams.searchAvailable(viewModel.searchState)
            topBarParams.title(title)
            viewModel.maybeRefreshStore(sharedViewModel.watchType.value)
            launch {
                topBarParams.scrollToTop.collect {
                    val listState = if (viewModel.searchState.query.isNotEmpty()) {
                        viewModel.searchListState
                    } else {
                        viewModel.mainListState
                    }
                    if (listState.firstVisibleItemIndex > 0) {
                        listState.animateScrollToItem(0)
                    } else if (viewModel.searchState.show) {
                        viewModel.searchState.show = false
                        viewModel.searchState.typing = false
                        viewModel.searchState.query = ""
                    } else {
                        viewModel.type.value = viewModel.defaultType
                    }
                }
            }
        }
        val initialLockerSync: PebbleDeepLinkHandler = koinInject()
        val initialLockerSyncInProgress by initialLockerSync.initialLockerSync.collectAsState()
        LaunchedEffect(initialLockerSyncInProgress) {
            if (initialLockerSyncInProgress) {
                topBarParams.showSnackbar(getString(Res.string.locker_loading))
            }
        }

        LaunchedEffect(viewModel.searchState.query, viewModel.type.value) {
            if (viewModel.searchState.query.isNotEmpty()) {
                viewModel.searchStore(viewModel.searchState.query, sharedViewModel.watchType.value, platform, viewModel.type.value)
            }
        }
        val currentHearts = currentHearts()
        val lockerEntries = loadLockerEntries(
            type = viewModel.type.value,
            searchQuery = viewModel.searchState.query,
            watchType = sharedViewModel.watchType.value,
            showIncompatible = sharedViewModel.showIncompatible.value,
            showScaled = sharedViewModel.showScaled.value,
            limit = 25,
        )
        val activeWatchface = loadActiveWatchface(sharedViewModel.watchType.value)
        val activeWatchapp = loadActiveWatchapp(sharedViewModel.watchType.value)
        val nativePlugins = rememberNativePlugins()
        if (lockerEntries == null || activeWatchface == null || currentHearts == null) {
            // Don't render the screen at all until we've read the locker from db
            // (otherwise scrolling can get really confused while it's momentarily empty)
            return
        }

        Scaffold {
            Column {
                AppsFilterRow(
                    selectedType = viewModel.type,
                    sharedLockerViewModel = sharedViewModel,
                    showWatchfaceOrderSetting = viewModel.type.value == AppType.Watchface,
                )
                PendingPermissionRequests(onReview = { appUuid ->
                    navBarNav.navigateTo(
                        PebbleNavBarRoutes.LockerAppRoute(uuid = appUuid.toString(), storedId = null, storeSource = null)
                    )
                })
                if (viewModel.searchState.query.isNotEmpty()) {
                    val lockerUuids = remember(lockerEntries) { lockerEntries.mapTo(HashSet()) { it.uuid } }
                    val filteredStoreResults = remember(viewModel.searchPager, sharedViewModel.showIncompatible.value, sharedViewModel.showScaled.value, lockerUuids) {
                        viewModel.searchPager?.map { pagingData ->
                            pagingData.filter { app ->
                                app.uuid !in lockerUuids
                                        && (sharedViewModel.showIncompatible.value || app.isCompatible)
                                        && (sharedViewModel.showScaled.value || app.isNativelyCompatible)
                            }
                        }
                    }?.collectAsLazyPagingItems()
                    val hasUnfilteredStoreResults = (remember(viewModel.searchPager, lockerUuids) {
                        viewModel.searchPager?.map { pagingData ->
                            pagingData.filter { app -> app.uuid !in lockerUuids }
                        }
                    }?.collectAsLazyPagingItems()?.itemCount ?: 0) > 0

                    Column {
                        SearchResultsList(
                            lockerEntries = lockerEntries,
                            storeResults = filteredStoreResults,
                            hasUnfilteredStoreResults = hasUnfilteredStoreResults,
                            navBarNav = navBarNav,
                            topBarParams = topBarParams,
                            lazyListState = viewModel.searchListState,
                            lazyGridState = viewModel.searchGridState,
                            modifier = Modifier.weight(1f),
                            appType = viewModel.type.value,
                            sharedViewModel = sharedViewModel,
                        )
                    }
                } else {
                    PullToRefreshBox(isRefreshing = viewModel.storeIsRefreshing || viewModel.lockerIsRefreshing, onRefresh = {
                        topChartsViewModel.clear()
                        viewModel.startLockerRefresh(libPebble, sharedViewModel.watchType.value)
                    }) {
                        val active = when (viewModel.type.value) {
                            AppType.Watchface -> activeWatchface
                            AppType.Watchapp -> activeWatchapp
                            AppType.Plugin -> null
                        }
                        val myApps by remember(lockerEntries, active) {
                            derivedStateOf {
                                lockerEntries.filter {
                                    it.showOnMainLockerScreen() && it.uuid != active?.uuid
                                }
                            }
                        }

                        // For each feed, track which app IDs and UUIDs appear in higher-priority feeds
                        // so duplicates can be excluded from lower feeds.
                        val seenInHigherFeeds = remember(storeHome) {
                            val seenStoreIds = mutableSetOf<String>()
                            val seenUuids = mutableSetOf<String>()
                            buildMap<Int, Pair<Set<String>, Set<String>>> {
                                storeHome.forEach { display ->
                                    put(display.source.id, Pair(seenStoreIds.toSet(), seenUuids.toSet()))
                                    display.home.applications.forEach { app ->
                                        seenStoreIds.add(app.id)
                                        app.uuid?.let { seenUuids.add(it) }
                                    }
                                }
                            }
                        }

                        // Launching an app inserts the "Active" section above everything else.
                        // The list stays anchored to whatever the user was looking at, so the
                        // section arrives off-screen and unnoticed; scroll up to show it, but
                        // only for someone who hadn't scrolled away from the top themselves.
                        var wasAtTop by remember { mutableStateOf(true) }
                        LaunchedEffect(active != null) {
                            val listState = viewModel.mainListState
                            if (active != null) {
                                if (wasAtTop) listState.animateScrollToItem(0)
                            } else {
                                snapshotFlow {
                                    listState.firstVisibleItemIndex == 0 &&
                                        listState.firstVisibleItemScrollOffset == 0
                                }.collect { atTop -> wasAtTop = atTop }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            state = viewModel.mainListState,
                        ) {
                            @Composable
                            fun Carousel(
                                title: String,
                                items: List<CommonApp>,
                                highlightInLocker: Boolean,
                                nativePlugins: List<PluginMetadata> = emptyList(),
                                titleAction: (@Composable () -> Unit)? = null,
                                onClick: (() -> Unit)? = null
                            ) {
                                AppCarousel(
                                    title = title,
                                    items = items,
                                    navBarNav = navBarNav,
                                    topBarParams = topBarParams,
                                    highlightInLocker = highlightInLocker,
                                    nativePlugins = nativePlugins,
                                    titleAction = titleAction,
                                    onClick = onClick,
                                )
                            }
                            if (viewModel.type.value == AppType.Plugin && !pluginsHelpDismissed) {
                                item(contentType = "plugins_help", key = "plugins_help") {
                                    PluginsHelpCard(
                                        onDismiss = {
                                            settings.dismissPluginsHelp()
                                            pluginsHelpDismissed = true
                                        },
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                            }
                            active?.let {
                                item(
                                    contentType = "active_watchface",
                                    key = "active_watchface"
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                        Text(
                                            stringResource(Res.string.locker_active),
                                            fontSize = 24.sp,
                                            modifier = Modifier.padding(
                                                top = 5.dp,
                                                bottom = 8.dp
                                            )
                                        )
                                        Spacer(modifier = Modifier.width(7.dp))
                                        Row(
                                            modifier = Modifier
                                                .clickable {
                                                    navBarNav.navigateTo(
                                                        PebbleNavBarRoutes.LockerAppRoute(
                                                            uuid = active.uuid.toString(),
                                                            storedId = active.storeId,
                                                            storeSource = active.appstoreSource?.id,
                                                        )
                                                    )
                                                }.padding(vertical = 8.dp),
                                        ) {
                                            AppImage(
                                                active,
                                                modifier = Modifier.clip(RoundedCornerShape(10.dp)),
                                                size = NATIVE_SCREENSHOT_HEIGHT,
                                            )
                                            Column(
                                                modifier = Modifier.padding(start = 8.dp),
                                            ) {
                                                Text(
                                                    active.title,
                                                    fontSize = 20.sp,
                                                    modifier = Modifier.padding(0.dp)
                                                )
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    active.CompatibilityWarning(
                                                        topBarParams
                                                    )
                                                    Text(
                                                        active.developerName,
                                                        fontSize = 12.sp,
                                                        color = Color.Gray,
                                                        modifier = Modifier.padding(0.dp)
                                                            .weight(1f)
                                                    )
                                                }
                                                if (active.hasSettings()) {
                                                    active.SettingsButton(
                                                        navBarNav,
                                                        topBarParams,
                                                        lastConnectedWatch is ConnectedPebbleDevice
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item(contentType = "app_carousel", key = "collection_my-apps") {
                                val myAppsToDisplay = remember(myApps) {
                                    myApps.take(20)
                                }
                                Carousel(
                                    stringResource(viewModel.type.value.myCollectionName()),
                                    myAppsToDisplay,
                                    highlightInLocker = false,
                                    nativePlugins = if (viewModel.type.value == AppType.Plugin) nativePlugins else emptyList(),
                                    titleAction = if (viewModel.type.value == AppType.Plugin) {
                                        {
                                            IconButton(onClick = {
                                                navBarNav.navigateTo(
                                                    PebbleNavBarRoutes.WatchSettingsCategoryRoute(
                                                        section = Section.Plugins.name,
                                                        topLevelType = TopLevelType.Phone.name,
                                                    )
                                                )
                                            }) {
                                                Icon(Icons.Default.Settings, contentDescription = stringResource(Res.string.locker_plugin_settings))
                                            }
                                        }
                                    } else null,
                                    onClick = {
                                        navBarNav.navigateTo(
                                            PebbleNavBarRoutes.MyCollectionRoute(
                                                appType = viewModel.type.value.code,
                                            )
                                        )
                                    })
                            }

                            storeHome.forEach {
                                val home = it.home
                                val source = it.source
                                item(
                                    contentType = "source_title",
                                    key = "source_${source.id}"
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            source.title,
                                            modifier = Modifier.padding(
                                                horizontal = 16.dp,
                                                vertical = 16.dp
                                            ).weight(1f),
                                            style = MaterialTheme.typography.headlineMedium,
                                        )
                                        IconButton(
                                            onClick = {
                                                navBarNav.navigateTo(PebbleNavBarRoutes.AppstoreSettingsRoute())
                                            },
                                        ) {
                                            Icon(
                                                Icons.Default.Tune,
                                                contentDescription = stringResource(Res.string.locker_configure_feeds)
                                            )
                                        }
                                    }
                                }
                                if (it.showTopCharts) {
                                    item(contentType = "top_charts", key = "top_charts_${source.id}") {
                                        TopChartsSection(
                                            source = source,
                                            type = viewModel.type.value,
                                            navBarNav = navBarNav,
                                            topBarParams = topBarParams,
                                        )
                                    }
                                }
                                if (viewModel.type.value != AppType.Watchface) {
                                    it.categories.forEachIndexed { i, categories ->
                                        item(
                                            contentType = "categories",
                                            key = "collection_${source.id}_categories_$i",
                                        ) {
                                            Column {
                                                Row(modifier = Modifier.padding(horizontal = 8.dp)) {
                                                    CategoryItem(
                                                        source = source,
                                                        category = categories.first(),
                                                        navBarNav = navBarNav,
                                                        appType = viewModel.type.value,
                                                    )
                                                    categories.getOrNull(1)?.let {
                                                        CategoryItem(
                                                            source = source,
                                                            category = it,
                                                            navBarNav = navBarNav,
                                                            appType = viewModel.type.value,
                                                        )
                                                    }
                                                }
                                                if (i == it.categories.lastIndex) {
                                                    Spacer(modifier = Modifier.height(8.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                                items(
                                    home.collections,
                                    contentType = { "app_carousel_collection" },
                                    key = { "collection_${source.id}_${it.slug}" }) { collection ->
                                    val (excludedStoreIds, excludedUuids) = seenInHigherFeeds[source.id] ?: Pair(emptySet<String>(), emptySet<String>())
                                    val collectionApps =
                                        remember(
                                            home,
                                            collection,
                                            sharedViewModel.watchType.value,
                                            lockerEntries,
                                            sharedViewModel.showIncompatible.value,
                                            sharedViewModel.showScaled.value,
                                            viewModel.type.value,
                                            excludedStoreIds,
                                            excludedUuids,
                                        ) {
                                            collection.applicationIds.mapNotNull { appId ->
                                                home.applications.find { app ->
                                                    app.id == appId
                                                }?.asCommonApp(
                                                    sharedViewModel.watchType.value,
                                                    platform,
                                                    source,
                                                    home.categories
                                                )
                                            }.filter { app ->
                                                (app.type == viewModel.type.value || viewModel.type.value == AppType.Plugin && app.hasPlugin) &&
                                                        (sharedViewModel.showIncompatible.value || app.isCompatible) &&
                                                        (sharedViewModel.showScaled.value || app.isNativelyCompatible) &&
                                                app.storeId !in excludedStoreIds &&
                                                app.uuid.toString() !in excludedUuids
                                            }
                                                .distinctBy { it.uuid }
                                        }
                                    Carousel(
                                        collection.name,
                                        collectionApps,
                                        highlightInLocker = true,
                                        onClick = {
                                            navBarNav.navigateTo(
                                                PebbleNavBarRoutes.AppStoreCollectionRoute(
                                                    sourceId = source.id,
                                                    path = "collection/${collection.slug}",
                                                    title = collection.name,
                                                    appType = viewModel.type.value.code,
                                                )
                                            )
                                        })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

data class StoreHomeDisplay(
    val source: AppstoreSource,
    val home: AppStoreHome,
    val categories: List<List<StoreCategory>>,
    val showTopCharts: Boolean,
)

@Composable
fun RowScope.CategoryItem(
    source: AppstoreSource,
    category: StoreCategory,
    navBarNav: NavBarNav,
    appType: AppType,
) {
    val color = category.color.toColorKmp()
    Box(
        modifier = Modifier.padding(2.dp)
            .weight(1f)
            .clickable {
                navBarNav.navigateTo(
                    PebbleNavBarRoutes.AppStoreCollectionRoute(
                        sourceId = source.id,
                        path = "category/${category.slug}",
                        title = category.name,
                        appType = appType.code,
                    )
                )
            }.background(color)
            .clip(RoundedCornerShape(6.dp)),
    ) {
        Text(
            category.name,
            modifier = Modifier.padding(9.dp),
            style = MaterialTheme.typography.labelLarge,
            color = Color.Black,
        )
    }
}

fun String.toColorKmp(): Color {
    val hex = this.replace("#", "")
    val colorLong = hex.toLong(16)

    return if (hex.length == 6) {
        // Prepend FF for Alpha
        Color(colorLong or 0xFF000000)
    } else {
        Color(colorLong)
    }
}

@Composable
fun SearchResultsList(
    lockerEntries: List<CommonApp>,
    storeResults: LazyPagingItems<CommonApp>?,
    hasUnfilteredStoreResults: Boolean,
    navBarNav: NavBarNav,
    topBarParams: TopBarParams,
    lazyListState: LazyListState,
    lazyGridState: LazyGridState,
    modifier: Modifier = Modifier,
    appType: AppType,
    sharedViewModel: SharedLockerViewModel,
) {
    val scope = rememberCoroutineScope()
    val isLoadingFirstPage = storeResults == null || (storeResults.loadState.refresh is LoadState.Loading && storeResults.itemCount == 0)
    if (appType == AppType.Watchface) {
        if (isLoadingFirstPage) {
            // Composing the grid before the store results land would measure it with only the
            // locker entries, clamping any restored scroll position to the top.
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.FixedSize(120.dp),
                state = lazyGridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                if (lockerEntries.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader(stringResource(Res.string.locker_from_my_watchfaces)) }
                    items(
                        items = lockerEntries,
                        key = { "locker_${it.storeId}-${it.uuid}" },
                    ) { entry ->
                        NativeWatchfaceCard(
                            entry,
                            navBarNav,
                            width = 120.dp,
                            topBarParams = topBarParams,
                            highlightInLocker = false,
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader(stringResource(Res.string.locker_from_store)) }
                items(
                    count = storeResults.itemCount,
                    key = storeResults.itemKey { "store_${it.storeId}-${it.uuid}" },
                ) { index ->
                    storeResults[index]?.let { entry ->
                        NativeWatchfaceCard(
                            entry,
                            navBarNav,
                            width = 120.dp,
                            topBarParams = topBarParams,
                            highlightInLocker = true,
                        )
                    }
                }
                if (storeResults.loadState.append is LoadState.Loading) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (storeResults.itemCount == 0 && hasUnfilteredStoreResults) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        PebbleElevatedButton(
                            text = stringResource(Res.string.locker_clear_filters),
                            onClick = {
                                sharedViewModel.showScaled.value = true
                                sharedViewModel.showIncompatible.value = true
                            },
                            primaryColor = true,
                        )
                    }
                }
            }
        }
    } else {
        LazyColumn(modifier, lazyListState) {
            if (lockerEntries.isNotEmpty()) {
                item {
                    Text(
                        stringResource(Res.string.locker_from_my_apps),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(
                    items = lockerEntries,
                    key = { "locker_${it.uuid}" }
                ) { entry ->
                    NativeWatchfaceListItem(
                        entry,
                        onClick = {
                            navBarNav.navigateTo(
                                PebbleNavBarRoutes.LockerAppRoute(
                                    uuid = entry.uuid.toString(),
                                    storedId = entry.storeId,
                                    storeSource = entry.appstoreSource?.id,
                                )
                            )
                        },
                        topBarParams = topBarParams,
                        highlightInLocker = false,
                    )
                }
            }
            item {
                Text(
                    stringResource(Res.string.locker_from_store),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (isLoadingFirstPage) {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                items(
                    count = storeResults!!.itemCount,
                    key = storeResults.itemKey { "store_${it.uuid}" },
                ) { index ->
                    storeResults[index]?.let { entry ->
                        NativeWatchfaceListItem(
                            entry,
                            onClick = {
                                scope.launch {
                                    navBarNav.navigateTo(
                                        PebbleNavBarRoutes.LockerAppRoute(
                                            uuid = entry.uuid.toString(),
                                            storedId = entry.storeId,
                                            storeSource = entry.appstoreSource?.id,
                                        )
                                    )
                                }
                            },
                            topBarParams = topBarParams,
                            highlightInLocker = false,
                        )
                    }
                }
                if (storeResults!!.loadState.append is LoadState.Loading) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (storeResults.itemCount == 0 && hasUnfilteredStoreResults) {
                    item {
                        PebbleElevatedButton(
                            text = stringResource(Res.string.locker_clear_filters),
                            onClick = {
                                sharedViewModel.showScaled.value = true
                                sharedViewModel.showIncompatible.value = true
                            },
                            primaryColor = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AppCarousel(
    title: String,
    items: List<CommonApp>,
    navBarNav: NavBarNav,
    topBarParams: TopBarParams,
    highlightInLocker: Boolean,
    nativePlugins: List<PluginMetadata> = emptyList(),
    titleAction: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    if (items.isEmpty() && nativePlugins.isEmpty()) {
        logger.d { "Not showing collection $title as it has no items" }
        return
    }
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = Modifier.padding(horizontal = 16.dp)
                .let {
                if (onClick != null) {
                    it.clickable { onClick() }
                } else {
                    it
                }
            }, verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 24.sp, modifier = Modifier.padding(vertical = 8.dp))
                Spacer(modifier = Modifier.width(7.dp))
                if (onClick != null) {
                    Icon(Icons.AutoMirrored.Default.ArrowForward, contentDescription = stringResource(Res.string.locker_see_all), modifier = Modifier)
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            titleAction?.invoke()
        }
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(horizontal = 5.dp),
        ) {
            items(items, key = { it.uuid } ) { entry ->
                NativeWatchfaceCard(
                    entry,
                    navBarNav,
                    width = 100.dp,
                    topBarParams = topBarParams,
                    highlightInLocker = highlightInLocker,
                )
            }
            items(nativePlugins, key = { it.pluginUuid }) { plugin ->
                NativePluginCard(plugin, navBarNav)
            }
        }
    }
}


@Preview
@Composable
fun LockerScreenPreviewWrapper() {
    PreviewWrapper {
        LockerScreen(
            navBarNav = NoOpNavBarNav,
            topBarParams = WrapperTopBarParams,
        )
    }
}

val testApps = listOf(
    CommonApp(
        title = "Sample Watchface",
        developerName = "Dev Name",
        uuid = Uuid.parse("123e4567-e89b-12d3-a456-426614174000"),
        androidCompanion = null,
        commonAppType = CommonAppType.Locker(
            sideloaded = false,
            configurable = true,
            sync = true,
            order = 0,
        ),
        type = AppType.Watchface,
        category = "Fun",
        version = "1.0",
        listImageUrl = null,
        screenshotImageUrl = null,
        isCompatible = true,
        hearts = 42,
        description = "A sample watchface for preview purposes.",
        isNativelyCompatible = true,
        developerId = "123",
        categorySlug = "fun",
        storeId = "6962e51d29173c0009b18f8e",
        sourceLink = "https://example.com",
        appstoreSource = null,
        capabilities = emptyList(),
    ),
    CommonApp(
        title = "Another Watchface",
        developerName = "Another Dev",
        uuid = Uuid.parse("223e4567-e89b-12d3-a456-426614174000"),
        androidCompanion = null,
        commonAppType = CommonAppType.Locker(
            sideloaded = true,
            configurable = false,
            sync = false,
            order = 1,
        ),
        type = AppType.Watchface,
        category = "Utility",
        version = "2.1",
        listImageUrl = null,
        screenshotImageUrl = null,
        isCompatible = true,
        hearts = 7,
        description = "Another sample watchface for preview purposes.",
        isNativelyCompatible = true,
        developerId = "123",
        categorySlug = "fun",
        storeId = "6962e51d29173c0009b18f8f",
        sourceLink = "https://example.com",
        appstoreSource = null,
        capabilities = emptyList(),
    ),
    CommonApp(
        title = "Third Watchface",
        developerName = "Third Dev",
        uuid = Uuid.parse("323e4567-e89b-12d3-a456-426614174000"),
        androidCompanion = null,
        commonAppType = CommonAppType.Locker(
            sideloaded = false,
            configurable = true,
            sync = true,
            order = 2,
        ),
        type = AppType.Watchface,
        category = "Sport",
        version = "3.3",
        listImageUrl = null,
        screenshotImageUrl = null,
        isCompatible = false,
        hearts = 15,
        description = "Yet another sample watchface for preview purposes.",
        isNativelyCompatible = true,
        developerId = "123",
        categorySlug = "fun",
        storeId = "6962e51d29173c0009b18f8d",
        sourceLink = "https://example.com",
        appstoreSource = null,
        capabilities = emptyList(),
    )
)

internal val NATIVE_SCREENSHOT_HEIGHT = 100.dp

@Composable
fun NativeWatchfaceCard(
    entry: CommonApp,
    navBarNav: NavBarNav,
    width: Dp,
    topBarParams: TopBarParams,
    highlightInLocker: Boolean,
) {
    Card(
        modifier = Modifier.padding(3.dp)
            .width(width)
            .clickable {
                navBarNav.navigateTo(
                    PebbleNavBarRoutes.LockerAppRoute(
                        uuid = entry.uuid.toString(),
                        storedId = entry.storeId,
                        storeSource = entry.appstoreSource?.id,
                    )
                )
            }
    ) {
        NativeWatchfaceMainContent(entry, highlightInLocker, topBarParams)
    }
}

@Composable
fun NativeWatchfaceMainContent(
    entry: CommonApp,
    highlightInLocker: Boolean,
    topBarParams: TopBarParams?,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val imageModifier =
                Modifier.padding(6.dp)
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(9.dp))
            AppImage(
                entry,
                modifier = imageModifier,
                size = NATIVE_SCREENSHOT_HEIGHT,
            )
            LockerEntryBadge(entry, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 5.dp, end = 5.dp),
        ) {
            if (entry.type == AppType.Watchapp && !entry.listImageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = entry.listImageUrl,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).padding(end = 3.dp),
                    colorFilter = entry.listImageColorFilter(),
                )
            }
            Text(
                entry.title,
                fontSize = 12.sp,
                lineHeight = 12.sp,
                maxLines = 1,
                fontWeight = FontWeight.Bold,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.heightIn(min = 18.dp)
            )
        }
        Row(modifier = Modifier.align(Alignment.CenterHorizontally).padding(start = 5.dp, end = 5.dp)) {
            if (highlightInLocker) {
                val inMyCollection = entry.inMyCollection()
                if (inMyCollection) {
                    Icon(
                        Icons.AutoMirrored.Filled.PlaylistAddCheck,
                        contentDescription = stringResource(Res.string.locker_in_my_collection),
                        modifier = Modifier.size(19.dp)
                            .padding(top = 1.dp, bottom = 5.dp),
                        tint = coreDarkGreen,
                    )
                }
            }
            Text(
                entry.developerName,
                color = Color.Gray,
                fontSize = 10.sp,
                lineHeight = 10.sp,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 7.dp)
                    .weight(1f),
            )
            topBarParams?.let { entry.CompatibilityWarning(topBarParams) }
        }
    }
}

@Composable
fun NativeWatchfaceListItem(
    entry: CommonApp,
    onClick: () -> Unit,
    topBarParams: TopBarParams,
    highlightInLocker: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable {
                onClick()
            }
            .padding(vertical = 8.dp, horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            AppImage(
                entry,
                modifier = Modifier.width(62.dp).clip(RoundedCornerShape(8.dp)),
                size = 74.dp,
            )
            LockerEntryBadge(entry, Modifier.align(Alignment.TopEnd))
        }
        Column(
            modifier = Modifier.padding(start = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (entry.type == AppType.Watchapp && !entry.listImageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = entry.listImageUrl,
                        contentDescription = null,
                        modifier = Modifier.size(21.dp),
                        colorFilter = entry.listImageColorFilter(),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                }
                Text(
                    entry.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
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
            Row {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (highlightInLocker) {
                        val inMyCollection = entry.inMyCollection()
                        if (inMyCollection) {
                            Icon(
                                Icons.AutoMirrored.Filled.PlaylistAddCheck,
                                contentDescription = stringResource(Res.string.locker_in_my_collection),
                                modifier = Modifier.size(16.dp)
                                    .padding(top = 1.dp, end = 6.dp, bottom = 5.dp),
                                tint = coreDarkGreen,
                            )
                        }
                    }
                    entry.CompatibilityWarning(topBarParams)
                }
                if (entry.description != null) {
                    Text(
                        text = entry.description,
                        color = Color.Gray,
                        fontSize = 11.sp,
                        maxLines = 3,
                        lineHeight = 11.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
fun CommonApp.listImageColorFilter(): ColorFilter? =
    if (listImageTintable) ColorFilter.tint(LocalContentColor.current) else null

private const val SCREENSHOT_ASPECT_RATIO = 144f / 168f

@Composable
fun AppImage(entry: CommonApp, modifier: Modifier, size: Dp) {
    val placeholderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    val placeholder = remember {
        ColorPainter(placeholderColor)
    }
    val context = LocalPlatformContext.current
    val model = remember(entry) {
        when (entry.commonAppType) {
            is CommonAppType.Locker, is CommonAppType.Store -> {
                val url = when (entry.type) {
                    AppType.Watchapp -> entry.screenshotImageUrl
                    AppType.Watchface -> entry.screenshotImageUrl
                    AppType.Plugin -> entry.listImageUrl?.ifBlank { null } ?: entry.screenshotImageUrl
                }
                // A sideloaded app often has none.
                if (url.isNullOrBlank()) return@remember null
                ImageRequest.Builder(context)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .data(url)
                    .build()
            }

            is CommonAppType.System -> {
                val resUri = when (entry.commonAppType.app) {
                    SystemApps.Settings -> "drawable/settings.png"
                    SystemApps.Music -> "drawable/music.png"
                    SystemApps.Notifications -> "drawable/notifications.png"
                    SystemApps.Alarms -> "drawable/alarms.png"
                    SystemApps.Workout -> "drawable/workout.png"
                    SystemApps.Watchfaces -> "drawable/watchfaces.png"
                    SystemApps.Health -> "drawable/health.png"
                    SystemApps.Weather -> "drawable/weather.png"
                    SystemApps.Tictoc -> "drawable/tictoc.png"
                    SystemApps.Timeline -> "drawable/timeline.png"
                    SystemApps.Kickstart -> "drawable/kickstart.png"
                    SystemApps.Chat -> "drawable/chat.png"
                }
                Res.getUri(resUri)
            }
        }
    }
    if (model == null) {
        Box(
            modifier = modifier.height(size)
                .aspectRatio(if (entry.type == AppType.Plugin) 1f else SCREENSHOT_ASPECT_RATIO)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(entry.type.icon(), contentDescription = null, modifier = Modifier.size(size * 0.4f))
        }
        return
    }

    AsyncImage(
        model = model,
        contentDescription = null,
        modifier = modifier.height(size)
            .widthIn(max = size),
//            .background(Color.Green),
        placeholder = placeholder,
        colorFilter = if (entry.type == AppType.Plugin && entry.listImageUrl != null) entry.listImageColorFilter() else null,
        onError = { e ->
            logger.w(e.result.throwable) { "Error loading app image for ${entry.uuid}" }
        },
//                contentScale = ContentScale.Fit,
    )
}

private data class PendingSideload(val path: Path, val review: InstallReview)

@Composable
private fun LockerEntryBadge(entry: CommonApp, modifier: Modifier) {
    val type = entry.commonAppType
    when {
        type is CommonAppType.Locker -> PermissionRequestBadge(entry.uuid, modifier)
        type is CommonAppType.System && type.app == SystemApps.Chat -> ChatSetupBadge(modifier)
    }
}
