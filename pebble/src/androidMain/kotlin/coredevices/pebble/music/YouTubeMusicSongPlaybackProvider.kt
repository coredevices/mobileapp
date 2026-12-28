package coredevices.pebble.music

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import co.touchlab.kermit.Logger
import coredevices.util.auth.GoogleAuthUtil
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.rebble.libpebblecommon.music.SongPlaybackProvider
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

/**
 * Resolves a query through the YouTube Data API and opens the matching track in YouTube Music.
 *
 * The user must authorize [YouTubeMusicAuth.SCOPES] and grant "display over other apps" for the
 * launch to work while the phone is locked.
 */
internal class YouTubeMusicSongPlaybackProvider(
    private val context: Context,
    private val httpClient: HttpClient,
    private val googleAuthUtil: GoogleAuthUtil,
) : SongPlaybackProvider {
    private val logger = Logger.withTag("YouTubeMusicPlayback")
    private val json = Json { ignoreUnknownKeys = true }

    override val name: String = "YouTube Music"

    override suspend fun play(query: String): Boolean {
        val token = try {
            googleAuthUtil.getAccessToken(YouTubeMusicAuth.SCOPES)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Could not get YouTube access token" }
            null
        } ?: run {
            logger.i { "YouTube Music is not authorized; connect it in settings" }
            return false
        }
        val videoId = try {
            search(query, token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "YouTube search failed" }
            null
        } ?: return false
        val uri = Uri.parse("https://music.youtube.com/watch?v=$videoId")
        if (!Settings.canDrawOverlays(context)) {
            logger.w { "Overlay permission missing; launch may be blocked in the background" }
        }
        logger.i { "Opening $uri" }
        return try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: Exception) {
            logger.w(e) { "Could not open YouTube Music" }
            false
        }
    }

    private suspend fun search(query: String, token: String): String? {
        val body = httpClient.get("https://www.googleapis.com/youtube/v3/search") {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("part", "snippet")
            parameter("type", "video")
            parameter("videoCategoryId", "10")
            parameter("maxResults", "5")
            parameter("q", query)
        }.bodyAsText()
        return json.decodeFromString<YouTubeSearchResponse>(body).firstVideoId()
    }
}
