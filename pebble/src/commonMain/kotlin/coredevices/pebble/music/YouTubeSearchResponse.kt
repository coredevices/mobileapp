package coredevices.pebble.music

import kotlinx.serialization.Serializable

@Serializable
internal data class YouTubeSearchResponse(
    val items: List<Item> = emptyList(),
) {
    @Serializable
    internal data class Item(val id: Id? = null)

    @Serializable
    internal data class Id(val videoId: String? = null)

    fun firstVideoId(): String? = items.firstNotNullOfOrNull {
        it.id?.videoId?.takeIf(String::isNotBlank)
    }
}
