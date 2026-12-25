package coredevices.pebble.health

import com.viktormykhailiv.kmp.health.records.metadata.Device
import com.viktormykhailiv.kmp.health.records.metadata.DeviceType
import com.viktormykhailiv.kmp.health.records.metadata.Metadata
import io.rebble.libpebblecommon.health.OverlayType
import platform.HealthKit.HKMetadataKeyExternalUUID
import platform.HealthKit.HKWorkoutActivityTypeBoxing
import platform.HealthKit.HKWorkoutActivityTypeCycling
import platform.HealthKit.HKWorkoutActivityTypeDownhillSkiing
import platform.HealthKit.HKWorkoutActivityTypeOther
import platform.HealthKit.HKWorkoutActivityTypePickleball
import platform.HealthKit.HKWorkoutActivityTypeRowing
import platform.HealthKit.HKWorkoutActivityTypeRunning
import platform.HealthKit.HKWorkoutActivityTypeSwimming
import platform.HealthKit.HKWorkoutActivityTypeTennis
import platform.HealthKit.HKWorkoutActivityTypeTraditionalStrengthTraining
import platform.HealthKit.HKWorkoutActivityTypeWalking
import kotlin.test.Test
import kotlin.test.assertEquals

class WriteWorkoutsTest {
    @Test
    fun everyWorkoutGetsItsAppleHealthType() {
        val expected = mapOf(
            OverlayType.Walk to HKWorkoutActivityTypeWalking,
            OverlayType.Run to HKWorkoutActivityTypeRunning,
            OverlayType.OpenWorkout to HKWorkoutActivityTypeOther,
            OverlayType.Cycling to HKWorkoutActivityTypeCycling,
            OverlayType.Strength to HKWorkoutActivityTypeTraditionalStrengthTraining,
            OverlayType.Swimming to HKWorkoutActivityTypeSwimming,
            OverlayType.Skiing to HKWorkoutActivityTypeDownhillSkiing,
            OverlayType.Pickleball to HKWorkoutActivityTypePickleball,
            OverlayType.Tennis to HKWorkoutActivityTypeTennis,
            OverlayType.Boxing to HKWorkoutActivityTypeBoxing,
            OverlayType.Rowing to HKWorkoutActivityTypeRowing,
        )
        val metadata = Metadata.autoRecorded(id = "pebble-exercise-1", device = Device(type = DeviceType.Watch))

        OverlayType.entries.filter { it.isWorkout }.forEach { type ->
            val workout = exerciseRecord(type, startTime = 1798231727, duration = 1800, metadata)!!.toHKWorkout()

            assertEquals(expected[type], workout.workoutActivityType, type.name)
            assertEquals(1800.0, workout.duration)
            assertEquals("pebble-exercise-1", workout.metadata?.get(HKMetadataKeyExternalUUID))
        }
    }
}
