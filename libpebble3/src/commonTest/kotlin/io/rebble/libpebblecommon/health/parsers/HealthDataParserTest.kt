package io.rebble.libpebblecommon.health.parsers

import io.rebble.libpebblecommon.database.dao.mergeMinute
import io.rebble.libpebblecommon.health.OverlayType
import io.rebble.libpebblecommon.util.DataBuffer
import io.rebble.libpebblecommon.util.Endian
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HealthDataParserTest {
    private fun stepsItem(version: Int, sampleSize: Int, extraSampleBytes: Int, itemSize: Int, recordNum: Int = 2): ByteArray {
        val buffer = DataBuffer(itemSize)
        buffer.setEndian(Endian.Little)
        buffer.putUShort(version.toUShort())
        buffer.putUInt(1600000000u)
        buffer.putUByte(0u)
        buffer.putUByte(sampleSize.toUByte())
        buffer.putUByte(recordNum.toUByte())
        for (s in 0 until 2) {
            buffer.putUByte((100 + s).toUByte()) // steps
            buffer.putUByte(1u) // orientation
            buffer.putUShort(500u) // vmc
            buffer.putUByte(10u) // light
            buffer.putUByte(2u) // flags
            buffer.putUShort(10u) // resting cal
            buffer.putUShort(50u) // active cal
            buffer.putUShort(7000u) // distance
            buffer.putUByte((60 + s).toUByte()) // hr
            buffer.putUShort(1u) // hr weight
            buffer.putUByte(3u) // hr zone
            repeat(extraSampleBytes) { buffer.putUByte(0xAAu) }
        }
        return buffer.array().toByteArray().copyOf(itemSize)
    }

    @Test
    fun parsesNewerVersionWithLargerSamples() {
        val itemSize = 9 + 15 * 18
        val payload = stepsItem(version = 14, sampleSize = 18, extraSampleBytes = 2, itemSize = itemSize) +
            stepsItem(version = 14, sampleSize = 18, extraSampleBytes = 2, itemSize = itemSize)

        val records = parseStepsData(payload, itemSize.toUShort())

        assertEquals(4, records.size)
        assertEquals(listOf(100, 101, 100, 101), records.map { it.steps })
        assertEquals(listOf(60, 61, 60, 61), records.map { it.heartRate })
        assertTrue(records.all { it.heartRateZone == 3 && it.distanceCm == 7000 })
    }

    @Test
    fun readsOxygenAndQualityWithoutLosingAlignment() {
        for (version in 14..15) {
            val size = if (version == 14) 18 else 20
            val payload = stepsItem(version, size, size - 16, 9 + 2 * size)
            payload[25] = 97
            payload[26] = 6
            payload[25 + size] = 0
            payload[26 + size] = 0
            val rows = parseStepsData(payload, payload.size.toUShort())
            assertEquals(listOf(97, null), rows.map { it.spo2Percent })
            assertEquals(listOf(6, null), rows.map { it.spo2Quality })
            assertEquals(listOf(60, 61), rows.map { it.heartRate })
        }
    }

    @Test
    fun resyncMergesOxygenIndependentlyOfStepCount() {
        val packet = stepsItem(13, 16, 0, 41)
        val active = parseStepsData(packet, 41u).first()
        val resting = active.copy(steps = 0, spo2Percent = 98, spo2Quality = 6)
        val merged = active.copy(spo2Percent = 98, spo2Quality = 6)
        assertEquals(merged, active.mergeMinute(resting))
        assertEquals(merged, resting.mergeMinute(active))
        assertEquals(merged, active.mergeMinute(merged))
        assertEquals(merged, merged.mergeMinute(merged.copy(spo2Percent = 90, spo2Quality = 4)))
    }

    @Test
    fun missingOrInvalidOxygenDoesNotCreateReadings() {
        for ((version, size) in listOf(13 to 16, 14 to 16, 14 to 17, 14 to 18)) {
            val payload = stepsItem(version, size, size - 16, 9 + 2 * size)
            val rows = parseStepsData(payload, payload.size.toUShort())
            assertEquals(2, rows.size)
            assertTrue(rows.all { it.spo2Percent == null && it.spo2Quality == null })
        }
    }

    @Test
    fun skipsNewerVersionWithTooSmallSamples() {
        val itemSize = 9 + 15 * 16
        val payload = stepsItem(version = 14, sampleSize = 15, extraSampleBytes = 0, itemSize = itemSize)

        assertEquals(0, parseStepsData(payload, itemSize.toUShort()).size)
    }

    @Test
    fun skipsVersionAboveFirmwareMax() {
        val itemSize = 9 + 15 * 18
        val payload = stepsItem(version = 20325, sampleSize = 18, extraSampleBytes = 2, itemSize = itemSize)

        assertEquals(0, parseStepsData(payload, itemSize.toUShort()).size)
    }

    @Test
    fun skipsItemWhoseSamplesOverflowItAndParsesNextItem() {
        val itemSize = 9 + 15 * 18
        val payload = stepsItem(version = 14, sampleSize = 18, extraSampleBytes = 2, itemSize = itemSize, recordNum = 16) +
            stepsItem(version = 14, sampleSize = 18, extraSampleBytes = 2, itemSize = itemSize)

        val records = parseStepsData(payload, itemSize.toUShort())

        assertEquals(listOf(100, 101), records.map { it.steps })
    }

    private fun overlayItem(version: Int, itemSize: Int, type: Int = OverlayType.Walk.value): ByteArray {
        val buffer = DataBuffer(itemSize)
        buffer.setEndian(Endian.Little)
        buffer.putUShort(version.toUShort())
        buffer.putUShort(itemSize.toUShort())
        buffer.putUShort(type.toUShort())
        buffer.putUInt(3600u) // utc offset
        buffer.putUInt(1600000000u) // start
        buffer.putUInt(900u) // duration
        buffer.putUShort(1200u) // steps
        buffer.putUShort(40u) // active kcal
        buffer.putUShort(15u) // resting kcal
        buffer.putUShort(800u) // distance
        return buffer.array().toByteArray().copyOf(itemSize)
    }

    @Test
    fun parsesOverlayWalkSession() {
        val itemSize = 28
        val records = parseOverlayData(overlayItem(version = 3, itemSize = itemSize), itemSize.toUShort())

        assertEquals(1, records.size)
        with(records.single()) {
            assertEquals(1200, steps)
            assertEquals(40, activeKiloCalories)
            assertEquals(15, restingKiloCalories)
            assertEquals(800, distanceCm)
        }
    }

    @Test
    fun parsesEveryWorkoutType() {
        val itemSize = 28
        val payload = (5..10).map { overlayItem(version = 3, itemSize = itemSize, type = it) }
            .reduce { all, item -> all + item }

        val records = parseOverlayData(payload, itemSize.toUShort())

        assertEquals((5..10).toList(), records.map { it.type })
        assertTrue(records.all { it.activeKiloCalories == 40 && it.duration == 900L })
    }

    @Test
    fun parsesCyclingRecordLoggedByFirmware() {
        val payload = "03001a00080000000000afd62e6b3c00000000000b0001000000".hexToByteArray()

        with(parseOverlayData(payload, payload.size.toUShort()).single()) {
            assertEquals(OverlayType.Cycling.value, type)
            assertEquals(1798231727L, startTime)
            assertEquals(60L, duration)
            assertEquals(11, activeKiloCalories)
            assertEquals(1, restingKiloCalories)
            assertEquals(0, distanceCm)
        }
    }

    @Test
    fun ignoresStepDataOfSleep() {
        val itemSize = 28
        val payload = overlayItem(version = 3, itemSize = itemSize, type = OverlayType.Sleep.value)

        with(parseOverlayData(payload, itemSize.toUShort()).single()) {
            assertEquals(0, steps)
            assertEquals(0, activeKiloCalories)
        }
    }

    @Test
    fun skipsUnknownOverlayType() {
        val itemSize = 28
        val payload = overlayItem(version = 3, itemSize = itemSize, type = 99) +
            overlayItem(version = 3, itemSize = itemSize, type = OverlayType.Swimming.value)

        assertEquals(OverlayType.Swimming.value, parseOverlayData(payload, itemSize.toUShort()).single().type)
    }

    @Test
    fun parsesNewerCompatibleOverlayVersionWithExtraBytes() {
        val itemSize = 32
        val payload = overlayItem(version = 5, itemSize = itemSize) + overlayItem(version = 5, itemSize = itemSize)

        val records = parseOverlayData(payload, itemSize.toUShort())

        assertEquals(2, records.size)
        assertTrue(records.all { it.steps == 1200 && it.activeKiloCalories == 40 })
    }

    @Test
    fun skipsOverlayVersionWithBit0Cleared() {
        val itemSize = 28
        val payload = overlayItem(version = 4, itemSize = itemSize) + overlayItem(version = 3, itemSize = itemSize)

        val records = parseOverlayData(payload, itemSize.toUShort())

        assertEquals(1, records.size)
        assertEquals(1200, records.single().steps)
    }
}
