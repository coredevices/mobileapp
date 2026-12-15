package io.rebble.libpebblecommon.health.parsers

import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.database.entity.HealthDataEntity
import io.rebble.libpebblecommon.database.entity.OverlayDataEntity
import io.rebble.libpebblecommon.database.entity.Spo2ReadingEntity
import io.rebble.libpebblecommon.health.OverlayType
import io.rebble.libpebblecommon.util.DataBuffer
import io.rebble.libpebblecommon.util.Endian

private val logger = Logger.withTag("HealthDataParser")

/**
 * Result of parsing an ActivityMinuteData (tag 81) payload. Step/HR/overlay data goes into
 * [healthData]; any per-minute SpO2 readings (version 14+ only, where spo2_percent > 0) go into
 * [spo2Readings] keyed by their minute timestamp.
 */
internal data class ParsedHealthData(
    val healthData: List<HealthDataEntity>,
    val spo2Readings: List<Spo2ReadingEntity>,
)

/**
 * Parses step/movement data from the watch's health payload.
 *
 * Supports multiple firmware versions:
 * - Firmware 3.10 and below (version 5)
 * - Firmware 3.11 (version 6) - adds calorie and distance data
 * - Firmware 4.0 (version 7) - adds heart rate data
 * - Firmware 4.1 (version 12) - adds heart rate weight
 * - Firmware 4.3 (version 13) - adds heart rate zone
 * - Firmware 4.4 (version 14) - adds SpO2 (spo2_percent + spo2_quality)
 *
 * @param payload Raw byte array from the watch
 * @param itemSize Size of each data item in bytes
 * @return Parsed health data entities (steps/HR) plus any SpO2 readings, ready for database insertion
 */
