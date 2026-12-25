package coredevices.pebble.ui

import PlatformUiContext
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.watch_pref_music_show_album_art_desc_android
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import androidx.compose.ui.platform.ClipEntry
import org.jetbrains.compose.resources.StringResource

actual fun makeTokenClipEntry(token: String): ClipEntry = ClipEntry(ClipData.newPlainText("Token", token).apply {
    description.extras = PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
})

actual fun getPlatformSTTLanguages(): List<Pair<String, String>> {
    return listOf("en-US" to "English (US)")
}

actual fun openGoogleHealthApp(uiContext: PlatformUiContext?) {
    val activity = uiContext?.activity ?: return
    launchHealthApp(
        openApp = { packageName ->
            val intent = activity.packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null) activity.startActivity(intent)
            intent != null
        },
        openMarket = { uri ->
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
        },
    )
}

internal fun launchHealthApp(openApp: (String) -> Boolean, openMarket: (String) -> Unit): Boolean {
    val packageName = "com.fitbit.FitbitMobile"
    return tryLaunch { openApp(packageName) } || tryLaunch {
        openMarket("market://details?id=$packageName")
        true
    }
}

private inline fun tryLaunch(launch: () -> Boolean): Boolean = try {
    launch()
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

internal actual val musicShowAlbumArtDescription: StringResource = Res.string.watch_pref_music_show_album_art_desc_android
