package com.rarestardev.turbodownloader.torrent.internal

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rarestardev.turbodownloader.torrent.TorrentState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service (type `dataSync`, like the core `DownloadService`) that keeps the process
 * alive while a torrent is active and shows one notification per torrent. It stops itself when
 * nothing is active. After the system kills and restarts it (`START_STICKY`) it recreates the
 * engine, which restores every torrent from its resume data.
 */
internal class TorrentService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: TorrentEngine? = null
    private val posted = HashMap<String, TorrentState>()
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        goForeground(0)
        val current = try {
            TorrentEngineHolder.getOrCreate(applicationContext, null)
        } catch (e: Throwable) {
            Log.w(TAG, "Torrent engine unavailable", e)
            stopSelf()
            return
        }
        engine = current
        scope.launch { current.states.collect { render(it) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foreground) goForeground(0)
        val id = intent?.getStringExtra(EXTRA_ID)
        val current = engine
        if (id != null && current != null) {
            when (intent.action) {
                ACTION_PAUSE -> current.pause(id)
                ACTION_RESUME -> current.resume(id)
                ACTION_CANCEL -> current.cancel(id)
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun render(states: Map<String, TorrentState>) {
        val manager = NotificationManagerCompat.from(this)
        val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        (posted.keys - states.keys).forEach { id ->
            manager.cancel(TorrentNotifications.notificationId(id))
            posted.remove(id)
        }
        states.values.forEach { state ->
            if (posted[state.id] == state) return@forEach
            posted[state.id] = state
            val notification = TorrentNotifications.forState(this, state) ?: return@forEach
            if (canPost) manager.notify(TorrentNotifications.notificationId(state.id), notification)
        }
        val active = states.values.count { it.isActive }
        if (active == 0) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foreground = false
            stopSelf()
        } else if (canPost) {
            manager.notify(TorrentNotifications.SUMMARY_ID, TorrentNotifications.summary(this, active))
        }
    }

    private fun goForeground(active: Int) {
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                TorrentNotifications.SUMMARY_ID,
                TorrentNotifications.summary(this, active.coerceAtLeast(1)),
                type
            )
            foreground = true
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed", e)
        }
    }

    /**
     * Android 15+ ends `dataSync` services after 6 hours. Active torrents are paused (their
     * pieces and resume data are kept) and the service stops, so the process is not killed.
     */
    @RequiresApi(35)
    override fun onTimeout(startId: Int, fgsType: Int) {
        engine?.let { current -> current.states.value.values.filter { it.isActive }.forEach { current.pause(it.id) } }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isRunning = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    companion object {
        const val ACTION_PAUSE = "com.rarestardev.turbodownloader.torrent.action.PAUSE"
        const val ACTION_RESUME = "com.rarestardev.turbodownloader.torrent.action.RESUME"
        const val ACTION_CANCEL = "com.rarestardev.turbodownloader.torrent.action.CANCEL"
        const val EXTRA_ID = "com.rarestardev.turbodownloader.torrent.extra.ID"
        private const val TAG = "TurboTorrent"

        @Volatile
        var isRunning = false
            private set

        /** Starts the service unless it runs already; Android may refuse it in the background. */
        fun start(context: Context) {
            if (isRunning) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, TorrentService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Could not start the torrent service", e)
            }
        }
    }
}
