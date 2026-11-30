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
import com.rarestardev.turbodownloader.state.DownloadId
import kotlin.jvm.java

internal object NotificationHelper {
    private const val CHANNEL_ID = "turbodownloader_channel"

    const val ACTION_PAUSE = "ACTION_PAUSE"
    const val ACTION_RESUME = "ACTION_RESUME"
    const val ACTION_CANCEL = "ACTION_CANCEL"
    const val ACTION_CLICK = "ACTION_CLICK"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "turbodownloader",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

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
            .setContentTitle(
                "Turbo Downloader"
            )
            .setContentText(
                "Download service running"
            )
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
     */
    fun create(context: Context, id: DownloadId, progress: Int): Notification {
        createChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(
                android.R.drawable.stat_sys_download
            )
            .setContentTitle(
                "در حال دانلود"
            )
            .setContentText(
                "پیشرفت: $progress%"
            )
            .setProgress(
                100,
                progress,
                false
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
     */
    fun createPaused(
        context: Context,
        id: DownloadId,
        progress: Float
    ): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(
                android.R.drawable.ic_media_play
            )
            .setContentTitle(
                "دانلود متوقف شد"
            )
            .setContentText(
                "$progress%"
            )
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
                "دانلود کامل شد"
            )
            .setContentText(
                "فایل آماده است"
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
                "خطا در دانلود"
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
}