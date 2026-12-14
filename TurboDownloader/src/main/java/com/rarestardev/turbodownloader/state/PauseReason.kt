package com.rarestardev.turbodownloader.state

/**
 * Why a download is paused. It decides what may resume it automatically.
 *
 * - `NONE`: not paused, or paused before this field existed.
 * - `MANUAL`: paused by the user; only an explicit `resume` continues it.
 * - `SCHEDULE`: paused because the schedule window closed; it resumes when the window opens.
 * - `CONCURRENCY`: waiting for a free slot under `maxConcurrentDownloads`; it resumes when a
 *   slot frees up.
 */
enum class PauseReason {
    NONE,
    MANUAL,
    SCHEDULE,
    CONCURRENCY
}