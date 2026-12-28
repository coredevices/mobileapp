package coredevices.pebble

import android.content.Context
import coredevices.pebble.music.YouTubeMusicSongPlaybackProvider
import coredevices.util.auth.GoogleAuthUtil
import io.ktor.client.HttpClient
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.music.SongPlaybackProvider
import org.koin.core.module.Module
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

actual val platformWatchModule: Module = module {
    single {
        val context = get<Context>()
        AppContext(context.applicationContext)
    }
    single<Platform> { Platform.Android }
    singleOf(::PebbleAndroidDelegate)
    single<SongPlaybackProvider> {
        YouTubeMusicSongPlaybackProvider(
            context = get<Context>(),
            httpClient = get<HttpClient>(),
            googleAuthUtil = get<GoogleAuthUtil>(),
        )
    }
}