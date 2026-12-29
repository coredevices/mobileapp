package io.rebble.libpebblecommon.database.dao

import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.database.entity.HealthDataEntity
import io.rebble.libpebblecommon.database.entity.OverlayDataEntity

private val logger = Logger.withTag("HealthDaoExt")

/** Keeps the movement data with more steps, and the blood oxygen sample with the better signal quality. */
internal fun HealthDataEntity.mergeMinute(incoming: HealthDataEntity): HealthDataEntity {
    val movement = if (incoming.steps > steps) incoming else this
    val oxygen = if (incoming.spo2Percent != null &&
        (spo2Percent == null || (incoming.spo2Quality ?: -1) > (spo2Quality ?: -1))
    ) incoming else this
    if (movement === oxygen) return movement
    return movement.copy(spo2Percent = oxygen.spo2Percent, spo2Quality = oxygen.spo2Quality)
}

internal suspend fun HealthDao.mergeHealthData(data: List<HealthDataEntity>) {
    var inserted = 0
    var skipped = 0
    var replaced = 0

    data.forEach { newData ->
        val existing = getDataAtTimestamp(newData.timestamp)
        if (existing == null) {
            insertHealthData(listOf(newData))
            inserted++
        } else {
            val merged = existing.mergeMinute(newData)
            if (merged == existing) {
                skipped++
            } else {
                insertHealthData(listOf(merged))
                replaced++
            }
        }
    }

    val summary = buildString {
        append("Health data insert complete: ")
        if (inserted > 0) append("$inserted new, ")
        if (replaced > 0) append("$replaced replaced (higher steps or better oxygen sample), ")
        if (skipped > 0) append("$skipped unchanged")
    }
    logger.d { summary }
}

/**
 * Inserts overlay data (sleep, activities) while preventing duplicates.
 * An overlay entry is considered duplicate if it has the same startTime and type.
 * When duplicates exist, keeps the entry with the longer duration to prevent data loss.
 */
internal suspend fun HealthDao.insertOverlayDataWithDeduplication(data: List<OverlayDataEntity>) {
    if (data.isEmpty()) return

    var inserted = 0
    var skipped = 0
    var replaced = 0

    data.forEach { newData ->
        val existing = getOverlayAtStartTimeAndType(newData.startTime, newData.type)
        if (existing == null) {
            insertOverlayData(listOf(newData))
            inserted++
        } else if (newData.duration > existing.duration) {
            logger.d {
                "Replacing overlay at startTime ${newData.startTime}, type ${newData.type}: ${existing.duration}s -> ${newData.duration}s (gained ${newData.duration - existing.duration}s)"
            }
            insertOverlayData(listOf(newData))
            replaced++
        } else if (newData.duration < existing.duration) {
            logger.d {
                "Skipping overlay at startTime ${newData.startTime}, type ${newData.type}: existing ${existing.duration}s > new ${newData.duration}s"
            }
            skipped++
        } else {
            // Same duration - skip as duplicate
            skipped++
        }
    }

    val summary = buildString {
        append("Overlay data insert complete: ")
        if (inserted > 0) append("$inserted new, ")
        if (replaced > 0) append("$replaced replaced (longer duration), ")
        if (skipped > 0) append("$skipped skipped (shorter/equal duration)")
    }
    logger.d { summary }
}
