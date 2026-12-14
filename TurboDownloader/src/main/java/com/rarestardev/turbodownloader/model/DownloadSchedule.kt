package com.rarestardev.turbodownloader.model

/**
 * A one-time download window, in epoch milliseconds. Downloads run only between [startAtMillis]
 * and [endAtMillis] while scheduling is enabled. The window does not repeat.
 *
 * @property startAtMillis when the window opens. Must be greater than zero.
 * @property endAtMillis when the window closes. Must be after [startAtMillis].
 * @throws IllegalArgumentException when the values break these rules.
 */
data class DownloadSchedule(
    val startAtMillis: Long,
    val endAtMillis: Long
) {
    init {
        require(startAtMillis > 0) { "startAtMillis must be greater than zero" }
        require(endAtMillis > startAtMillis) { "endAtMillis must be after startAtMillis" }
    }

    /** True when [now] is before the window opens. */
    @JvmOverloads
    fun isBeforeStart(now: Long = System.currentTimeMillis()) = now < startAtMillis

    /** True when [now] is inside the window (start included, end excluded). */
    @JvmOverloads
    fun isActive(now: Long = System.currentTimeMillis()) = now in startAtMillis until endAtMillis

    /** True when [now] is at or after the end of the window. */
    @JvmOverloads
    fun isExpired(now: Long = System.currentTimeMillis()) = now >= endAtMillis
}

/**
 * Why a window is not valid, as returned by [validateDownloadSchedule].
 *
 * - `START_NOT_POSITIVE`: the start time is zero or negative.
 * - `END_NOT_AFTER_START`: the end time is not after the start time.
 * - `END_NOT_IN_FUTURE`: the window has already ended.
 */
enum class ScheduleIssue {
    START_NOT_POSITIVE,
    END_NOT_AFTER_START,
    END_NOT_IN_FUTURE
}

/**
 * Where a time falls relative to a window, as returned by [schedulePhase].
 *
 * - `NONE`: there is no window.
 * - `WAITING`: the window has not opened yet.
 * - `ACTIVE`: the window is open.
 * - `EXPIRED`: the window has ended.
 */
enum class SchedulePhase {
    NONE,
    WAITING,
    ACTIVE,
    EXPIRED
}

/**
 * Structural and timing rules shared by the scheduler and the scheduling screen.
 * A one-time window may already have started, but its end must still be ahead of [now].
 */
fun validateDownloadSchedule(
    startAtMillis: Long,
    endAtMillis: Long,
    now: Long
): ScheduleIssue? {
    if (startAtMillis <= 0L) return ScheduleIssue.START_NOT_POSITIVE
    if (endAtMillis <= startAtMillis) return ScheduleIssue.END_NOT_AFTER_START
    if (endAtMillis <= now) return ScheduleIssue.END_NOT_IN_FUTURE
    return null
}

/** Returns the [SchedulePhase] of [schedule] at [now] (epoch milliseconds). */
fun schedulePhase(schedule: DownloadSchedule?, now: Long): SchedulePhase {
    return when {
        schedule == null -> SchedulePhase.NONE
        schedule.isExpired(now) -> SchedulePhase.EXPIRED
        schedule.isBeforeStart(now) -> SchedulePhase.WAITING
        else -> SchedulePhase.ACTIVE
    }
}