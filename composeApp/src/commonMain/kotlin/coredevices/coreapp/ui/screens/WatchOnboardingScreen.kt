package coredevices.coreapp.ui.screens

import CoreNav
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import coredevices.pebble.Platform
import coredevices.pebble.services.AppStoreHomeResult
import coredevices.pebble.services.LanguagePackRepository
import coredevices.pebble.services.PebbleWebServices
import coredevices.pebble.services.StoreOnboarding
import coredevices.pebble.ui.CommonAppType
import coredevices.pebble.ui.ChatSetupDialog
import coredevices.pebble.ui.needsShortcutSetup
import coredevices.pebble.ui.setHasSeenChatSetup
import coredevices.pebble.ui.LanguageDialog
import coredevices.pebble.ui.NativeLockerAddUtil
import coredevices.pebble.ui.NativeWatchfaceMainContent
import coredevices.pebble.ui.PermissionsIntroContent
import coredevices.pebble.ui.SettingsIds.EnableActivityInsights
import coredevices.pebble.ui.SettingsIds.EnableHealthPlatformSync
import coredevices.pebble.ui.SettingsIds.EnableHealthTracking
import coredevices.pebble.ui.SettingsIds.EnableSleepInsights
import coredevices.pebble.ui.SettingsIds.HealthAge
import coredevices.pebble.ui.SettingsIds.HealthGenderId
import coredevices.pebble.ui.SettingsIds.HealthHeight
import coredevices.pebble.ui.SettingsIds.HealthImperialUnits
import coredevices.pebble.ui.SettingsIds.HealthWeight
import coredevices.pebble.ui.SettingsIds.HrmActivityTracking
import coredevices.pebble.ui.SettingsIds.HrmEnabled
import coredevices.pebble.ui.SettingsIds.HrmMeasurementInterval
import coredevices.pebble.ui.SettingsIds.OfflineSpeechRecognition
import coredevices.pebble.ui.SettingsItemsState
import coredevices.pebble.ui.Show
import coredevices.pebble.ui.SnackbarDisplay
import coredevices.pebble.ui.WatchOnboardingFinished
import coredevices.pebble.ui.allCollectionUuids
import coredevices.pebble.ui.asCommonApp
import coredevices.pebble.ui.connectedWatch
import coredevices.pebble.ui.languagePackInstalled
import coredevices.pebble.ui.launchApp
import coredevices.pebble.ui.rememberSettingsItemsState
import coredevices.pebble.ui.setHasSeenPermissionsIntro
import coredevices.ui.CoreLinearProgressIndicator
import coredevices.ui.PebbleElevatedButton
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.ConnectedPebbleDeviceInRecovery
import io.rebble.libpebblecommon.connection.FirmwareUpdateCheckResult
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdateTrigger
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdater
import io.rebble.libpebblecommon.connection.endpointmanager.LanguagePackInstallState
import io.rebble.libpebblecommon.connection.endpointmanager.installing
import io.rebble.libpebblecommon.database.entity.BoolWatchPref
import io.rebble.libpebblecommon.locker.AppType
import io.rebble.libpebblecommon.metadata.WatchHardwarePlatform
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.metadata.supportsHrm
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import theme.AppTheme
import theme.onboardingScheme
import kotlin.time.Duration.Companion.seconds
import coredevices.pebble.ui.InstallReviewDialog
import io.rebble.libpebblecommon.permissions.InstallReview
import coreapp.composeapp.generated.resources.Res
import coreapp.composeapp.generated.resources.watch_onboarding_add_apps
import coreapp.composeapp.generated.resources.watch_onboarding_add_failed
import coreapp.composeapp.generated.resources.watch_onboarding_add_watchfaces
import coreapp.composeapp.generated.resources.watch_onboarding_app_permissions
import coreapp.composeapp.generated.resources.watch_onboarding_checking_updates
import coreapp.composeapp.generated.resources.watch_onboarding_choose_language
import coreapp.composeapp.generated.resources.watch_onboarding_configure_more
import coreapp.composeapp.generated.resources.watch_onboarding_configure_watch
import coreapp.composeapp.generated.resources.watch_onboarding_finished
import coreapp.composeapp.generated.resources.watch_onboarding_installed_language
import coreapp.composeapp.generated.resources.watch_onboarding_installing_language
import coreapp.composeapp.generated.resources.watch_onboarding_language_pack
import coreapp.composeapp.generated.resources.watch_onboarding_messaging
import coreapp.composeapp.generated.resources.watch_onboarding_more_apps
import coreapp.composeapp.generated.resources.watch_onboarding_once_connected
import coreapp.composeapp.generated.resources.onboarding_setup_messaging
import coreapp.composeapp.generated.resources.watch_onboarding_skip_setup
import coreapp.composeapp.generated.resources.watch_onboarding_speech_recognition
import coreapp.composeapp.generated.resources.watch_onboarding_title
import coreapp.composeapp.generated.resources.watch_onboarding_updating
import coreapp.composeapp.generated.resources.watch_onboarding_waiting_connect
import coreapp.composeapp.generated.resources.watch_onboarding_waiting_restart
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.add
import coreapp.util.generated.resources.remove
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val logger = Logger.withTag("OnboardingScreen")

