package coredevices.coreapp.di

import CoreAppVersion
import PlatformContext
import PlatformShareLauncher
import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import coredevices.analytics.createAndroidAnalytics
import coredevices.coreapp.PebbleBackgroundManager
import coredevices.coreapp.appVersionName
import coredevices.coreapp.auth.RealAppleAuthUtil
import coredevices.coreapp.auth.RealGithubAuthUtil
import coredevices.coreapp.auth.RealGoogleAuthUtil
import coredevices.coreapp.util.AndroidAppUpdate
import coredevices.coreapp.util.AppUpdate
import coredevices.pebble.PebbleAndroidDelegate
import coredevices.ring.RingDelegate
import coredevices.util.AndroidCompanionDevice
import coredevices.util.AndroidPermissionRequester
import coredevices.util.AndroidPlatform
import coredevices.util.AndroidSystemClipboard
import coredevices.util.auth.AppleAuthUtil
import coredevices.util.CompanionDevice
import coredevices.util.CoreConfigFlow
import coredevices.util.auth.GoogleAuthUtil
import coredevices.util.PermissionRequester
import coredevices.util.Platform
import coredevices.util.NoOpWatchNotifier
import coredevices.util.RequiredPermissions
import coredevices.util.WatchNotifier
import coredevices.util.SystemClipboard
import coredevices.util.auth.GitHubAuthUtil
import coredevices.util.auth.SilentSignIn
import coredevices.util.integrations.AndroidOAuthLauncher
import coredevices.util.integrations.OAuthLauncher
import coredevices.util.models.ModelDownloadManager
import coredevices.util.sync.AndroidSyncScheduler
import coredevices.util.sync.SyncManager
import coredevices.util.sync.SyncScheduler
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module
import kotlin.time.Duration
import kotlin.time.toJavaDuration

val androidDefaultModule = module {
    singleOf(::RealGoogleAuthUtil) binds arrayOf(GoogleAuthUtil::class, SilentSignIn::class)
    singleOf(::RealAppleAuthUtil) bind AppleAuthUtil::class
    singleOf(::RealGithubAuthUtil) bind GitHubAuthUtil::class
    factory { params ->
        OkHttp.create {
            config {
                readTimeout(params.get<Duration>().toJavaDuration())
            }
        }
    } bind HttpClientEngine::class
    singleOf(::PlatformShareLauncher)
    singleOf(::AndroidPlatform) bind Platform::class
    singleOf(::AndroidSystemClipboard) bind SystemClipboard::class
    singleOf(::AndroidOAuthLauncher) bind OAuthLauncher::class
    single { CoreAppVersion(get<Context>().appVersionName) }
    factory { AppUpdateManagerFactory.create(get()) }
    singleOf(::PlatformContext)
    singleOf(::AndroidPermissionRequester) bind PermissionRequester::class
    singleOf(::NoOpWatchNotifier) bind WatchNotifier::class
    singleOf(::AndroidCompanionDevice) bind CompanionDevice::class
    singleOf(::AndroidAppUpdate) bind AppUpdate::class
    single {
        val pebbleDelegate = get<PebbleAndroidDelegate>()
        val enabledFlow = get<CoreConfigFlow>().flow.map { it.enableIndex }
        val ringDelegate = get<RingDelegate>()
        RequiredPermissions(
            pebbleDelegate.requiredPermissions.combine(enabledFlow) { permissions, enabled ->
                permissions + if (enabled) ringDelegate.requiredRuntimePermissions() else emptySet()
            }
        )
    }
    single { createAndroidAnalytics(get()) }
    singleOf(::ModelDownloadManager)
    singleOf(::PebbleBackgroundManager)
    single<SyncScheduler> { AndroidSyncScheduler(get(), lazy { get<SyncManager>() }) }
}