package io.rebble.libpebblecommon.io.rebble.libpebblecommon.music

import io.rebble.libpebblecommon.music.PlaybackState
import kotlin.time.Instant

internal data class SearchSessionCandidate<T>(
    val id: T,
    val state: PlaybackState,
    val lastPlayedAt: Instant,
)

internal fun <T> chooseSearchSession(
    candidates: List<SearchSessionCandidate<T>>,
    current: T?,
): T? {
    if (candidates.isEmpty()) return null
    if (current != null && candidates.any { it.id == current }) return current
    val playing = candidates
        .filter { it.state == PlaybackState.Playing }
        .maxByOrNull { it.lastPlayedAt }
    return playing?.id
        ?: candidates.firstOrNull { it.state == PlaybackState.Buffering }?.id
        ?: candidates.maxByOrNull { it.lastPlayedAt }?.id
}
