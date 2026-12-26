package coredevices.pebble.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HealthChartSelectionsTest {
    @Test
    fun clearRestoresEveryOverviewAndAllowsReselection() {
        val selections = HealthChartSelections()
        selections.activity.tap(0)
        selections.sleep.tap(2)
        selections.tapSleep(0.75f)
        selections.heartRate.tap(10)
        selections.restingHeartRate.tap(3)

        selections.clear()

        assertNull(selections.activity.scrubIndex)
        assertNull(selections.sleep.scrubIndex)
        assertNull(selections.sleepFraction)
        assertNull(selections.heartRate.scrubIndex)
        assertNull(selections.restingHeartRate.scrubIndex)

        selections.activity.tap(0)
        assertEquals(0, selections.activity.scrubIndex)
    }

    @Test
    fun differentBucketMovesSelectionAndSameBucketTogglesOnlyThatChart() {
        val selections = HealthChartSelections()
        selections.restingHeartRate.tap(1)
        selections.heartRate.tap(4)
        selections.heartRate.tap(5)
        assertEquals(5, selections.heartRate.scrubIndex)
        selections.heartRate.tap(5)
        assertNull(selections.heartRate.scrubIndex)
        assertEquals(1, selections.restingHeartRate.scrubIndex)
    }

    @Test
    fun dailySleepTapDismissesTheDraggedTime() {
        val selections = HealthChartSelections()
        selections.tapSleep(0.2f)
        assertEquals(0.2f, selections.sleepFraction)
        selections.sleepFraction = 0.6f
        selections.tapSleep(0.9f)
        assertNull(selections.sleepFraction)
    }
}
