package com.rarestardev.turbodownloader.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the EMA speed used by the progress state and notification (added in 1.6.0). */
class SpeedCalculatorTest {

    @Test
    fun `no value before a full window`() {
        val calc = SpeedCalculator()
        calc.reset(0, 0)
        assertNull(calc.sample(500_000, 500))
        assertEquals(0L, calc.bytesPerSecond)
    }

    @Test
    fun `first window is used as is`() {
        val calc = SpeedCalculator()
        calc.reset(0, 0)
        assertEquals(1_000_000L, calc.sample(1_000_000, 1_000))
    }

    @Test
    fun `later windows are smoothed`() {
        val calc = SpeedCalculator(alpha = 0.5)
        calc.reset(0, 0)
        calc.sample(1_000_000, 1_000)               // 1 MB/s
        assertEquals(2_000_000L, calc.sample(4_000_000, 2_000)) // window 3 MB/s -> (3+1)/2
    }

    @Test
    fun `progress going back never gives a negative speed`() {
        val calc = SpeedCalculator()
        calc.reset(1_000_000, 0)
        assertNull(calc.sample(200_000, 1_500))
        val speed = calc.sample(400_000, 2_500)
        assertTrue(speed != null && speed >= 0)
    }

    @Test
    fun `eta uses the smoothed speed`() {
        val calc = SpeedCalculator()
        calc.reset(0, 0)
        assertEquals(-1L, calc.etaMillis(1_000))
        calc.sample(1_000, 1_000)                    // 1000 B/s
        assertEquals(5_000L, calc.etaMillis(5_000))
        assertEquals(-1L, calc.etaMillis(-1))
    }
}
