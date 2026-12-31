package coredevices.pebble.ui

import PlatformUiContext
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.watch_pref_music_show_album_art_desc_ios
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleIdentifier
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.languageIdentifier
import platform.Speech.SFSpeechRecognizer
import org.jetbrains.compose.resources.StringResource

@OptIn(ExperimentalComposeUiApi::class)
actual fun makeTokenClipEntry(token: String): ClipEntry = ClipEntry.withPlainText(token)

actual fun openGoogleHealthApp(uiContext: PlatformUiContext?) {
    // Not applicable on iOS - the menu item is only shown on Android
}

actual fun getPlatformSTTLanguages(): List<Pair<String, String>> {
    @Suppress("UNCHECKED_CAST")
    val locales = SFSpeechRecognizer.supportedLocales() as Set<NSLocale>
    return locales.filter {
        SFSpeechRecognizer(it).supportsOnDeviceRecognition
    }.map { locale ->
        val code = locale.languageIdentifier
        val name = locale.displayNameForKey(NSLocaleIdentifier, value = code) ?: code
        code to name
    }.sortedBy { it.second }
}

internal actual val musicShowAlbumArtDescription: StringResource = Res.string.watch_pref_music_show_album_art_desc_ios
