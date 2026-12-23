package io.rebble.libpebblecommon.music

import io.rebble.libpebblecommon.io.rebble.libpebblecommon.music.SearchSessionCandidate
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.music.chooseSearchSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class SearchSessionChoiceTest {
    private fun candidate(
        id: String,
        state: PlaybackState,
        lastPlayedAt: Instant = Instant.DISTANT_PAST,
    ) = SearchSessionCandidate(id, state, lastPlayedAt)

    @Test
    fun `current target wins when it supports search`() {
        val current = candidate("current", PlaybackState.Paused, Instant.fromEpochMilliseconds(1))
        val playing = candidate("playing", PlaybackState.Playing, Instant.fromEpochMilliseconds(2))

        assertEquals("current", chooseSearchSession(listOf(current, playing), current.id))
    }

    @Test
    fun `stale current target is ignored`() {
        val paused = candidate("paused", PlaybackState.Paused)

        assertEquals("paused", chooseSearchSession(listOf(paused), current = "missing"))
    }

    @Test
    fun `playing session wins over paused`() {
        val paused = candidate("paused", PlaybackState.Paused, Instant.fromEpochMilliseconds(2))
        val playing = candidate("playing", PlaybackState.Playing, Instant.fromEpochMilliseconds(1))

        assertEquals("playing", chooseSearchSession(listOf(paused, playing), current = null))
    }

    @Test
    fun `buffering session wins over paused`() {
        val paused = candidate("paused", PlaybackState.Paused, Instant.fromEpochMilliseconds(2))
        val buffering = candidate("buffering", PlaybackState.Buffering)

        assertEquals("buffering", chooseSearchSession(listOf(paused, buffering), current = null))
    }

    @Test
    fun `most recently played paused session wins`() {
        val older = candidate("older", PlaybackState.Paused, Instant.fromEpochMilliseconds(1))
        val newer = candidate("newer", PlaybackState.Paused, Instant.fromEpochMilliseconds(2))

        assertEquals("newer", chooseSearchSession(listOf(older, newer), current = null))
    }

    @Test
    fun `no candidates`() {
        assertNull(chooseSearchSession(emptyList(), current = null))
    }
}
