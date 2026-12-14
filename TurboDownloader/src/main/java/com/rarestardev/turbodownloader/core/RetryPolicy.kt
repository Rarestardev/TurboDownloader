package com.rarestardev.turbodownloader.core

import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Automatic retry settings for a failing download (since 1.6.0).
 *
 * Every retry continues from the bytes already saved (Room chunk rows + `.part` files + HTTP
 * `Range`); nothing is downloaded again from zero. Between attempts the manager waits with an
 * exponential backoff:
 *
 * `delay(n) = min(initialDelayMillis * multiplier^(n - 1), maxDelayMillis) ± jitterRatio`
 *
 * where `n` is the retry number starting at 1. With the defaults the waits are about
 * 2s, 4s, 8s, 16s (each ±20%), then the download is marked FAILED and can be resumed by the user.
 *
 * @property maxAttempts total attempts including the first one. Must be at least 1.
 * @property initialDelayMillis wait before the first retry. Must be >= 0.
 * @property maxDelayMillis upper bound for one wait. Must be >= [initialDelayMillis].
 * @property multiplier growth factor between waits. Must be >= 1.0.
 * @property jitterRatio random spread applied to each wait, from 0.0 (none) to 1.0.
 */
data class RetryPolicy @JvmOverloads constructor(
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    val initialDelayMillis: Long = DEFAULT_INITIAL_DELAY_MILLIS,
    val maxDelayMillis: Long = DEFAULT_MAX_DELAY_MILLIS,
    val multiplier: Double = DEFAULT_MULTIPLIER,
    val jitterRatio: Double = DEFAULT_JITTER_RATIO
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts must be >= 1, was $maxAttempts" }
        require(initialDelayMillis >= 0) { "initialDelayMillis must be >= 0, was $initialDelayMillis" }
        require(maxDelayMillis >= initialDelayMillis) {
            "maxDelayMillis ($maxDelayMillis) must be >= initialDelayMillis ($initialDelayMillis)"
        }
        require(multiplier >= 1.0) { "multiplier must be >= 1.0, was $multiplier" }
        require(jitterRatio in 0.0..1.0) { "jitterRatio must be in 0.0..1.0, was $jitterRatio" }
    }

    /**
     * Wait time before retry number [retry] (1 = first retry), with jitter applied.
     * The result is never negative and never above [maxDelayMillis].
     */
    @JvmOverloads
    fun delayForRetry(retry: Int, random: Random = Random.Default): Long {
        require(retry >= 1) { "retry must be >= 1, was $retry" }
        val exponential = initialDelayMillis * multiplier.pow(retry - 1)
        val capped = min(exponential, maxDelayMillis.toDouble())
        val jitter = if (jitterRatio == 0.0) 0.0 else capped * jitterRatio * (random.nextDouble() * 2 - 1)
        return (capped + jitter).toLong().coerceIn(0L, maxDelayMillis)
    }

    /** Default values and the [NONE] policy. */
    companion object {
        /** Default total attempts, including the first one. */
        const val DEFAULT_MAX_ATTEMPTS = 5
        /** Default wait before the first retry: 2 seconds. */
        const val DEFAULT_INITIAL_DELAY_MILLIS = 2_000L
        /** Default upper bound for one wait: 60 seconds. */
        const val DEFAULT_MAX_DELAY_MILLIS = 60_000L
        /** Default growth factor between waits. */
        const val DEFAULT_MULTIPLIER = 2.0
        /** Default random spread of each wait: ±20%. */
        const val DEFAULT_JITTER_RATIO = 0.2

        /** No automatic retry: the first error marks the download FAILED. */
        @JvmStatic
        val NONE = RetryPolicy(maxAttempts = 1)
    }
}