@Composable
fun WatchOnboardingScreen(
    coreNav: CoreNav,
) {
    val scope = rememberCoroutineScope()
    val connectedWatch = connectedWatch()
    val pebbleWebServices: PebbleWebServices = koinInject()
    var loadingHomes by remember { mutableStateOf(true) }
    val pebbleStoreHomes = remember { mutableStateMapOf<AppType, AppStoreHomeResult?>() }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showChatSetupDialog by remember { mutableStateOf(false) }
    val platform: Platform = koinInject()
    val chatAvailability by koinInject<LibPebble>().chatAvailability.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var haveUpdatedFirmware by remember { mutableStateOf(false) }
    var haveStartedFwupSinceLastConnection by remember { mutableStateOf(false) }
    val watchOnboardingFinished: WatchOnboardingFinished = koinInject()
    val appSettings: Settings = koinInject()
    val snackbarDisplay =
        remember { SnackbarDisplay { scope.launch { snackbarHostState.showSnackbar(message = it) } } }
    val settings = rememberSettingsItemsState(
        navBarNav = null,
        snackbarDisplay = snackbarDisplay,
    )
    if (connectedWatch != null) {
        LaunchedEffect(Unit) {
            launch {
                delay(6.seconds)
                // Don't block entire screen on loading apps - but try to make it feel
                // "together" by showing everything at once
                loadingHomes = false
            }
            val results = pebbleWebServices.fetchPebbleAppStoreHomes(
                connectedWatch.watchType.watchType,
                useCache = true
            )
            pebbleStoreHomes.clear()
            pebbleStoreHomes.putAll(results)
            loadingHomes = false
        }
    }

    val scrollState = rememberScrollState()
    MaterialTheme(colorScheme = onboardingScheme) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { windowInsets ->
            Box(modifier = Modifier.padding(windowInsets).fillMaxSize()) {
                Column(
                    modifier = Modifier.fillMaxSize()
                        .verticalScrollbar(scrollState)
                        .padding(20.dp)
                        .verticalScroll(scrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(Res.string.watch_onboarding_title),
                        fontSize = 35.sp,
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    if (connectedWatch == null) {
                        haveStartedFwupSinceLastConnection = false
                        if (haveUpdatedFirmware) {
                            SectionText(stringResource(Res.string.watch_onboarding_waiting_restart))
                        } else {
                            SectionText(stringResource(Res.string.watch_onboarding_waiting_connect))
                        }

                        Spacer(modifier = Modifier.height(15.dp))
                    }

                    if (connectedWatch is ConnectedPebbleDeviceInRecovery) {
                        val firmwareUpdateAvailable = connectedWatch.firmwareUpdateAvailable.result
                        if (firmwareUpdateAvailable !is FirmwareUpdateCheckResult.FoundUpdate) {
                            SectionText(stringResource(Res.string.watch_onboarding_checking_updates))

                            Spacer(modifier = Modifier.height(15.dp))

                            PebbleElevatedButton(
                                text = stringResource(Res.string.watch_onboarding_skip_setup),
                                onClick = { coreNav.goBack() },
                                primaryColor = true,
                            )
                            return@Scaffold
                        }

                        LaunchedEffect(haveStartedFwupSinceLastConnection) {
                            if (!haveStartedFwupSinceLastConnection) {
                                logger.d { "Starting firmware update from onboarding screen" }
                                haveStartedFwupSinceLastConnection = true
                                haveUpdatedFirmware = true
                                connectedWatch.updateFirmware(firmwareUpdateAvailable, FirmwareUpdateTrigger.Ui)
                            }
                        }

                        SectionText(stringResource(Res.string.watch_onboarding_updating))
                        Spacer(modifier = Modifier.height(15.dp))
                        val progress = (connectedWatch.firmwareUpdateState as? FirmwareUpdater.FirmwareUpdateStatus.InProgress)?.progress?.collectAsState()
                        if (progress != null) {
                            CoreLinearProgressIndicator(
                                progress = { progress.value },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            )
                        }
                        SectionDivider()
                    }

                    if (connectedWatch !is ConnectedPebbleDevice) {
                        SectionText(stringResource(Res.string.watch_onboarding_once_connected))

                        Spacer(modifier = Modifier.height(15.dp))

                        PebbleElevatedButton(
                            text = stringResource(Res.string.watch_onboarding_skip_setup),
                            onClick = { coreNav.goBack() },
                            primaryColor = true,
                        )
                    } else {
                        if (loadingHomes) {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.CenterHorizontally).padding(5.dp),
                            )
                            return@Scaffold
                        }

                        // Before the apps, since adding one can ask for permissions.
                        LaunchedEffect(Unit) { appSettings.setHasSeenPermissionsIntro(true) }
                        SectionText(stringResource(Res.string.watch_onboarding_app_permissions))
                        Spacer(modifier = Modifier.height(15.dp))
                        PermissionsIntroContent(settings)
                        SectionDivider()
                        OnboardingAppCarousel(
                            header = stringResource(Res.string.watch_onboarding_add_watchfaces),
                            storeHome = pebbleStoreHomes[AppType.Watchface],
                            connectedWatch,
                            footerText = null,
                            snackbarDisplay = snackbarDisplay,
                        )

                        OnboardingAppCarousel(
                            header = stringResource(Res.string.watch_onboarding_add_apps),
                            storeHome = pebbleStoreHomes[AppType.Watchapp],
                            connectedWatch,
                            footerText = stringResource(Res.string.watch_onboarding_more_apps),
                            snackbarDisplay = snackbarDisplay,
                        )

                        val languagePackRepository: LanguagePackRepository = koinInject()
                        val languagePackInstalled = connectedWatch.languagePackInstalled(languagePackRepository)
                        val installingLanguagePack =
                            connectedWatch.languagePackInstallState.installing()
                        SectionText(stringResource(Res.string.watch_onboarding_language_pack))
                        Spacer(modifier = Modifier.height(15.dp))
                        if (installingLanguagePack != null) {
                            Text(stringResource(Res.string.watch_onboarding_installing_language, installingLanguagePack))
                            Spacer(modifier = Modifier.height(15.dp))
                        } else if (languagePackInstalled != null) {
                            Text(stringResource(Res.string.watch_onboarding_installed_language, languagePackInstalled))
                            Spacer(modifier = Modifier.height(15.dp))
                        }
                        val languagePackInstallState = connectedWatch.languagePackInstallState as? LanguagePackInstallState.Installing
                        if (languagePackInstallState != null) {
                            val progress by languagePackInstallState.progress.collectAsState()
                            CoreLinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            )
                        }
                        PebbleElevatedButton(
                            text = stringResource(Res.string.watch_onboarding_choose_language),
                            onClick = { showLanguageDialog = true },
                            primaryColor = true,
                            icon = Icons.Outlined.Language,
                            enabled = installingLanguagePack == null,
                        )
                        if (showLanguageDialog) {
                            AppTheme {
                                LanguageDialog(
                                    connectedWatch,
                                    onDismissRequest = { showLanguageDialog = false })
                            }
                        }

                        SectionDivider()

                        if (platform == Platform.IOS && chatAvailability.needsShortcutSetup) {
                            LaunchedEffect(Unit) { appSettings.setHasSeenChatSetup(true) }
                            SectionText(stringResource(Res.string.watch_onboarding_messaging))
                            Spacer(modifier = Modifier.height(15.dp))
                            PebbleElevatedButton(
                                text = stringResource(Res.string.onboarding_setup_messaging),
                                onClick = { showChatSetupDialog = true },
                                primaryColor = true,
                                icon = Icons.Outlined.Sms,
                            )
                            SectionDivider()
                        }
                        if (showChatSetupDialog) {
                            AppTheme {
                                ChatSetupDialog(onDismissRequest = { showChatSetupDialog = false })
                            }
                        }

                        // Support settings sync
                        if (connectedWatch.capabilities.contains(ProtocolCapsFlag.SupportsBlobDbVersion)) {
                            SectionText(stringResource(Res.string.watch_onboarding_configure_watch))
                            Spacer(modifier = Modifier.height(15.dp))

                            settings.Show(BoolWatchPref.Clock24h.id)
                            settings.Show(EnableHealthTracking)
                            if (connectedWatch.color?.supportsHrm() == true) {
                                settings.Show(HrmEnabled)
                                settings.Show(HrmMeasurementInterval)
                                settings.Show(HrmActivityTracking)
                            }
                            settings.Show(EnableActivityInsights)
                            settings.Show(EnableSleepInsights)
                            settings.Show(HealthImperialUnits)
                            settings.Show(HealthHeight)
                            settings.Show(HealthWeight)
                            settings.Show(HealthAge)
                            settings.Show(HealthGenderId)
                            settings.Show(EnableHealthPlatformSync)
                            Spacer(modifier = Modifier.height(15.dp))
                        }

                        if (connectedWatch.capabilities.contains(ProtocolCapsFlag.SupportsAppDictation)) {
                            SectionText(stringResource(Res.string.watch_onboarding_speech_recognition))
                            Spacer(modifier = Modifier.height(15.dp))
                            settings.Show(OfflineSpeechRecognition)
                            SectionDivider()
                        }

                        Text(stringResource(Res.string.watch_onboarding_configure_more), textAlign = TextAlign.Center)
                        SectionDivider()

                        PebbleElevatedButton(
                            text = stringResource(Res.string.watch_onboarding_finished),
                            onClick = {
                                scope.launch {
                                    watchOnboardingFinished.finished.trySend(Unit)
                                    coreNav.goBack()
                                }
                            },
                            primaryColor = true,
                        )
                    }
                }
                if (scrollState.value == 0 && scrollState.canScrollForward) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp).size(40.dp),
                    )
                }
            }
        }
    }
}

