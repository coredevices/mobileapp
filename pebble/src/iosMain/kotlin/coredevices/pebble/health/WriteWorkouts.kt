package coredevices.pebble.health

import com.viktormykhailiv.kmp.health.HealthManager
import com.viktormykhailiv.kmp.health.records.ExerciseSessionRecord
import com.viktormykhailiv.kmp.health.records.ExerciseType
import io.rebble.libpebblecommon.health.OverlayType
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.datetime.toNSDate
import platform.HealthKit.HKHealthStore
import platform.HealthKit.HKMetadataKeyExternalUUID
import platform.HealthKit.HKMetadataKeyWasUserEntered
import platform.HealthKit.HKWorkout
import platform.HealthKit.HKWorkoutActivityType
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
import kotlin.coroutines.resume

// Not through health-kmp: it labels cycling as a triathlon, and has no pickleball
internal actual suspend fun HealthManager.writeWorkouts(workouts: List<ExerciseSessionRecord>): Result<Unit> =
    suspendCancellableCoroutine { continuation ->
        // All or none, as HealthKit doesn't dedupe records written again after a failure
        HKHealthStore().saveObjects(workouts.map { it.toHKWorkout() }) { success, error ->
            continuation.resume(
                if (success) Result.success(Unit)
                else Result.failure(IllegalStateException(error?.localizedDescription))
            )
        }
    }

internal fun ExerciseSessionRecord.toHKWorkout(): HKWorkout = HKWorkout.workoutWithActivityType(
    workoutActivityType = activityType(),
    startDate = startTime.toNSDate(),
    endDate = endTime.toNSDate(),
    workoutEvents = null,
    totalEnergyBurned = null,
    totalDistance = null,
    metadata = mapOf(
        HKMetadataKeyExternalUUID to metadata.id,
        HKMetadataKeyWasUserEntered to false,
    ),
)

private fun ExerciseSessionRecord.activityType(): HKWorkoutActivityType = when (exerciseType) {
    ExerciseType.Walking -> HKWorkoutActivityTypeWalking
    ExerciseType.Running -> HKWorkoutActivityTypeRunning
    ExerciseType.Biking -> HKWorkoutActivityTypeCycling
    ExerciseType.StrengthTraining -> HKWorkoutActivityTypeTraditionalStrengthTraining
    ExerciseType.SwimmingPool -> HKWorkoutActivityTypeSwimming
    ExerciseType.Skiing -> HKWorkoutActivityTypeDownhillSkiing
    ExerciseType.Tennis -> HKWorkoutActivityTypeTennis
    ExerciseType.Boxing -> HKWorkoutActivityTypeBoxing
    ExerciseType.Rowing -> HKWorkoutActivityTypeRowing
    else -> if (title == OverlayType.Pickleball.name) HKWorkoutActivityTypePickleball else HKWorkoutActivityTypeOther
}
