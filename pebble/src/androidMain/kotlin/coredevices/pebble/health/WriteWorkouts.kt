package coredevices.pebble.health

import com.viktormykhailiv.kmp.health.HealthManager
import com.viktormykhailiv.kmp.health.records.ExerciseSessionRecord

internal actual suspend fun HealthManager.writeWorkouts(workouts: List<ExerciseSessionRecord>): Result<Unit> =
    writeData(workouts)