private fun Modifier.verticalScrollbar(
    scrollState: ScrollState,
    width: Dp = 4.dp,
    color: Color = Color.White.copy(alpha = 0.5f),
): Modifier = drawWithContent {
    drawContent()
    if (scrollState.maxValue > 0) {
        val viewportHeight = size.height
        val totalHeight = viewportHeight + scrollState.maxValue.toFloat()
        val scrollbarHeight = (viewportHeight / totalHeight) * viewportHeight
        val scrollbarOffsetY = (scrollState.value.toFloat() / totalHeight) * viewportHeight
        drawRect(
            color = color,
            topLeft = Offset(size.width - width.toPx(), scrollbarOffsetY),
            size = Size(width.toPx(), scrollbarHeight),
        )
    }
}

@Composable
fun SectionText(text: String) {
    Text(
        text = text,
        textAlign = TextAlign.Center,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
    )
}

@Composable
fun SectionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 25.dp),
        color = Color.White,
    )
}


@Composable
fun OnboardingAppCarousel(
    header: String,
    storeHome: AppStoreHomeResult?,
    watch: ConnectedPebbleDevice,
    footerText: String?,
    snackbarDisplay: SnackbarDisplay,
) {
    if (storeHome == null) {
        return
    }
    val platform: Platform = koinInject()
    val libPebble: LibPebble = koinInject()
    val allCollectionUuids = allCollectionUuids()
    // Only use inital list of in-collection IDs (i.e. don't remove from list when they add from this screen)
    val initialAllCollectionUuids = remember(allCollectionUuids != null) { allCollectionUuids.orEmpty() }
    val nativeLockerAddUtil: NativeLockerAddUtil = koinInject()
    val scope = rememberCoroutineScope()
    val watchType = watch.watchType.watchType
    val apps = remember(storeHome, watchType, initialAllCollectionUuids) {
        storeHome.result.onboarding?.forType(watchType)?.mapNotNull { appId ->
            storeHome.result.applications.find { app ->
                app.id == appId
            }?.asCommonApp(
                watchType,
                platform,
                storeHome.source,
                storeHome.result.categories
            )
        }?.filter {
            it.isNativelyCompatible && it.uuid !in initialAllCollectionUuids
        }?.take(5)
    }
    if (apps.isNullOrEmpty()) {
        return
    }
    SectionText(header)

    Spacer(modifier = Modifier.height(15.dp))

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        contentPadding = PaddingValues(horizontal = 5.dp),
    ) {
        items(apps, key = { it.uuid }) { entry ->
            var added by remember { mutableStateOf(false) }
            var review by remember { mutableStateOf<InstallReview?>(null) }
            val commonAppStore = entry.commonAppType as? CommonAppType.Store ?: return@items
            Card(
                modifier = Modifier.padding(3.dp)
                    .width(125.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.91f),
                    contentColor = Color.Black,
                ),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    NativeWatchfaceMainContent(
                        entry = entry,
                        highlightInLocker = false,
                        topBarParams = null
                    )
                    if (entry.uuid in allCollectionUuids.orEmpty()) {
                        PebbleElevatedButton(
                            text = stringResource(UtilRes.string.remove),
                            onClick = {
                                added = false
                                GlobalScope.launch {
                                    nativeLockerAddUtil.removeFromLocker(
                                        commonAppStore.storeSource,
                                        entry.uuid,
                                    )
                                    logger.v { "Remove from locker from watch onboarding ${commonAppStore.storeApp?.title}" }
                                }
                            },
                            primaryColor = true,
                            icon = Icons.Default.RemoveCircle,
                        )
                    } else {
                        fun add(granted: Map<String, Boolean?>) {
                            added = true
                            GlobalScope.launch {
                                val addResult = nativeLockerAddUtil.addAppToLocker(
                                    commonAppStore,
                                    commonAppStore.storeSource,
                                    granted,
                                )
                                logger.v { "Add to locker from watch onboarding ${commonAppStore.storeApp?.title} result=$addResult" }
                                if (!addResult) {
                                    snackbarDisplay.showSnackbar(getString(Res.string.watch_onboarding_add_failed))
                                    return@launch
                                }
                                libPebble.launchApp(
                                    entry = entry,
                                    snackbarDisplay = NoOpSnackbarDisplay,
                                    connectedIdentifier = watch.identifier,
                                )
                            }
                        }
                        review?.let { pending ->
                            AppTheme {
                                InstallReviewDialog(pending) { granted ->
                                    review = null
                                    if (granted != null) add(granted) else added = false
                                }
                            }
                        }
                        PebbleElevatedButton(
                            text = stringResource(UtilRes.string.add),
                            onClick = {
                                added = true
                                scope.launch {
                                    val appReview = nativeLockerAddUtil.review(commonAppStore)
                                    if (appReview == null) add(emptyMap()) else review = appReview
                                }
                            },
                            primaryColor = true,
                            enabled = !added,
                            icon = Icons.Default.Add,
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                }
            }
        }
    }
    footerText?.let {
        Spacer(modifier = Modifier.height(15.dp))
        Text(footerText, textAlign = TextAlign.Center)
    }
    SectionDivider()
}

object NoOpSnackbarDisplay : SnackbarDisplay {
    override fun showSnackbar(message: String) {}
}


fun StoreOnboarding.forType(watchType: WatchType): List<String>? = when (watchType) {
    WatchType.APLITE -> aplite
    WatchType.BASALT -> basalt
    WatchType.CHALK -> chalk
    WatchType.DIORITE -> diorite
    WatchType.EMERY -> emery
    WatchType.FLINT -> flint
    WatchType.GABBRO -> gabbro
}