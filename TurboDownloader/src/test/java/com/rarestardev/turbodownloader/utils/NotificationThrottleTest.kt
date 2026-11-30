package com.rarestardev.turbodownloader.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the per-download notification rate limit (added in 1.6.0). */
class NotificationThrottleTest {

    @Test
    fun `allows one post per interval and key`() {
        val throttle = NotificationThrottle(1_000)
        assertTrue(throttle.shouldPost("a", 0))
        assertFalse(throttle.shouldPost("a", 500))
        assertTrue(throttle.shouldPost("b", 500))
        assertTrue(throttle.shouldPost("a", 1_000))
    }

    @Test
    fun `reset allows an immediate post`() {
        val throttle = NotificationThrottle(1_000)
        assertTrue(throttle.shouldPost("a", 0))
        throttle.reset("a")
        assertTrue(throttle.shouldPost("a", 10))
    }
}
