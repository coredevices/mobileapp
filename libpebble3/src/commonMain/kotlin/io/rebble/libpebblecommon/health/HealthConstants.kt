package io.rebble.libpebblecommon.health

/**
 * Centralized constants for health data processing
 */
internal object HealthConstants {
    /**
     * Sleep overlay types that should be counted in sleep statistics.
     * Matches firmware's ActivityMetricSleepSeconds, which sums Sleep + Nap
     * containers with DeepSleep / DeepNap as nested subset intervals.
     */
    val SLEEP_TYPES: List<Int> = listOf(
        OverlayType.Sleep.value,
        OverlayType.DeepSleep.value,
        OverlayType.Nap.value,
        OverlayType.DeepNap.value,
    )

    /** Sleep days run 9 PM to 9 PM. Must match firmware's ACTIVITY_LAST_SLEEP_MINUTE_OF_DAY. */
    const val SLEEP_DAY_CUTOFF_HOURS_BEFORE_MIDNIGHT: Int = 3

    /**
     * Gap threshold for grouping sleep sessions.
     * Sleep entries within this time gap are considered part of the same session.
     */
    const val SLEEP_SESSION_GAP_HOURS: Long = 1L

    /**
     * Number of days to calculate health statistics averages over.
     */
    const val HEALTH_STATS_AVERAGE_DAYS: Int = 30
}

/**
 * Extension function to check if an OverlayType represents any kind of sleep.
 * Includes regular sleep, deep sleep, naps, and deep naps.
 */
internal fun OverlayType.isSleepType(): Boolean =
    this == OverlayType.Sleep ||
    this == OverlayType.DeepSleep ||
    this == OverlayType.Nap ||
    this == OverlayType.DeepNap

