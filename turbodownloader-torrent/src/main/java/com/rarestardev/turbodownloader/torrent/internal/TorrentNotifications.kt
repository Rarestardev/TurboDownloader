package com.rarestardev.turbodownloader.torrent.internal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.rarestardev.turbodownloader.torrent.R
import com.rarestardev.turbodownloader.torrent.TorrentDownloadStatus
import com.rarestardev.turbodownloader.torrent.TorrentState
import java.util.Locale
import kotlin.math.absoluteValue

/**
 * Notifications of [TorrentService], in the same style as the core module's download
 * notifications: one per torrent with Pause / Resume / Cancel actions. Every text comes from a
 * `turbo_torrent_*` string resource that the host app can override.
 */
internal object TorrentNotifications {
    const val CHANNEL_ID = "turbodownloader_torrent_channel"
    const val SUMMARY_ID = 9201

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.turbo_torrent_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = context.getString(R.string.turbo_torrent_channel_description) }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    fun notificationId(id: String): Int = id.hashCode().absoluteValue % 1_000_000 + 20_000

    /** Ongoing notification that keeps the service in the foreground. */
    fun summary(context: Context, active: Int): Notification =
        base(context)
            .setContentTitle(context.getString(R.string.turbo_torrent_service_title))
            .setContentText(context.resources.getQuantityString(R.plurals.turbo_torrent_service_text, active, active))
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    fun forState(context: Context, state: TorrentState): Notification? = when (state.status) {
        TorrentDownloadStatus.METADATA, TorrentDownloadStatus.CHECKING, TorrentDownloadStatus.DOWNLOADING,
        TorrentDownloadStatus.SAVING -> running(context, state)

        TorrentDownloadStatus.PAUSED -> base(context)
            .setContentTitle(context.getString(R.string.turbo_torrent_paused_title))
            .setContentText(state.name)
            .setSubText(progressText(state))
            .addAction(0, context.getString(R.string.turbo_torrent_action_resume), action(context, TorrentService.ACTION_RESUME, state.id))
            .addAction(0, context.getString(R.string.turbo_torrent_action_cancel), action(context, TorrentService.ACTION_CANCEL, state.id))
            .build()

        TorrentDownloadStatus.COMPLETED -> base(context)
            .setContentTitle(context.getString(R.string.turbo_torrent_completed_title))
            .setContentText(state.name)
            .setAutoCancel(true)
            .build()

        TorrentDownloadStatus.FAILED -> base(context)
            .setContentTitle(context.getString(R.string.turbo_torrent_failed_title))
            .setContentText(state.error ?: state.name)
            .addAction(0, context.getString(R.string.turbo_torrent_action_resume), action(context, TorrentService.ACTION_RESUME, state.id))
            .build()
    }

    private fun running(context: Context, state: TorrentState): Notification {
        val title = when (state.status) {
            TorrentDownloadStatus.METADATA -> context.getString(R.string.turbo_torrent_metadata_title)
            TorrentDownloadStatus.CHECKING -> context.getString(R.string.turbo_torrent_checking_title)
            TorrentDownloadStatus.SAVING -> context.getString(R.string.turbo_torrent_saving_title)
            else -> context.getString(R.string.turbo_torrent_running_title, state.percent)
        }
        val known = state.totalBytes > 0 && state.status == TorrentDownloadStatus.DOWNLOADING
        return base(context)
            .setContentTitle(title)
            .setContentText(state.name)
            .setSubText(
                context.getString(
                    R.string.turbo_torrent_running_text,
                    progressText(state),
                    formatBytes(state.downloadSpeedBytesPerSec) + "/s",
                    state.peers + state.seeds
                )
            )
            .setProgress(100, state.percent, !known)
            .setOngoing(true)
            .addAction(0, context.getString(R.string.turbo_torrent_action_pause), action(context, TorrentService.ACTION_PAUSE, state.id))
            .addAction(0, context.getString(R.string.turbo_torrent_action_cancel), action(context, TorrentService.ACTION_CANCEL, state.id))
            .build()
    }

    private fun base(context: Context): NotificationCompat.Builder {
        createChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.turbo_torrent_ic)
            .setSilent(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(launchIntent(context))
    }

    private fun launchIntent(context: Context): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(
            context, 9200, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun action(context: Context, action: String, id: String): PendingIntent {
        val intent = Intent(context, TorrentService::class.java)
            .setAction(action)
            .putExtra(TorrentService.EXTRA_ID, id)
        return PendingIntent.getService(
            context,
            (action + id).hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun progressText(state: TorrentState): String =
        if (state.totalBytes > 0) "${formatBytes(state.downloadedBytes)} / ${formatBytes(state.totalBytes)}"
        else formatBytes(state.downloadedBytes)

    /** Binary units with Latin digits, like the core module (`120.5 MB`). */
    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "${bytes.coerceAtLeast(0)} B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes / 1024.0
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(Locale.US, if (unit >= 2) "%.2f %s" else "%.1f %s", value, units[unit])
    }
}
