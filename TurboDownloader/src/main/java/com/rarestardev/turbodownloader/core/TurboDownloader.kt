package com.rarestardev.turbodownloader.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import com.rarestardev.turbodownloader.api.ChunkDownloadApi
import com.rarestardev.turbodownloader.listener.DownloadNotificationListener
import com.rarestardev.turbodownloader.listener.NetworkConnectionListener
import com.rarestardev.turbodownloader.listener.ScheduledQueueFinishedListener
import com.rarestardev.turbodownloader.model.DownloadRequest
import com.rarestardev.turbodownloader.model.DownloadSchedule
import com.rarestardev.turbodownloader.model.ScheduleSignalRecord
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.utils.FormatUtils
import com.rarestardev.turbodownloader.utils.TurboConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration.Companion.milliseconds

class TurboDownloader private constructor(
    private val context: Context,
    private val threadCount: Int,
    private val showFormatter: Boolean,
    private val autoThreading: Boolean,
    private val retryPolicy: RetryPolicy
) {
    private var queueFinishedListener: ScheduledQueueFinishedListener? = null

    private val manager = ChunkDownloadApi.get(context).also { created ->
        created.onScheduledQueueFinished = {
            queueFinishedListener?.onScheduledQueueFinished()
        }
        // Process-wide: the most recently built TurboDownloader defines the retry policy.
        created.retryPolicy = retryPolicy
    }
    private var notificationListener: DownloadNotificationListener? = null
    private var connectionListener: NetworkConnectionListener? = null
    private val torrentManager = TorrentManager(context)

    private val scheduler by lazy {
        DownloadScheduler(context)
    }

    /**
     * Enables or disables torrent download capability.
     * When set to true, it initializes the torrent engine if not already initialized.
     */
    var enableTorrent: Boolean = false
        set(value) {
            field = value
            if (value && !torrentManager.isInitialized) {
                torrentManager.initTorrentDownload()
            }
        }

    /**
     * Internal getter for TorrentManager used for unit testing.
     */
    internal fun getTorrentManager() = torrentManager

    suspend fun startDownload(
        url: String,
        fileName: String? = null
    ): DownloadId? {
        val ext = extractExtension(url)
        val finalName = fileName ?: "file_${System.currentTimeMillis()}.$ext"

        val maxRetries = 5
        val delayMs = 5000L

        for (attempt in 1..maxRetries) {
            if (isInternetAvailable()) {
                connectionListener?.onInternetAvailable()
                val request = DownloadRequest(
                    uri = url,
                    fileName = finalName,
                    threadCount = threadCount,
                    autoThreading = autoThreading
                )
                return manager.enqueue(request)
            }
            Log.w(
                TurboConstants.TURBO_DOWNLOADER_LOG,
                "No internet (attempt $attempt/$maxRetries)"
            )

            if (attempt == maxRetries) {
                Log.e(
                    TurboConstants.TURBO_DOWNLOADER_LOG,
                    "Download failed: no internet after $maxRetries"
                )
                connectionListener?.onInternetFailed()
                return null
            }

            connectionListener?.onRetry(attempt, maxRetries, delayMs)

            delay(delayMs.milliseconds)
        }
        return null
    }

    /**
     * Saves a download in the queue and does not start it.
     * It stays held while scheduling is off, while a window is already open, and across
     * [reconcileSchedule]. It starts when [resume] is called and the window allows it,
     * or when an enabled schedule reaches its start time.
     */
    suspend fun addToQueues(
        url: String,
        fileName: String? = null
    ): DownloadId {
        val ext = extractExtension(url)
        val finalName = fileName ?: "file_${System.currentTimeMillis()}.$ext"

        val request = DownloadRequest(
            uri = url,
            fileName = finalName,
            threadCount = threadCount,
            autoThreading = autoThreading
        )

        val downloadId = manager.addToQueue(request)

        return downloadId
    }

    fun pause(id: DownloadId) = manager.pause(id)

    /**
     * Starts or continues [id] from PAUSED, QUEUED or FAILED. Since 1.6.0 a FAILED download
     * keeps its partial data, so this continues from the saved bytes (HTTP `Range`) instead of
     * downloading again from zero.
     */
    fun resume(id: DownloadId) = manager.resume(id)

    fun removeDownloadFile(id: DownloadId, withFile: Boolean) =
        manager.removeCompleted(id, withFile)

    suspend fun cancel(id: DownloadId) = manager.cancel(id)
    fun release() = manager.release()
    fun downloadState() = manager.state
    fun getAllDownloads() = manager.allDownloads()

    fun queuedListDownload() = manager.allQueuedList()

    fun formatSpeed(speed: Long): String {
        return if (showFormatter) {
            FormatUtils.formatSpeed(speed)
        } else {
            speed.toString()
        }
    }

    fun formatEta(eta: Long): String {
        return if (showFormatter) {
            FormatUtils.formatEta(eta)
        } else {
            eta.toString()
        }
    }

    fun setNotificationListener(listener: DownloadNotificationListener) {
        this.notificationListener = listener
        ChunkDownloadApi.setNotificationListener(listener)
    }

    fun setNetworkConnectionListener(listener: NetworkConnectionListener) {
        this.connectionListener = listener
    }

    private fun extractExtension(url: String): String {
        return url.substringAfterLast('.', "").substringBefore('?')
    }

    /**
     * Turns scheduling on or off after this object already exists.
     *
     * The choice is saved. Turning it on applies the saved window again.
     * Turning it off keeps that window but stops enforcing it. Downloads paused by the
     * window may continue. Items placed in the queue stay there until an explicit start.
     * A download paused by the user stays paused.
     * [setSchedule], [clearSchedule], and [reconcileSchedule] require scheduling to be on.
     */
    /**
     * When true, the download service stops and [setScheduledQueueFinishedListener] runs
     * after every download released by a schedule start has completed successfully.
     * Default is false. This is not a builder option. An empty queue, a single completion
     * while others remain, a failure, a pause, or the window ending by itself does not fire it.
     */
    /**
     * How many files may transfer at the same time. This is separate from the builder
     * thread count, which is how many chunks one file uses. Default is 1. Valid values are 1 through 5.
     * Changing it immediately keeps the earliest active files and cooperatively pauses the surplus,
     * or resumes files that were paused only for this limit. Items still waiting in the queue stay there.
     */
    var maxConcurrentDownloads: Int
        get() = scheduler.maxConcurrentDownloads()
        set(value) {
            ConcurrentTransferGate.requireValid(value)
            scheduler.setMaxConcurrentDownloads(value)
            manager.applyMaxConcurrentDownloads(value)
        }

    var finishAfterScheduledQueue: Boolean
        get() = scheduler.isFinishAfterScheduledQueue()
        set(value) = scheduler.setFinishAfterScheduledQueue(value)

    fun setScheduledQueueFinishedListener(listener: ScheduledQueueFinishedListener?) {
        queueFinishedListener = listener
    }

    var scheduleEnabled: Boolean
        get() = scheduler.isSchedulingEnabled()
        set(value) {
            if (scheduler.isSchedulingEnabled() == value) return
            scheduler.setSchedulingEnabled(value)
            if (value) {
                applySavedSchedule()
            } else {
                scheduler.suspendAlarms()
                manager.disarmScheduleWindow()
                if (scheduler.peek() != null) {
                    manager.releaseScheduleConstraint()
                }
            }
        }

    /**
     * Sets a one-time download schedule.
     *
     * Downloads are allowed only between startAtMillis and endAtMillis while [scheduleEnabled] is true.
     * The window does not repeat. After it ends, downloads stay paused until [clearSchedule].
     * On Android 12 and later the window can open while the app is in the background only when
     * exact alarms are allowed. [exactAlarmAccess] reports that constraint.
     */
    fun setSchedule(schedule: DownloadSchedule) {
        checkScheduleEnabled()

        scheduler.schedule(schedule)
        manager.armScheduleWindow()

        if (schedule.isActive()) {
            manager.onScheduleStart()
        } else {
            manager.onScheduleEnd()
        }
    }

    /**
     * Removes the saved window. Downloads paused by the window may continue.
     * Items that were only added to the queue stay held until an explicit start.
     */
    fun clearSchedule() {
        checkScheduleEnabled()

        scheduler.cancel()
        manager.disarmScheduleWindow()
        manager.onScheduleStart()
    }

    /** Saved window, including one that is kept while [scheduleEnabled] is false. */
    fun currentSchedule(): DownloadSchedule? = scheduler.peek()

    fun lastScheduleSignal(): ScheduleSignalRecord? = scheduler.lastSignal()

    fun exactAlarmAccess(): ExactAlarmAccess = scheduler.exactAlarmAccess()

    /**
     * Re-arms alarms from the saved window and applies it to downloads already on disk.
     * Call this when the process starts if [scheduleEnabled] is already true.
     */
    fun reconcileSchedule() {
        checkScheduleEnabled()
        applySavedSchedule()
    }

    private fun checkScheduleEnabled() {
        check(scheduleEnabled) {
            "Scheduling is disabled. Set scheduleEnabled = true before changing the schedule."
        }
    }

    private fun applySavedSchedule() {
        scheduler.restoreAfterBoot()
        manager.armScheduleWindow()
        val schedule = scheduler.current() ?: return
        if (schedule.isActive()) {
            manager.onScheduleStart()
        } else {
            manager.onScheduleEnd()
        }
    }

    private suspend fun isInternetAvailable(): Boolean = withContext(Dispatchers.IO) {
        try {
            val socket = Socket()
            socket.connect(InetSocketAddress("8.8.8.8", 53), 3000)
            socket.close()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat
                .from(context)
                .areNotificationsEnabled()
        }
    }

    class Builder(private val context: Context) {
        private var threadCount: Int = 4
        private var showFormatter: Boolean = false
        private var autoThreading: Boolean = false
        private var scheduleOverride: Boolean? = null
        private var retryPolicy: RetryPolicy = RetryPolicy()

        fun setAutoThreading(enabled: Boolean) = apply {
            autoThreading = enabled
        }

        fun setShowFormatter(enabled: Boolean) = apply {
            showFormatter = enabled
        }

        fun setThread(count: Int) = apply {
            threadCount = count
        }

        /**
         * Optional initial value for [TurboDownloader.scheduleEnabled].
         * Leave this unset to keep whatever was saved last time, and change it later on the instance.
         */
        fun enableSchedule(enabled: Boolean = true) = apply { scheduleOverride = enabled }

        /**
         * Automatic retry settings (since 1.6.0). Default: [RetryPolicy] with 5 attempts and an
         * exponential backoff of about 2s, 4s, 8s, 16s (max 60s, ±20% jitter). Every retry
         * resumes from the bytes already saved. Use [RetryPolicy.NONE] to disable retries.
         * The download manager is shared by the whole process, so the last built instance wins.
         */
        fun setRetryPolicy(policy: RetryPolicy) = apply { retryPolicy = policy }

        fun build(): TurboDownloader {
            if (threadCount <= 0)
                throw IllegalArgumentException("Thread count must be greater than 0")

            if (threadCount > 16)
                throw IllegalArgumentException("Thread count cannot exceed 16")

            val downloader = TurboDownloader(
                context = context.applicationContext,
                threadCount = threadCount,
                showFormatter = showFormatter,
                autoThreading = autoThreading,
                retryPolicy = retryPolicy
            )
            scheduleOverride?.let { downloader.scheduleEnabled = it }
            return downloader
        }
    }
}