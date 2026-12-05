package com.rarestardev.turbodownloader.core

import com.rarestardev.turbodownloader.model.DownloadSchedule
import com.rarestardev.turbodownloader.state.PauseReason

/**
 * Chooses a [PauseReason] when a Room row is still [com.rarestardev.turbodownloader.state.DownloadStatus.RUNNING]
 * at manager start. That can only happen if the process was killed mid-transfer.
 *
 * Mid-window kills are stored as [PauseReason.SCHEDULE] so the next schedule-start (boot
 * alarm, [com.rarestardev.turbodownloader.core.TurboDownloader.reconcileSchedule], or an
 * already-open window) can resume them. A download the user paused stays
 * [PauseReason.MANUAL] and is never auto-resumed. No database schema change is required:
 * [PauseReason] is already persisted as text.
 */
internal object InterruptedDownloadPolicy {

    fun pauseReasonForRecovery(
        schedulingEnabled: Boolean,
        schedule: DownloadSchedule?,
        now: Long
    ): PauseReason {
        if (schedulingEnabled && schedule != null && schedule.isActive(now)) {
            return PauseReason.SCHEDULE
        }
        return PauseReason.MANUAL
    }
}
