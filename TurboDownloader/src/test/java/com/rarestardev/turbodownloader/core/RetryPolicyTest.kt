package com.rarestardev.turbodownloader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Unit tests for the exponential backoff of [RetryPolicy] (added in 1.6.0). */
class RetryPolicyTest {

    @Test
    fun `without jitter delays grow exponentially and stop at the cap`() {
        val policy = RetryPolicy(
            maxAttempts = 10,
            initialDelayMillis = 1_000,
            maxDelayMillis = 5_000,
            multiplier = 2.0,
            jitterRatio = 0.0
        )
        assertEquals(1_000L, policy.delayForRetry(1))
        assertEquals(2_000L, policy.delayForRetry(2))
        assertEquals(4_000L, policy.delayForRetry(3))
        assertEquals(5_000L, policy.delayForRetry(4))
        assertEquals(5_000L, policy.delayForRetry(9))
    }

    @Test
    fun `jitter stays inside the configured ratio and under the cap`() {
        val policy = RetryPolicy(initialDelayMillis = 2_000, maxDelayMillis = 60_000, jitterRatio = 0.2)
        val random = Random(42)
        repeat(200) {
            val delay = policy.delayForRetry(1, random)
            assertTrue("delay $delay out of range", delay in 1_600L..2_400L)
        }
        repeat(200) {
            assertTrue(policy.delayForRetry(20, random) <= 60_000L)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `maxAttempts must be positive`() {
        RetryPolicy(maxAttempts = 0)
    }

    @Test
    fun `NONE allows a single attempt`() {
        assertEquals(1, RetryPolicy.NONE.maxAttempts)
    }
}
