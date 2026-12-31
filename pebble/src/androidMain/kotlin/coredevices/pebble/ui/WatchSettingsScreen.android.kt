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
    val packageName = "com.fitbit.FitbitMobile"
    val launchIntent = activity.packageManager.getLaunchIntentForPackage(packageName)
    if (launchIntent != null) {
        activity.startActivity(launchIntent)
    } else {
        try {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
            )
        } catch (_: ActivityNotFoundException) {
            // No store handles market links.
        }
    }
}

internal actual val musicShowAlbumArtDescription: StringResource = Res.string.watch_pref_music_show_album_art_desc_android
