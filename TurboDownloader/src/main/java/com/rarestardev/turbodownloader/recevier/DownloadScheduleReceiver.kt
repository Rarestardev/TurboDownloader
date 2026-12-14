package com.rarestardev.turbodownloader.recevier

import android.app.ForegroundServiceStartNotAllowedException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.rarestardev.turbodownloader.model.ScheduleSignal
import com.rarestardev.turbodownloader.service.DownloadManagerHolder
import com.rarestardev.turbodownloader.service.DownloadService
import com.rarestardev.turbodownloader.service.NotificationHelper
import com.rarestardev.turbodownloader.storage.DownloadScheduleStorage
import com.rarestardev.turbodownloader.utils.TurboConstants

/**
 * Receives the start and end alarms of the download schedule window, applies them to the
 * download manager and starts the download service. Registered in the library manifest; not exported.
 */
class DownloadScheduleReceiver : BroadcastReceiver() {

    /** Handles [ACTION_START] and [ACTION_END]; other actions are ignored. */
    override fun onReceive(context: Context, intent: Intent) {
        val signal = when (intent.action) {
            ACTION_START -> ScheduleSignal.START
            ACTION_END -> ScheduleSignal.END
            else -> return
        }
        val serviceAction = when (signal) {
            ScheduleSignal.START -> DownloadService.ACTION_SCHEDULE_START
            ScheduleSignal.END -> DownloadService.ACTION_SCHEDULE_END
        }

        val deliveredAt = System.currentTimeMillis()
        val storage = DownloadScheduleStorage(context)
        storage.recordSignal(signal, deliveredAt)
        Log.i(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Schedule alarm delivered: $signal at $deliveredAt"
        )

        when (signal) {
            ScheduleSignal.START -> DownloadManagerHolder.manager?.onScheduleStart(releaseHeldQueue = true)
            ScheduleSignal.END -> DownloadManagerHolder.manager?.onScheduleEnd()
        }

        val appContext = context.applicationContext
        val serviceIntent = Intent(appContext, DownloadService::class.java)
            .setAction(serviceAction)

        try {
            ContextCompat.startForegroundService(appContext, serviceIntent)
            if (signal == ScheduleSignal.START) {
                storage.setPendingScheduleStart(false)
            }
        } catch (exception: Exception) {
            val blocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                exception is ForegroundServiceStartNotAllowedException
            Log.e(
                TurboConstants.TURBO_DOWNLOADER_LOG,
                if (blocked) {
                    "Cannot start the download service from the background without an exact alarm"
                } else {
                    "Unable to start scheduled download service"
                },
                exception
            )
            if (signal == ScheduleSignal.START) {
                storage.setPendingScheduleStart(true)
                NotificationHelper.notifyScheduleStartBlocked(appContext)
            }
        }
    }

    /** Alarm actions handled by this receiver. */
    companion object {
        /** Action of the alarm that opens the schedule window. */
        const val ACTION_START =
            "com.rarestardev.turbodownloader.SCHEDULE_START"

        /** Action of the alarm that closes the schedule window. */
        const val ACTION_END =
            "com.rarestardev.turbodownloader.SCHEDULE_END"
    }
}
