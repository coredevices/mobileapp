package coredevices.coreapp.di

import CoreAppVersion
import PlatformContext
import PlatformShareLauncher
import coredevices.coreapp.auth.RealAppleAuthUtil
import coredevices.coreapp.auth.RealGithubAuthUtil
import coredevices.coreapp.auth.RealGoogleAuthUtil
import coredevices.coreapp.util.AppUpdate
import coredevices.coreapp.util.IosAppUpdate
import coredevices.pebble.PebbleIosDelegate
import coredevices.ring.RingDelegate
import coredevices.util.auth.AppleAuthUtil
import coredevices.util.CompanionDevice
import coredevices.util.CoreConfigFlow
import coredevices.util.auth.GoogleAuthUtil
import coredevices.util.IOSPlatform
import coredevices.util.IosCompanionDevice
import coredevices.util.IosPermissionRequester
import coredevices.util.IosWatchNotifier
import coredevices.util.IosSystemClipboard
import coredevices.util.Permission
import coredevices.util.PermissionRequester
import coredevices.util.Platform
import coredevices.util.RequiredPermissions
import coredevices.util.WatchNotifier
import coredevices.util.SystemClipboard
import coredevices.util.auth.GitHubAuthUtil
import coredevices.util.auth.NoOpSilentSignIn
import coredevices.util.auth.SilentSignIn
import coredevices.util.integrations.IosOAuthLauncher
import coredevices.util.integrations.OAuthLauncher
import coredevices.util.models.CactusSTTMode
import coredevices.util.models.ModelDownloadManager
import coredevices.util.sync.IosSyncScheduler
import coredevices.util.sync.SyncManager
import coredevices.util.sync.SyncScheduler
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin
import io.rebble.libpebblecommon.connection.AppContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Duration
import kotlin.time.DurationUnit

val iosDefaultModule = module {
    singleOf(::RealGoogleAuthUtil) bind GoogleAuthUtil::class
    single<SilentSignIn> { NoOpSilentSignIn }
    singleOf(::RealAppleAuthUtil) bind AppleAuthUtil::class
    singleOf(::RealGithubAuthUtil) bind GitHubAuthUtil::class
    singleOf(::PlatformShareLauncher)
    factory { params ->
        Darwin.create {
            configureRequest {
                setTimeoutInterval(params.get<Duration>().toDouble(DurationUnit.SECONDS))
            }
        }
    } bind HttpClientEngine::class
    singleOf(::AppContext)
    singleOf(::IOSPlatform) bind Platform::class
    singleOf(::IosSystemClipboard) bind SystemClipboard::class
    singleOf(::IosOAuthLauncher) bind OAuthLauncher::class
    singleOf(::PlatformContext)
    singleOf(::IosPermissionRequester) bind PermissionRequester::class
    singleOf(::IosWatchNotifier) bind WatchNotifier::class
    singleOf(::IosCompanionDevice) bind CompanionDevice::class
    singleOf(::IosAppUpdate) bind AppUpdate::class
    single { IosSyncScheduler(lazy { get<SyncManager>() }, get()) } bind SyncScheduler::class
    single {
        val version = platform.Foundation.NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String ?: "unknown"
        val build = (platform.Foundation.NSBundle.mainBundle.infoDictionary?.get("CFBundleVersion") as? String)?.toInt() ?: 0
        val buildStringAddition = if (build > 0) ".$build" else ""
        CoreAppVersion("$version$buildStringAddition")
    }
    single {
        val pebbleDelegate = get<PebbleIosDelegate>()
        val configFlow = get<CoreConfigFlow>().flow
        val ringDelegate = get<RingDelegate>()
        RequiredPermissions(
            flow { emit(pebbleDelegate.requiredPermissions()) }.combine(configFlow) { permissions, config ->
                permissions +
                        (if (config.enableIndex) ringDelegate.requiredRuntimePermissions() else emptySet()) +
                        (if (config.sttConfig.mode == CactusSTTMode.PlatformOnly) {
                            setOf(Permission.SpeechRecognizer)
                        } else emptySet())
            }
        )
    }
    singleOf(::ModelDownloadManager)
}