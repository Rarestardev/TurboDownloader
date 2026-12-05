package com.rarestardev.turbodownloader.service

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import android.util.Log
import androidx.core.app.ServiceCompat
import com.rarestardev.turbodownloader.core.DownloadManager
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.state.DownloadState
import com.rarestardev.turbodownloader.storage.DownloadDatabase
import com.rarestardev.turbodownloader.utils.NotificationThrottle
import com.rarestardev.turbodownloader.utils.TurboConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

internal class DownloadService : Service() {
    companion object {
        const val ACTION_SCHEDULE_START =
            "com.rarestardev.turbodownloader.service.SCHEDULE_START"

        const val ACTION_SCHEDULE_END =
            "com.rarestardev.turbodownloader.service.SCHEDULE_END"
    }
    private lateinit var manager: DownloadManager
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var foregroundStarted = false

    /**
     * At most ~1 progress notification per second per download (since 1.6.0). The state map is
     * emitted whenever any download changes, so without this every running download would be
     * re-posted many times per second and Android would start dropping updates.
     * Unchanged states are skipped first so they never use up a slot; the interval is a bit
     * under the manager's ~1s publish rate so real updates are not dropped by jitter.
     */
    private val progressThrottle = NotificationThrottle(intervalMillis = 750L)
    private val lastPostedRunning = HashMap<DownloadId, DownloadState>()

    override fun onCreate() {
        super.onCreate()
        val db = DownloadDatabase.open(applicationContext)

        manager =
            DownloadManagerHolder.manager
                ?: run {
                    val newManager = DownloadManager(
                        db.dao(),
                        serviceScope,
                        applicationContext
                    )

                    DownloadManagerHolder.manager = newManager
                    newManager
                }

        /*try {
            startForeground(
                1,
                NotificationHelper.createForeground(this)
            )
            Log.d("DownloadService", "Foreground started")
        } catch (e: Exception) {
            Log.e("DownloadService", "startForeground failed", e)
        }*/

        serviceScope.launch {
            manager.state.collect { map ->
                map.forEach { (id, state) ->
                    val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

                    if (state !is DownloadState.Running) {
                        // Leaving Running: the next Running update must be shown at once.
                        progressThrottle.reset(id)
                        lastPostedRunning.remove(id)
                    }

                    when (state) {
                        is DownloadState.Running -> {
                            if (foregroundStarted && (
                                    lastPostedRunning[id] == state ||
                                    !progressThrottle.shouldPost(id, System.currentTimeMillis()))
                            ) {
                                return@forEach
                            }
                            lastPostedRunning[id] = state
                            if (!foregroundStarted){

                                promoteToForeground(
                                    notificationId(id),
                                    NotificationHelper.create(
                                        this@DownloadService,
                                        id,
                                        state.progress
                                    )
                                )

                                foregroundStarted = true
                            }else {
                                nm.notify(
                                    notificationId(id),
                                    NotificationHelper.create(
                                        this@DownloadService,
                                        id,
                                        state.progress
                                    )
                                )
                            }
                        }

                        is DownloadState.Paused -> {
                            nm.notify(
                                notificationId(id),
                                NotificationHelper.createPaused(
                                    this@DownloadService,
                                    id,
                                    state.progress
                                )
                            )
                        }

                        is DownloadState.Completed -> {
                            nm.notify(
                                notificationId(id),
                                NotificationHelper.createCompleted(
                                    this@DownloadService
                                )
                            )
                        }

                        is DownloadState.Failed -> {
                            nm.notify(
                                notificationId(id),
                                NotificationHelper.createFailed(
                                    this@DownloadService,
                                    id
                                )
                            )
                        }

                        is DownloadState.Cancelled -> {
                            nm.cancel(
                                notificationId(id)
                            )
                        }

                        else -> {}
                    }
                }
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (!foregroundStarted) {
            promoteToForeground(
                1,
                NotificationHelper.createForeground(this)
            )
            foregroundStarted = true
        }

        when (intent?.action) {

            ACTION_SCHEDULE_START -> {
                manager.onScheduleStart(releaseHeldQueue = true)
            }

            ACTION_SCHEDULE_END -> {
                manager.onScheduleEnd()
            }

            NotificationHelper.ACTION_PAUSE -> {
                intent.getStringExtra("DOWNLOAD_ID")?.let {
                    manager.pause(DownloadId(it))
                }
            }

            // Also used by the failed notification: resume works from PAUSED and FAILED and
            // continues from the saved chunks.
            NotificationHelper.ACTION_RESUME -> {
                intent.getStringExtra("DOWNLOAD_ID")?.let {
                    manager.resume(DownloadId(it))
                }
            }

            NotificationHelper.ACTION_CANCEL -> {
                intent.getStringExtra("DOWNLOAD_ID")?.let {
                    manager.cancel(DownloadId(it))
                }
            }
        }

        return START_STICKY
    }

    /**
     * Android 15+ (dataSync / mediaProcessing) calls this when the 6-hour
     * foreground-service quota is exhausted. Transfers are paused with a
     * resumable reason, a notification is shown, and the service is stopped
     * within a few seconds so the process is not killed with a
     * RemoteServiceException.
     */
    @RequiresApi(35)
    override fun onTimeout(startId: Int) {
        onTimeout(startId, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    @RequiresApi(35)
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Foreground service timeout startId= fgsType="
        )
        if (::manager.isInitialized) {
            manager.onForegroundServiceTimeout()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        NotificationHelper.notifyTimeoutPaused(this)
        stopSelf()
    }

    private fun promoteToForeground(id: Int, notification: android.app.Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, id, notification, type)
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.e(TurboConstants.TURBO_DOWNLOADER_LOG, "Destroy")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onBind(intent: Intent?) = null

    private fun notificationId(id: DownloadId): Int {
        return id.value.hashCode().absoluteValue + 1000
    }
}