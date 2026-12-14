package com.rarestardev.turbodownloader.model

/** Alarm delivered for a schedule window: `START` when it opens, `END` when it closes. */
enum class ScheduleSignal {
    START,
    END
}

/**
 * The last schedule alarm that was delivered, returned by `TurboDownloader.lastScheduleSignal()`.
 *
 * @property signal which alarm was delivered.
 * @property atMillis when it was delivered, in epoch milliseconds.
 */
data class ScheduleSignalRecord(
    val signal: ScheduleSignal,
    val atMillis: Long
)
