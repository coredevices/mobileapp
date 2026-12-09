package io.rebble.libpebblecommon.music

/**
 * Optional app-specific playback provider for a free-form song query. Implementations resolve the
 * query in their own service and start playback; they are registered in Koin.
 */
public interface SongPlaybackProvider {
    public val name: String

    /** Returns true when this provider handled the query and started playback. */
    public suspend fun play(query: String): Boolean
}
