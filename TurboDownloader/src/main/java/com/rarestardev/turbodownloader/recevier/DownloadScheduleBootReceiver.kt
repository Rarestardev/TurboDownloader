package com.rarestardev.turbodownloader.recevier

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.rarestardev.turbodownloader.core.DownloadScheduler
import com.rarestardev.turbodownloader.utils.TurboConstants

/**
 * Re-arms the saved download window after events that drop or invalidate AlarmManager
 * timers: reboot, an app update, a wall-clock or time-zone change, and a grant or
 * revocation of [android.Manifest.permission.SCHEDULE_EXACT_ALARM].
 *
 * `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` use a delayed start so a `dataSync`
 * foreground service is not started directly from those receivers (forbidden when
 * the host targets API 35+). Time-change and exact-alarm broadcasts may start work
 * immediately.
 */
class DownloadScheduleBootReceiver : BroadcastReceiver() {

    /** Re-arms the saved schedule window after the event in [intent]. */
    override fun onReceive(context: Context, intent: Intent) {
        val scheduler = DownloadScheduler(context)
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Log.i(TurboConstants.TURBO_DOWNLOADER_LOG, "Re-arming schedule after ${intent.action}")
                scheduler.restoreAfterBoot()
            }
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                Log.i(TurboConstants.TURBO_DOWNLOADER_LOG, "Re-arming schedule after ${intent.action}")
                scheduler.restoreNow()
            }
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
                ) {
                    Log.i(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "Exact-alarm permission changed; re-arming schedule"
                    )
                    scheduler.restoreNow()
                }
            }
        }
    }
}