internal fun parseStepsData(payload: ByteArray, itemSize: UShort): ParsedHealthData {
    if (payload.isEmpty() || itemSize.toInt() == 0) {
        logger.w { "Cannot parse steps data: empty payload or zero item size" }
        return ParsedHealthData(emptyList(), emptyList())
    }

    val buffer = DataBuffer(payload.toUByteArray())
    val records = mutableListOf<HealthDataEntity>()
    val spo2Readings = mutableListOf<Spo2ReadingEntity>()

    if (payload.size % itemSize.toInt() != 0) {
        logger.w {
            "Steps payload size (${payload.size}) is not a multiple of item size ($itemSize); parsing what we can"
        }
    }

    val packetCount = payload.size / itemSize.toInt()

    for (i in 0 until packetCount) {
        val itemStart = buffer.readPosition
        buffer.setEndian(Endian.Little)

        val version = buffer.getUShort()
        val timestamp = buffer.getUInt()
        buffer.getByte() // unused
        val sampleSize = buffer.getUByte().toInt()
        val recordNum = buffer.getUByte()

        val isNewerVersion = version > VERSION_FW_4_3 && version <= MAX_STEP_VERSION &&
            sampleSize >= VERSION_FW_4_3_SAMPLE_SIZE
        val minSampleSize = if (version >= VERSION_FW_4_4) VERSION_FW_4_4_SAMPLE_SIZE else 0
        val headerSize = buffer.readPosition - itemStart
        val fitsInItem = headerSize + recordNum.toInt() * sampleSize <= itemSize.toInt()
        if ((!SUPPORTED_STEP_VERSIONS.contains(version) && !isNewerVersion) || sampleSize < minSampleSize || !fitsInItem) {
            logger.w {
                "Unsupported health steps record version=$version sampleSize=$sampleSize recordNum=$recordNum, skipping packet $i of $packetCount"
            }
            // Skip to next packet instead of aborting entire payload
            val consumed = buffer.readPosition - itemStart
            val remaining = itemSize.toInt() - consumed
            if (remaining > 0) buffer.getBytes(remaining)
            continue
        }

        var currentTimestamp = timestamp

        for (j in 0 until recordNum.toInt()) {
            val sampleStart = buffer.readPosition
            if (buffer.remaining < maxOf(sampleSize, 5)) {
                logger.w { "Buffer exhausted during steps parsing at record $j/$recordNum in packet $i" }
                break
            }
            val steps = buffer.getUByte().toInt()
            val orientation = buffer.getUByte().toInt()
            val intensity = buffer.getUShort().toInt()
            val lightIntensity = buffer.getUByte().toInt()

            val flags = if (version >= VERSION_FW_3_10_AND_BELOW) {
                buffer.getUByte().toInt()
            } else {
                0
            }

            var restingGramCalories = 0
            var activeGramCalories = 0
            var distanceCm = 0
            var heartRate = 0
            var heartRateWeight = 0
            var heartRateZone = 0
            var spo2Percent = 0
            var spo2Quality = 0

            if (version >= VERSION_FW_3_11) {
                restingGramCalories = buffer.getUShort().toInt()
                activeGramCalories = buffer.getUShort().toInt()
                distanceCm = buffer.getUShort().toInt()
            }

            if (version >= VERSION_FW_4_0) {
                heartRate = buffer.getUByte().toInt()
            }

            if (version >= VERSION_FW_4_1) {
                heartRateWeight = buffer.getUShort().toInt()
            }

            if (version >= VERSION_FW_4_3) {
                heartRateZone = buffer.getUByte().toInt()
            }

            if (version >= VERSION_FW_4_4) {
                spo2Percent = buffer.getUByte().toInt()
                spo2Quality = buffer.getUByte().toInt()
            }

            // Newer versions append fields to each sample
            val unread = sampleSize - (buffer.readPosition - sampleStart)
            if (unread > 0) buffer.getBytes(unread)

            records.add(
                HealthDataEntity(
                    timestamp = currentTimestamp.toLong(),
                    steps = steps,
                    orientation = orientation,
                    intensity = intensity,
                    lightIntensity = lightIntensity,
                    activeMinutes = if ((flags and 2) > 0) 1 else 0,
                    restingGramCalories = restingGramCalories,
                    activeGramCalories = activeGramCalories,
                    distanceCm = distanceCm,
                    heartRate = heartRate,
                    heartRateZone = heartRateZone,
                    heartRateWeight = heartRateWeight
                )
            )

            // Only persist SpO2 samples with an actual reading; most minutes carry 0.
            if (spo2Percent > 0) {
                spo2Readings.add(
                    Spo2ReadingEntity(
                        timestamp = currentTimestamp.toLong(),
                        spo2Percent = spo2Percent,
                        quality = spo2Quality,
                    )
                )
            }

            currentTimestamp += 60u
        }

        val consumed = buffer.readPosition - itemStart
        val expected = itemSize.toInt()
        if (consumed < expected) {
            val skipAmount = expected - consumed
            if (buffer.remaining >= skipAmount) {
                buffer.getBytes(skipAmount)
            } else {
                logger.w { "Buffer exhausted skipping steps padding: consumed=$consumed, expected=$expected, remaining=${buffer.remaining}" }
                break
            }
        } else if (consumed > expected) {
            logger.w { "Health steps item over-read: consumed=$consumed, expected=$expected" }
        }
    }

    return ParsedHealthData(records, spo2Readings)
}

/**
 * Parses overlay data (sleep, activities) from the watch's health payload.
 *
 * Overlay types include:
 * - Sleep and nap sessions (deep sleep, light sleep, naps)
 * - Walk and run activities with step counts and distance
 *
 * @param payload Raw byte array from the watch
 * @param itemSize Size of each data item in bytes
 * @return List of parsed overlay data entities ready for database insertion
 */
