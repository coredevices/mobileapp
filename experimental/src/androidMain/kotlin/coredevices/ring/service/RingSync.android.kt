package coredevices.ring.service

import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import co.touchlab.kermit.Logger
import org.koin.mp.KoinPlatform

private const val APPLE_MUSIC_PACKAGE = "com.apple.android.music"
private val logger = Logger.withTag("RingMediaKeys")

private fun dispatchMediaKey(keyCode: Int) {
    val context: Context = KoinPlatform.getKoin().get()
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    val eventTime = System.currentTimeMillis()
    audioManager.dispatchMediaKeyEvent(
        KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0)
    )
    audioManager.dispatchMediaKeyEvent(
        KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0)
    )
}

/** The session media keys go to, or null without notification access or before Android 13. */
private fun mediaKeySession(): MediaController? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    val context: Context = KoinPlatform.getKoin().get()
    val sessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    return try {
        sessionManager.mediaKeyEventSession?.let { MediaController(context, it) }
    } catch (e: SecurityException) {
        logger.i { "Can't read the media key session: ${e.message}" }
        null
    } catch (e: IllegalArgumentException) {
        // App-virtualization frameworks (e.g. VLite) fail the package ownership check.
        logger.w(e) { "Media key session lookup rejected" }
        null
    }
}

actual fun onPlayPause() {
    val session = mediaKeySession()
    if (session?.packageName != APPLE_MUSIC_PACKAGE) {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        return
    }
    // Apple Music ignores the play/pause toggle key.
    val keyCode = when (session.playbackState?.state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> KeyEvent.KEYCODE_MEDIA_PAUSE
        else -> KeyEvent.KEYCODE_MEDIA_PLAY
    }
    val now = SystemClock.uptimeMillis()
    session.dispatchMediaButtonEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
    session.dispatchMediaButtonEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
}

actual fun onNextTrack() = dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)

actual fun onPreviousTrack() = dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
