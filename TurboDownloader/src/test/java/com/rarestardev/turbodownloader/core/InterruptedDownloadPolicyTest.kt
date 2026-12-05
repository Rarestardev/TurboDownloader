package com.rarestardev.turbodownloader.core

import com.rarestardev.turbodownloader.model.DownloadSchedule
import com.rarestardev.turbodownloader.state.PauseReason
import org.junit.Assert.assertEquals
import org.junit.Test

class InterruptedDownloadPolicyTest {

    private val now = 1_000_000L
    private val openWindow = DownloadSchedule(now - 5_000, now + 15_000)
    private val expiredWindow = DownloadSchedule(now - 20_000, now - 1_000)
    private val futureWindow = DownloadSchedule(now + 5_000, now + 15_000)

    @Test
    fun midWindowKill_isSchedulePause_soItCanAutoResume() {
        assertEquals(
            PauseReason.SCHEDULE,
            InterruptedDownloadPolicy.pauseReasonForRecovery(
                schedulingEnabled = true,
                schedule = openWindow,
                now = now
            )
        )
    }

    @Test
    fun killOutsideWindow_isManualPause() {
        assertEquals(
            PauseReason.MANUAL,
            InterruptedDownloadPolicy.pauseReasonForRecovery(true, expiredWindow, now)
        )
        assertEquals(
            PauseReason.MANUAL,
            InterruptedDownloadPolicy.pauseReasonForRecovery(true, futureWindow, now)
        )
        assertEquals(
            PauseReason.MANUAL,
            InterruptedDownloadPolicy.pauseReasonForRecovery(true, null, now)
        )
    }

    @Test
    fun killWhenSchedulingDisabled_isManualPause_evenInsideWindowTimes() {
        assertEquals(
            PauseReason.MANUAL,
            InterruptedDownloadPolicy.pauseReasonForRecovery(
                schedulingEnabled = false,
                schedule = openWindow,
                now = now
            )
        )
    }
}