internal fun parseOverlayData(payload: ByteArray, itemSize: UShort): List<OverlayDataEntity> {
    if (payload.isEmpty() || itemSize.toInt() == 0) {
        logger.w { "Cannot parse overlay data: empty payload or zero item size" }
        return emptyList()
    }

    val buffer = DataBuffer(payload.toUByteArray())
    buffer.setEndian(Endian.Little)
    val records = mutableListOf<OverlayDataEntity>()

    if (payload.size % itemSize.toInt() != 0) {
        logger.w {
            "Overlay payload size (${payload.size}) is not a multiple of item size ($itemSize); parsing what we can"
        }
    }

    val packetCount = payload.size / itemSize.toInt()
    logger.d { "Parsing $packetCount overlay packets" }

    for (i in 0 until packetCount) {
        val itemStart = buffer.readPosition

        val version = buffer.getUShort()
        buffer.getUShort() // unused
        val rawType = buffer.getUShort().toInt()
        val type = OverlayType.fromValue(rawType)

        // Firmware clears bit 0 of the version for layout changes that aren't append-only
        val compatibleVersion = (version.toInt() and 1) != 0
        if (type == null || !compatibleVersion) {
            val remaining = itemSize.toInt() - 6 // already consumed 6 bytes
            if (remaining > 0) buffer.getBytes(remaining)
            logger.w { "Unsupported overlay type=$rawType version=$version, skipping packet $i" }
            continue
        }

        val offsetUTC = buffer.getUInt()
        val startTime = buffer.getUInt()
        val duration = buffer.getUInt()

        var steps = 0
        var restingKiloCalories = 0
        var activeKiloCalories = 0
        var distanceCm = 0

        if (version < 3.toUShort() || (type != OverlayType.Walk && type != OverlayType.Run)) {
            if (version == 3.toUShort()) {
                // Firmware 3.x includes calorie/distance data even for non-walk/run types
                buffer.getBytes(8)
            }
        } else {
            steps = buffer.getUShort().toInt()
            activeKiloCalories = buffer.getUShort().toInt()
            restingKiloCalories = buffer.getUShort().toInt()
            distanceCm = buffer.getUShort().toInt()
        }

        records.add(
            OverlayDataEntity(
                startTime = startTime.toLong(),
                duration = duration.toLong(),
                type = type.value,
                steps = steps,
                restingKiloCalories = restingKiloCalories,
                activeKiloCalories = activeKiloCalories,
                distanceCm = distanceCm,
                offsetUTC = offsetUTC.toInt()
            )
        )

        val consumed = buffer.readPosition - itemStart
        val expected = itemSize.toInt()
        if (consumed < expected) {
            val skipAmount = expected - consumed
            if (buffer.remaining >= skipAmount) {
                buffer.getBytes(skipAmount)
            } else {
                logger.w { "Buffer exhausted skipping overlay padding: consumed=$consumed, expected=$expected, remaining=${buffer.remaining}" }
                break
            }
        } else if (consumed > expected) {
            logger.w { "Health overlay item over-read: consumed=$consumed, expected=$expected" }
        }
    }

    return records
}

// Firmware version constants for health data parsing
private val VERSION_FW_3_10_AND_BELOW: UShort = 5u
private val VERSION_FW_3_11: UShort = 6u
private val VERSION_FW_4_0: UShort = 7u
private val VERSION_FW_4_1: UShort = 12u
private val VERSION_FW_4_3: UShort = 13u
private const val VERSION_FW_4_3_SAMPLE_SIZE = 16
// Firmware static_asserts ALG_DLS_MINUTES_RECORD_VERSION <= 225
private val MAX_STEP_VERSION: UShort = 225u
private val VERSION_FW_4_4: UShort = 14u
private const val VERSION_FW_4_4_SAMPLE_SIZE = 18
private val SUPPORTED_STEP_VERSIONS = setOf(
    VERSION_FW_3_10_AND_BELOW,
    VERSION_FW_3_11,
    VERSION_FW_4_0,
    VERSION_FW_4_1,
    VERSION_FW_4_3,
    VERSION_FW_4_4,
)
