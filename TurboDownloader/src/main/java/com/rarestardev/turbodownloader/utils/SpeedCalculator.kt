package com.rarestardev.turbodownloader.utils

/**
 * Smoothed download speed for the progress state and the notification (since 1.6.0).
 *
 * Bytes are sampled in windows of at least [windowMillis]. The rate of each window is combined
 * with an exponential moving average (EMA):
 *
 * `speed = alpha * windowRate + (1 - alpha) * previousSpeed`
 *
 * so short spikes or stalls of one window do not make the number jump. The first window is
 * used as-is. A drop of the downloaded counter (a chunk restarted from its start) resets the
 * window without producing a negative speed. Not thread-safe; use one instance per transfer.
 *
 * @param alpha weight of the newest window, in (0, 1]. 1.0 = no smoothing.
 * @param windowMillis minimum length of one sample window.
 */
class SpeedCalculator(
    private val alpha: Double = DEFAULT_ALPHA,
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS
) {
    init {
        require(alpha > 0.0 && alpha <= 1.0) { "alpha must be in (0, 1], was $alpha" }
        require(windowMillis > 0) { "windowMillis must be > 0, was $windowMillis" }
    }

    private var windowStartMillis = -1L
    private var windowStartBytes = 0L
    private var smoothed = -1.0

    /** Current smoothed speed in bytes per second (0 before the first full window). */
    val bytesPerSecond: Long
        get() = if (smoothed < 0) 0L else smoothed.toLong()

    /** Starts a new measurement from [downloadedBytes] at [nowMillis] and forgets the speed. */
    fun reset(downloadedBytes: Long, nowMillis: Long) {
        windowStartMillis = nowMillis
        windowStartBytes = downloadedBytes
        smoothed = -1.0
    }

    /**
     * Feeds the total downloaded bytes at [nowMillis].
     *
     * @return the new smoothed speed when a window of [windowMillis] completed, otherwise null.
     * Callers can use a non-null result as the signal to publish a progress update (~1/s).
     */
    fun sample(downloadedBytes: Long, nowMillis: Long): Long? {
        if (windowStartMillis < 0) {
            reset(downloadedBytes, nowMillis)
            return null
        }
        if (downloadedBytes < windowStartBytes) {
            // Progress went back (chunk restarted): restart the window, keep the old speed.
            windowStartBytes = downloadedBytes
            windowStartMillis = nowMillis
            return null
        }
        val elapsed = nowMillis - windowStartMillis
        if (elapsed < windowMillis) return null

        val rate = (downloadedBytes - windowStartBytes) * 1000.0 / elapsed
        smoothed = if (smoothed < 0) rate else alpha * rate + (1 - alpha) * smoothed
        windowStartMillis = nowMillis
        windowStartBytes = downloadedBytes
        return bytesPerSecond
    }

    /**
     * Remaining time in milliseconds for [remainingBytes] at the current speed,
     * or -1 when it cannot be estimated (unknown total or no speed yet).
     */
    fun etaMillis(remainingBytes: Long): Long {
        val speed = bytesPerSecond
        if (remainingBytes < 0 || speed <= 0) return -1L
        return remainingBytes * 1000L / speed
    }

    /** Default values. */
    companion object {
        /** Default weight of the newest window. */
        const val DEFAULT_ALPHA = 0.3
        /** Default minimum sample window: one second. */
        const val DEFAULT_WINDOW_MILLIS = 1_000L
    }
}
