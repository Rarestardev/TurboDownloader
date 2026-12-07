package com.rarestardev.turbodownloader.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.rarestardev.turbodownloader.R
import com.rarestardev.turbodownloader.model.DownloadProgress
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.utils.FormatUtils
import kotlin.jvm.java

internal object NotificationHelper {
    private const val CHANNEL_ID = "turbodownloader_channel"

    const val NOTIFICATION_ID_SCHEDULE_BLOCKED = 9101
    const val NOTIFICATION_ID_TIMEOUT = 9102
    private const val REQUEST_SCHEDULE_START = 9101
    private const val REQUEST_TIMEOUT_OPEN = 9102
    private const val REQUEST_LAUNCH_APP = 9100

    const val ACTION_PAUSE = "ACTION_PAUSE"
    const val ACTION_RESUME = "ACTION_RESUME"
    const val ACTION_CANCEL = "ACTION_CANCEL"
    const val ACTION_CLICK = "ACTION_CLICK"

    /**
     * Creates or updates the download notification channel.
     *
     * The channel id ([CHANNEL_ID]) is stable so existing installations keep their
     * importance and user settings. The user-visible name and description come from
     * `turbo_notification_channel_name` and `turbo_notification_channel_description`
     * and are refreshed on every call, which is how Android updates a channel's
     * label without changing its id.
     */
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.turbo_notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.turbo_notification_channel_description)
            }
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    /**
     * Persistent notification used to put [DownloadService] in the foreground
     * before a per-download notification is ready.
     *
     * The title is the host app's label (`applicationInfo.loadLabel`), or
     * `turbo_notification_service_title` when that resource is non-empty.
     * The text is the neutral `turbo_notification_service_text`. The library
     * name is never shown.
     */
    @SuppressLint("LaunchActivityFromNotification")
    fun createForeground(
        context: Context
    ): Notification {
        createChannel(context)
        val intent = Intent(context, DownloadReceiver::class.java).apply {
            action = ACTION_CLICK
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_MUTABLE
//                    or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.download_ic)
            .setContentTitle(foregroundTitle(context))
            .setContentText(context.getString(R.string.turbo_notification_service_text))
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    /**
     * Ongoing notification of a running download with **Pause** and **Cancel** actions.
     * Cancel was enabled in 1.6.0; labels come from string resources so the host app can
     * override them (`turbo_notification_action_pause`, `turbo_notification_action_cancel`).
     *
     * Since 1.6.0 it shows the transferred size, the **total file size** and the speed:
     * - title: `در حال دانلود 45%` (`turbo_notification_running_title`)
     * - text: `120.5 MB / 1.20 GB • 2.3 MB/s` (`turbo_notification_running_text`)
     * - sub text: remaining time, e.g. `3m 10s مانده` (`turbo_notification_eta`), only when it
     *   can be estimated.
     *
     * When the total size is unknown (server sent no `Content-Length`) the text is
     * `120.5 MB • 2.3 MB/s` (`turbo_notification_running_text_unknown_total`), the title has no
     * percent and the progress bar is indeterminate.
     * Updates are throttled to about one per second by `DownloadService`.
     *
     * @param progress latest progress; `speedBytesPerSec` is the smoothed speed of the manager.
     */
    fun create(context: Context, id: DownloadId, progress: DownloadProgress): Notification {
        createChannel(context)
        val totalKnown = progress.totalBytes > 0
        val percent = progress.percent.coerceIn(0, 100)
        val title = if (totalKnown) {
            context.getString(R.string.turbo_notification_running_title, percent)
        } else {
            context.getString(R.string.turbo_notification_running_title_unknown_total)
        }
        val speed = FormatUtils.formatBytesPerSecond(progress.speedBytesPerSec)
        val text = if (totalKnown) {
            context.getString(
                R.string.turbo_notification_running_text,
                FormatUtils.formatBytes(progress.downloadBytes.coerceAtLeast(0)),
                FormatUtils.formatBytes(progress.totalBytes),
                speed
            )
        } else {
            context.getString(
                R.string.turbo_notification_running_text_unknown_total,
                FormatUtils.formatBytes(progress.downloadBytes.coerceAtLeast(0)),
                speed
            )
        }
        val eta = if (totalKnown && progress.speedBytesPerSec > 0 && progress.remainingTimeMillis > 0) {
            context.getString(
                R.string.turbo_notification_eta,
                FormatUtils.formatEta(progress.remainingTimeMillis / 1000)
            )
        } else {
            null
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(
                android.R.drawable.stat_sys_download
            )
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(eta)
            .setProgress(
                100,
                percent,
                !totalKnown
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(notificationClickIntent(context, id))
            .addAction(
                android.R.drawable.ic_media_pause,
                context.getString(R.string.turbo_notification_action_pause),
                actionIntent(
                    context,
                    id,
                    ACTION_PAUSE
                )
            )
            // Cancel: DownloadReceiver -> DownloadService(ACTION_CANCEL) -> DownloadManager.cancel
            .addAction(cancelAction(context, id))
            .build()
    }


    /**
     * Notification of a paused download with **Resume** and **Cancel** actions (Cancel enabled
     * in 1.6.0). Also shown for downloads that were RUNNING when the process was killed: the
     * manager marks them PAUSED on start-up so this Resume button is available.
     *
     * Since 1.6.0 the text shows percent, saved size and **total file size**, without speed:
     * `45% • 120.5 MB / 1.20 GB` (`turbo_notification_paused_text`), or only the saved size when
     * the total is unknown (`turbo_notification_paused_text_unknown_total`).
     */
    fun createPaused(
        context: Context,
        id: DownloadId,
        progress: DownloadProgress
    ): Notification {
        val downloaded = FormatUtils.formatBytes(progress.downloadBytes.coerceAtLeast(0))
        val text = if (progress.totalBytes > 0) {
            context.getString(
                R.string.turbo_notification_paused_text,
                progress.percent.coerceIn(0, 100),
                downloaded,
                FormatUtils.formatBytes(progress.totalBytes)
            )
        } else {
            context.getString(R.string.turbo_notification_paused_text_unknown_total, downloaded)
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(
                android.R.drawable.ic_media_play
            )
            .setContentTitle(
                context.getString(R.string.turbo_notification_paused_title)
            )
            .setContentText(text)
            .setOngoing(true)
            .addAction(resumeAction(context, id))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            // Cancel: DownloadReceiver -> DownloadService(ACTION_CANCEL) -> DownloadManager.cancel
            .addAction(cancelAction(context, id))
            .build()
    }


    fun createCompleted(
        context: Context
    ): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(
                android.R.drawable.stat_sys_download_done
            )
            .setContentTitle(
                context.getString(R.string.turbo_notification_completed_title)
            )
            .setContentText(
                context.getString(R.string.turbo_notification_completed_text)
            )
            .setAutoCancel(true)
            .build()
    }


    /**
     * Notification for a download in the FAILED state (since 1.6.0 it has actions).
     *
     * - **Resume** sends [ACTION_RESUME] -> `DownloadManager.resume(id)`. The download continues
     *   from the bytes already saved (Room chunk rows + `.part` files + HTTP `Range`), it does not
     *   start from zero, because a failure no longer deletes the partial data.
     * - **Cancel** sends [ACTION_CANCEL] -> `DownloadManager.cancel(id)`, which deletes the row,
     *   the chunk rows and the temp folder, and removes this notification.
     *
     * @param id the failed download; used for the action intents.
     */
    fun createFailed(
        context: Context,
        id: DownloadId
    ): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(
                android.R.drawable.stat_notify_error
            )
            .setContentTitle(
                context.getString(R.string.turbo_notification_failed_title)
            )
            .setContentText(
                context.getString(R.string.turbo_notification_failed_text)
            )
            .setContentIntent(notificationClickIntent(context, id))
            .addAction(resumeAction(context, id))
            .addAction(cancelAction(context, id))
            .setAutoCancel(true)
            .build()
    }

    /** "Resume" button (label from `R.string.turbo_notification_action_resume`). */
    private fun resumeAction(context: Context, id: DownloadId): NotificationCompat.Action =
        NotificationCompat.Action(
            android.R.drawable.ic_media_play,
            context.getString(R.string.turbo_notification_action_resume),
            actionIntent(context, id, ACTION_RESUME)
        )

    /** "Cancel" button (label from `R.string.turbo_notification_action_cancel`). */
    private fun cancelAction(context: Context, id: DownloadId): NotificationCompat.Action =
        NotificationCompat.Action(
            android.R.drawable.ic_menu_close_clear_cancel,
            context.getString(R.string.turbo_notification_action_cancel),
            actionIntent(context, id, ACTION_CANCEL)
        )

    private fun actionIntent(
        context: Context,
        id: DownloadId,
        action: String
    ): PendingIntent {
        val intent = Intent(
            context,
            DownloadReceiver::class.java
        )

        intent.action = action

        intent.putExtra(
            "DOWNLOAD_ID",
            id.value
        )

        return PendingIntent.getBroadcast(
            context,
            id.value.hashCode() + action.hashCode(),
            intent,
            PendingIntent.FLAG_MUTABLE
//                    or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notificationClickIntent(context: Context, id: DownloadId): PendingIntent? {
        val clickIntent =
            Intent(
                context,
                DownloadReceiver::class.java
            ).apply {
                action = ACTION_CLICK
                putExtra(
                    "DOWNLOAD_ID",
                    id.value
                )
            }

        return PendingIntent.getBroadcast(
            context,
            id.value.hashCode(),
            clickIntent,
            PendingIntent.FLAG_MUTABLE
//                    or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Posted when a schedule-start alarm fired but Android refused to start the
     * foreground service from the background (API 31+, typically because exact
     * alarms are not allowed). Tapping it starts [DownloadService], which is
     * allowed as a user-visible notification action, or opens the host app.
     */
    fun notifyScheduleStartBlocked(context: Context) {
        createChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID_SCHEDULE_BLOCKED, createScheduleStartBlocked(context))
    }

    /**
     * Posted after a dataSync foreground-service timeout (API 35+). Transfers
     * have already been paused and saved; tapping opens the host app so the user
     * can resume (bringing the app to the foreground also resets the 6-hour quota).
     */
    fun notifyTimeoutPaused(context: Context) {
        createChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID_TIMEOUT, createTimeoutPaused(context))
    }

    private fun createScheduleStartBlocked(context: Context): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(context.getString(R.string.turbo_notification_schedule_blocked_title))
            .setContentText(context.getString(R.string.turbo_notification_schedule_blocked_text))
            .setContentIntent(scheduleServicePendingIntent(context, DownloadService.ACTION_SCHEDULE_START, REQUEST_SCHEDULE_START))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
    }

    private fun createTimeoutPaused(context: Context): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_pause)
            .setContentTitle(context.getString(R.string.turbo_notification_timeout_title))
            .setContentText(context.getString(R.string.turbo_notification_timeout_text))
            .setContentIntent(launchAppPendingIntent(context) ?: scheduleServicePendingIntent(context, DownloadService.ACTION_SCHEDULE_START, REQUEST_TIMEOUT_OPEN))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
    }

    /**
     * Title of the foreground-service notification: a host override if
     * [R.string.turbo_notification_service_title] is non-empty, otherwise the
     * host application's launcher label. Never the library name.
     */
    private fun foregroundTitle(context: Context): CharSequence {
        val override = context.getString(R.string.turbo_notification_service_title).trim()
        if (override.isNotEmpty()) return override
        return context.applicationInfo.loadLabel(context.packageManager)
    }

    private fun scheduleServicePendingIntent(
        context: Context,
        action: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, DownloadService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, requestCode, intent, flags)
        } else {
            PendingIntent.getService(context, requestCode, intent, flags)
        }
    }

    private fun launchAppPendingIntent(context: Context): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, REQUEST_LAUNCH_APP, launch, flags)
    }
}