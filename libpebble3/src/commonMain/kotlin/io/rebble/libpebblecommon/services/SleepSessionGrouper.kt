package io.rebble.libpebblecommon.services

import io.rebble.libpebblecommon.database.dao.HealthDao
import io.rebble.libpebblecommon.database.entity.OverlayDataEntity
import io.rebble.libpebblecommon.health.HealthConstants
import io.rebble.libpebblecommon.health.OverlayType
import io.rebble.libpebblecommon.health.calculateSleepDayWindow
import kotlin.math.round

/**
 * A single sleep overlay interval at its real timestamp.
 * Light intervals correspond to Sleep/Nap containers; deep intervals are
 * the DeepSleep/DeepNap sub-intervals that occur within them.
 */
public data class SleepInterval(
    val start: Long,
    val end: Long,
    val isDeep: Boolean,
    val isNap: Boolean = false,
)

/**
 * Represents a grouped sleep session combining multiple sleep/deep sleep entries.
 * [intervals] holds the constituent overlay intervals at their real timestamps,
 * which the timeline UI renders directly so that interspersed deep-sleep periods
 * and awake gaps within the session show up correctly.
 */
public data class SleepSession(
    var start: Long,
    var end: Long,
    var totalSleep: Long = 0,
    var deepSleep: Long = 0,
    val intervals: MutableList<SleepInterval> = mutableListOf(),
)

/**
 * A day's sleep, comprising one or more chronologically-ordered sessions
 * (e.g. a main sleep + a nap, or split sleep with a wake gap) plus the
 * aggregate totals across all sessions.
 *
 * Splitting bedtime/wake-up into [firstStart] / [lastEnd] preserves the full
 * span when there are multiple sessions, instead of collapsing to a single
 * "main" session and losing the others' time ranges. Naps don't affect either,
 * unless the day has nothing else.
 */
public data class DailySleep(
    val sessions: List<SleepSession>,
    val totalSleep: Long,
    val deepSleep: Long,
) {
    val firstStart: Long get() = sessions.fallAsleepTime()
    val lastEnd: Long get() = sessions.wakeupTime()
    val intervals: List<SleepInterval> get() = sessions.flatMap { it.intervals }
}

private fun List<SleepSession>.regularSleep() = flatMap { it.intervals }.filter { !it.isDeep && !it.isNap }

internal fun List<SleepSession>.fallAsleepTime(): Long = regularSleep().minOfOrNull { it.start } ?: first().start

internal fun List<SleepSession>.wakeupTime(): Long = regularSleep().maxOfOrNull { it.end } ?: last().end

/**
 * Selects the entries belonging to the sleep day [dayStart, dayEnd]: containers (Sleep, Nap) that
 * end in it, as the firmware does, plus the deep sleep nested in those containers.
 */
internal fun entriesForSleepDay(entries: List<OverlayDataEntity>, dayStart: Long, dayEnd: Long): List<OverlayDataEntity> {
    val (deep, containers) = entries.partition {
        val type = OverlayType.fromValue(it.type)
        type == OverlayType.DeepSleep || type == OverlayType.DeepNap
    }
    val dayContainers = containers.filter { it.startTime + it.duration in (dayStart + 1)..dayEnd }
    return dayContainers + deep.filter { d ->
        dayContainers.any { d.startTime >= it.startTime && d.startTime < it.startTime + it.duration }
    }
}

/**
 * Groups consecutive sleep entries into sessions.
 * Entries within SLEEP_SESSION_GAP_HOURS of each other are part of the same session.
 *
 * Container overlays (Sleep, Nap) count toward totalSleep.
 * Subset overlays (DeepSleep, DeepNap) are nested inside their containers and count
 * toward deepSleep — they represent the same time already in totalSleep, not additional time.
 * This matches the firmware's ActivitySession model.
 */
internal fun groupSleepSessions(sleepEntries: List<OverlayDataEntity>): List<SleepSession> {
    val sessions = mutableListOf<SleepSession>()

    sleepEntries.sortedBy { it.startTime }.forEach { entry ->
        val overlayType = OverlayType.fromValue(entry.type)
        val isContainer = overlayType == OverlayType.Sleep || overlayType == OverlayType.Nap
        val isDeep = overlayType == OverlayType.DeepSleep || overlayType == OverlayType.DeepNap
        val entryEnd = entry.startTime + entry.duration
        val interval = SleepInterval(entry.startTime, entryEnd, isDeep, isNap = overlayType == OverlayType.Nap)

        val existingSession = sessions.lastOrNull()?.takeIf {
            entry.startTime <= it.end + SLEEP_SESSION_GAP_SECONDS
        }

        if (existingSession != null) {
            existingSession.end = maxOf(existingSession.end, entryEnd)
            if (isContainer) existingSession.totalSleep += entry.duration
            if (isDeep) existingSession.deepSleep += entry.duration
            existingSession.intervals.add(interval)
        } else {
            sessions.add(
                SleepSession(
                    start = entry.startTime,
                    end = entryEnd,
                    totalSleep = if (isContainer) entry.duration else 0,
                    deepSleep = if (isDeep) entry.duration else 0,
                    intervals = mutableListOf(interval),
                )
            )
        }
    }

    return sessions
}

/**
 * Fetches sleep entries for a given day and groups them into sessions.
 * "Today's sleep" means sleep that ended between 9 PM yesterday and 9 PM today.
 *
 * @return All sessions for the day plus aggregate totals, or null if no sleep data
 */
internal suspend fun fetchAndGroupDailySleep(
    healthDao: HealthDao,
    dayStartEpochSec: Long,
    timeZone: kotlinx.datetime.TimeZone
): DailySleep? {
    val (sleepDayStart, sleepDayEnd) = calculateSleepDayWindow(dayStartEpochSec, timeZone)

    val sleepEntries = entriesForSleepDay(
        healthDao.getOverlayEntries(sleepDayStart - MAX_SLEEP_SECONDS, sleepDayEnd, HealthConstants.SLEEP_TYPES),
        sleepDayStart,
        sleepDayEnd,
    )

    val logger = co.touchlab.kermit.Logger.withTag("SleepSessionGrouper")
    logger.d {
        val entries = sleepEntries.map { entry ->
            val type = OverlayType.fromValue(entry.type)?.name ?: "Unknown"
            val durationHrs = round(entry.duration / 360.0) / 10.0
            "  $type: start=${entry.startTime}, duration=${durationHrs}h"
        }.joinToString("\n")
        "Found ${sleepEntries.size} sleep entries for sleep day [${sleepDayStart}-${sleepDayEnd}]:\n$entries"
    }

    val sessions = groupSleepSessions(sleepEntries)

    logger.d {
        val sessionsInfo = sessions.mapIndexed { idx, session ->
            val totalHrs = round(session.totalSleep / 360.0) / 10.0
            val deepHrs = round(session.deepSleep / 360.0) / 10.0
            "  Session $idx: total=${totalHrs}h, deep=${deepHrs}h, start=${session.start}, end=${session.end}"
        }.joinToString("\n")
        "Grouped into ${sessions.size} sessions:\n$sessionsInfo"
    }

    if (sessions.isEmpty()) return null
    return DailySleep(
        sessions = sessions,
        totalSleep = sessions.sumOf { it.totalSleep },
        deepSleep = sessions.sumOf { it.deepSleep },
    )
}

/** How far before the sleep day to look for sleep that ends in it. */
private const val MAX_SLEEP_SECONDS = 24 * 3600L
private const val SLEEP_SESSION_GAP_SECONDS = HealthConstants.SLEEP_SESSION_GAP_HOURS * 3600L
