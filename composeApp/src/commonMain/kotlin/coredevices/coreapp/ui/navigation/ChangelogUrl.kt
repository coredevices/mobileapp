package coredevices.coreapp.ui.navigation

import CoreAppVersion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coredevices.pebble.account.bootConfigPlatform
import coredevices.pebble.rememberWatches
import coredevices.pebble.ui.lastConnectedWatch
import coredevices.ring.database.Preferences
import io.ktor.http.URLBuilder
import org.koin.compose.koinInject

enum class ChangelogPage(val path: String) {
    MobileApp("mobileapp"),
    PebbleOs("pebbleos"),
}

/** Fixed for as long as the caller is shown, so a watch connecting doesn't reload the page. */
@Composable
fun rememberChangelogUrl(page: ChangelogPage): String {
    val appVersion = koinInject<CoreAppVersion>()
    val ringPreferences = koinInject<Preferences>()
    val watchesLoaded = rememberWatches() != null
    val watch = lastConnectedWatch()
    return remember(page, watchesLoaded) {
        changelogUrl(
            page = page,
            appVersion = appVersion.version,
            platform = bootConfigPlatform(),
            hasWatch = if (watchesLoaded) watch != null else null,
            hardwareVersion = watch?.watchType?.revision,
            firmwareVersion = watch?.runningFwVersion,
            hasIndex = ringPreferences.ringPaired.value != null,
        )
    }
}

/** @param hasWatch null when not known yet. */
internal fun changelogUrl(
    page: ChangelogPage,
    appVersion: String,
    platform: String,
    hasWatch: Boolean?,
    hardwareVersion: String?,
    firmwareVersion: String?,
    hasIndex: Boolean,
): String = URLBuilder("https://repebble.com/changelog/${page.path}").apply {
    parameters.append("app_version", appVersion)
    parameters.append("platform", platform)
    hasWatch?.let { parameters.append("has_watch", it.toString()) }
    hardwareVersion?.let { parameters.append("hardware_version", it) }
    firmwareVersion?.let { parameters.append("firmware_version", it) }
    parameters.append("has_index", hasIndex.toString())
}.buildString()
