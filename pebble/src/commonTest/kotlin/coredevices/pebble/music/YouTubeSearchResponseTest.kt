package coredevices.pebble.music

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YouTubeSearchResponseTest {
    @Test
    fun `uses the first video id`() {
        val response = Json.decodeFromString<YouTubeSearchResponse>(
            """{"items":[{"id":{"videoId":"first"}},{"id":{"videoId":"second"}}]}"""
        )

        assertEquals("first", response.firstVideoId())
    }

    @Test
    fun `skips missing and blank ids`() {
        val response = Json.decodeFromString<YouTubeSearchResponse>(
            """{"items":[{"id":{}},{"id":{"videoId":""}},{"id":{"videoId":"valid"}}]}"""
        )

        assertEquals("valid", response.firstVideoId())
    }

    @Test
    fun `no items`() {
        val response = Json.decodeFromString<YouTubeSearchResponse>("""{"items":[]}""")

        assertNull(response.firstVideoId())
    }
}
