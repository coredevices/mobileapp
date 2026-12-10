package coredevices.util.storage

import io.rebble.libpebblecommon.connection.AppContext

/** [parts] splits [bytes] by top-level entry. */
data class StorageUsage(val label: String, val bytes: Long, val parts: List<StorageUsage> = emptyList())

/**
 * On-disk size of the app's own container, by top-level directory. Walks the tree, so it blocks —
 * call off the main thread.
 */
expect fun AppContext.appStorageBreakdown(): List<StorageUsage>

private const val MAX_STORAGE_PARTS = 10

fun formatStorageSummary(usage: List<StorageUsage>): String = buildString {
    append("\nStorage usage:")
    usage.sortedByDescending { it.bytes }.forEach {
        append("\n  ${it.label}: ${formatBytes(it.bytes)}")
        val parts = it.parts.filter { part -> part.bytes > 0 }.sortedByDescending { part -> part.bytes }
        parts.take(MAX_STORAGE_PARTS).forEach { part ->
            append("\n    ${part.label}: ${formatBytes(part.bytes)}")
        }
        val others = parts.drop(MAX_STORAGE_PARTS)
        if (others.isNotEmpty()) {
            append("\n    others (${others.size}): ${formatBytes(others.sumOf { part -> part.bytes })}")
        }
    }
    append("\n  total: ${formatBytes(usage.sumOf { it.bytes })}")
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val rounded = (value * 10).toLong() / 10.0
    return "$rounded ${units[unit]}"
}

/** "12.3 MB · 1.1 MB mobile · 345 requests", or with [split] sent and received separately. */
fun formatDataUsage(sentBytes: Long, receivedBytes: Long, mobileBytes: Long, requests: Long, split: Boolean = false): String =
    listOfNotNull(
        if (split) "${formatBytes(sentBytes)} sent" else (sentBytes + receivedBytes).takeIf { it > 0 }?.let(::formatBytes),
        if (split) "${formatBytes(receivedBytes)} received" else null,
        mobileBytes.takeIf { it > 0 }?.let { "${formatBytes(it)} mobile" },
        if (requests == 1L) "1 request" else "$requests requests",
    ).joinToString(" · ")
