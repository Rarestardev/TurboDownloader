package com.rarestardev.turbodownloader.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import com.rarestardev.turbodownloader.api.ChunkDownloadApi
import com.rarestardev.turbodownloader.listener.DownloadNotificationListener
import com.rarestardev.turbodownloader.listener.NetworkConnectionListener
import com.rarestardev.turbodownloader.listener.ScheduledQueueFinishedListener
import com.rarestardev.turbodownloader.model.BatchDownloadItem
import com.rarestardev.turbodownloader.model.BatchDownloadResult
import com.rarestardev.turbodownloader.model.BatchItemResult
import com.rarestardev.turbodownloader.model.BatchRejectReason
import com.rarestardev.turbodownloader.model.DownloadRequest
import com.rarestardev.turbodownloader.model.DownloadSchedule
import com.rarestardev.turbodownloader.model.ScheduleSignalRecord
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.utils.DestinationSubfolder
import com.rarestardev.turbodownloader.utils.FormatUtils
import com.rarestardev.turbodownloader.utils.NetworkMonitor
import com.rarestardev.turbodownloader.utils.TurboConstants
import com.rarestardev.turbodownloader.utils.OemBackgroundRestrictions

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
    private val networkMonitor by lazy { NetworkMonitor(context) }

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

    /**
     * Starts a download now (or holds it as QUEUED when a schedule window is closed).
     *
     * Before enqueueing it checks the default network with `ConnectivityManager` (see
     * [isNetworkAvailable]); there is no ping to an outside host any more. When no usable
     * network exists it waits for one with a `NetworkCallback`, up to 4 × 5 s:
     * - [NetworkConnectionListener.onRetry] is called before every wait,
     * - the download is enqueued the moment a network appears
     *   ([NetworkConnectionListener.onInternetAvailable]),
     * - after the last wait [NetworkConnectionListener.onInternetFailed] is called, an error is
     *   logged and **null** is returned: nothing was saved, so the caller must show the reason.
     *
     * A connected network that Android could not validate (captive-portal check blocked, as on
     * some Iranian ISPs) counts as connected; the transfer itself retries real failures.
     *
     * @param destinationSubfolder optional folder inside the public `Download` folder (since
     * 1.8.0), for example `"روناک فیلم/Silo"` → `Download/روناک فیلم/Silo/<fileName>`. Null or
     * blank keeps the 1.7.0 behavior (the `Download` root). The value is always relative to
     * `Download`: `\` becomes `/`, every segment is trimmed, empty segments are dropped and
     * characters not allowed in folder names are replaced with `_`; Persian and other Unicode
     * names are kept. An absolute path or a `..` segment is rejected and logged, and the file
     * is saved in the `Download` root. The folder is stored with the download, so a queued,
     * paused or failed download resumed later (even after the process was killed or the device
     * restarted) still finishes in it. No extra storage permission is needed.
     * @return the new download id, or null when no network appeared in time.
     */
    suspend fun startDownload(
        url: String,
        fileName: String? = null,
        destinationSubfolder: String? = null
    ): DownloadId? {
        val ext = extractExtension(url)
        val finalName = fileName ?: "file_${System.currentTimeMillis()}.$ext"

        if (awaitNetworkForStart()) {
            val request = DownloadRequest(
                uri = url,
                fileName = finalName,
                threadCount = threadCount,
                autoThreading = autoThreading,
                destinationSubfolder = cleanSubfolder(destinationSubfolder, finalName)
            )
            return manager.enqueue(request)
        }
        Log.e(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Download not started: no network after $NETWORK_WAIT_ATTEMPTS checks: $url"
        )
        return null
    }

    /** 1.7.0 signature, kept for binary compatibility. */
    @Deprecated("Kept for binary compatibility with 1.7.0", level = DeprecationLevel.HIDDEN)
    suspend fun startDownload(
        url: String,
        fileName: String? = null
    ): DownloadId? = startDownload(url, fileName, null)

    /**
     * Starts several downloads at once, for example every episode of a season (since 1.7.0).
     *
     * Every link becomes its own download with its own [DownloadId], progress, pause, resume,
     * retries and notification, exactly as if [startDownload] had been called for it. The
     * differences are:
     * - the network wait of [startDownload] (with the same [NetworkConnectionListener] calls)
     *   happens **once** for the whole batch, not once per link;
     * - links are saved and admitted in list order. At most [maxConcurrentDownloads] files
     *   transfer at the same time; the others wait (published as paused, waiting for a slot)
     *   and start in list order as slots free up. Raise [maxConcurrentDownloads] (1 to 5)
     *   to download several episodes in parallel;
     * - while a schedule window is closed they are held as QUEUED and start when it opens,
     *   like a single [startDownload];
     * - each link is checked first. Blank, malformed (not absolute `http`/`https`) and
     *   repeated URLs are skipped with a [BatchRejectReason]; the valid links still start.
     *   A link that is well-formed but fails later (404, unreachable host) fails on its own
     *   as a normal download and never blocks the others.
     *
     * File names: [BatchDownloadItem.fileName] when given, else the last path segment of the
     * URL (`.../S01E03.mkv` → `S01E03.mkv`), else `file_<time>_<position>.<ext>`. Names that
     * repeat inside the batch (in the same destination folder) get `_2`, `_3`, … so two links
     * never write to the same file.
     *
     * An empty list returns an empty result without waiting for a network. When no network
     * appears in time, nothing is saved and every valid link is rejected with
     * [BatchRejectReason.NO_NETWORK].
     *
     * Destination: each file goes to its [BatchDownloadItem.destinationSubfolder] inside the
     * public `Download` folder, or to the `Download` root when it has none (since 1.8.0).
     *
     * @return one [BatchItemResult] per input item, in input order.
     */
    suspend fun startDownloads(items: List<BatchDownloadItem>): BatchDownloadResult {
        val plan = BatchRequestPlanner.plan(items, ::batchFallbackName)
        val valid = plan.filterIsInstance<BatchRequestPlanner.Planned.Valid>()
        if (valid.isEmpty()) return batchResult(plan, emptyMap())

        if (!awaitNetworkForStart()) {
            Log.e(
                TurboConstants.TURBO_DOWNLOADER_LOG,
                "Batch not started: no network after $NETWORK_WAIT_ATTEMPTS checks (${valid.size} link(s))"
            )
            return BatchDownloadResult(plan.map { planned ->
                BatchItemResult.Rejected(
                    planned.index,
                    planned.url,
                    (planned as? BatchRequestPlanner.Planned.Invalid)?.reason
                        ?: BatchRejectReason.NO_NETWORK
                )
            })
        }

        val ids = manager.enqueueAll(valid.map { it.toRequest() })
        return batchResult(plan, valid.map { it.index }.zip(ids).toMap())
    }

    /** Same as [startDownloads] for plain URLs; every file name comes from its URL. */
    @JvmName("startDownloadsFromUrls")
    suspend fun startDownloads(urls: List<String>): BatchDownloadResult =
        startDownloads(urls.map { BatchDownloadItem(it) })

    /**
     * [startDownloads] with one folder for the whole batch (since 1.8.0), for example every
     * episode of a season into `"روناک فیلم/Silo"`.
     *
     * @param destinationSubfolder folder inside the public `Download` folder used for every item
     * whose own [BatchDownloadItem.destinationSubfolder] is null or blank; an item's own folder
     * wins. Null keeps the per-item folders (or the `Download` root). Cleaned like the
     * parameter of [startDownload].
     */
    suspend fun startDownloads(
        items: List<BatchDownloadItem>,
        destinationSubfolder: String?
    ): BatchDownloadResult = startDownloads(withBatchSubfolder(items, destinationSubfolder))

    /** [startDownloads] for plain URLs, all saved in [destinationSubfolder] (since 1.8.0). */
    @JvmName("startDownloadsFromUrls")
    suspend fun startDownloads(
        urls: List<String>,
        destinationSubfolder: String?
    ): BatchDownloadResult =
        startDownloads(urls.map { BatchDownloadItem(it, null, destinationSubfolder) })

    /**
     * Batch form of [addToQueues] (since 1.7.0): saves every link in the queue and starts
     * none of them. They stay held exactly like [addToQueues] items until [resume] is called
     * for each id or an enabled schedule reaches its start time; then they run in list order
     * within [maxConcurrentDownloads].
     *
     * No network wait is made (as with [addToQueues]). Links are validated and named like
     * [startDownloads]; a row that cannot be saved is reported as
     * [BatchRejectReason.STORAGE_ERROR] while the others are still saved.
     *
     * Each item keeps its [BatchDownloadItem.destinationSubfolder] (since 1.8.0); it is saved
     * with the row, so the file still lands there when the item is started later.
     *
     * @return one [BatchItemResult] per input item, in input order.
     */
    suspend fun addAllToQueues(items: List<BatchDownloadItem>): BatchDownloadResult {
        val plan = BatchRequestPlanner.plan(items, ::batchFallbackName)
        val valid = plan.filterIsInstance<BatchRequestPlanner.Planned.Valid>()
        if (valid.isEmpty()) return batchResult(plan, emptyMap())

        val ids = manager.addAllToQueue(valid.map { it.toRequest() })
        val saved = HashMap<Int, DownloadId>()
        valid.forEachIndexed { position, planned -> ids[position]?.let { saved[planned.index] = it } }
        return batchResult(plan, saved, missingReason = BatchRejectReason.STORAGE_ERROR)
    }

    /** Same as [addAllToQueues] for plain URLs; every file name comes from its URL. */
    @JvmName("addAllToQueuesFromUrls")
    suspend fun addAllToQueues(urls: List<String>): BatchDownloadResult =
        addAllToQueues(urls.map { BatchDownloadItem(it) })

    /**
     * [addAllToQueues] with one folder for the whole batch (since 1.8.0). Same rules as
     * [startDownloads] with `destinationSubfolder`: an item's own folder wins.
     */
    suspend fun addAllToQueues(
        items: List<BatchDownloadItem>,
        destinationSubfolder: String?
    ): BatchDownloadResult = addAllToQueues(withBatchSubfolder(items, destinationSubfolder))

    /** [addAllToQueues] for plain URLs, all saved in [destinationSubfolder] (since 1.8.0). */
    @JvmName("addAllToQueuesFromUrls")
    suspend fun addAllToQueues(
        urls: List<String>,
        destinationSubfolder: String?
    ): BatchDownloadResult =
        addAllToQueues(urls.map { BatchDownloadItem(it, null, destinationSubfolder) })

    private fun withBatchSubfolder(
        items: List<BatchDownloadItem>,
        destinationSubfolder: String?
    ): List<BatchDownloadItem> = items.map { item ->
        if (item.destinationSubfolder.isNullOrBlank()) {
            item.copy(destinationSubfolder = destinationSubfolder)
        } else {
            item
        }
    }

    /**
     * Cleans [raw] with [DestinationSubfolder] and logs when it was changed or rejected.
     * @return the value stored with the download; null means the `Download` root.
     */
    private fun cleanSubfolder(raw: String?, fileName: String): String? {
        val normalized = DestinationSubfolder.normalize(raw)
        logSubfolderNote(normalized.note, normalized.value, fileName)
        return normalized.value
    }

    private fun logSubfolderNote(note: String?, value: String?, fileName: String) {
        if (note == null) return
        Log.w(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Destination subfolder of $fileName: $note; " +
                (value?.let { "saving in Download/$it" } ?: "saving in the Download root")
        )
    }

    /**
     * Network wait shared by [startDownload] and [startDownloads]: up to
     * [NETWORK_WAIT_ATTEMPTS] checks, reporting to [NetworkConnectionListener].
     */
    private suspend fun awaitNetworkForStart(): Boolean {
        val available = networkMonitor.waitUntilAvailable(
            NETWORK_WAIT_ATTEMPTS,
            NETWORK_WAIT_STEP_MILLIS
        ) { attempt, max, step ->
            Log.w(
                TurboConstants.TURBO_DOWNLOADER_LOG,
                "No network (attempt $attempt/$max)"
            )
            connectionListener?.onRetry(attempt, max, step)
        }
        if (available) {
            connectionListener?.onInternetAvailable()
        } else {
            connectionListener?.onInternetFailed()
        }
        return available
    }

    private fun BatchRequestPlanner.Planned.Valid.toRequest(): DownloadRequest {
        logSubfolderNote(subfolderNote, destinationSubfolder, fileName)
        return DownloadRequest(
            uri = url,
            fileName = fileName,
            threadCount = threadCount,
            autoThreading = autoThreading,
            destinationSubfolder = destinationSubfolder
        )
    }

    private fun batchFallbackName(index: Int, extension: String): String {
        val base = "file_${System.currentTimeMillis()}_${index + 1}"
        return if (extension.isEmpty()) base else "$base.$extension"
    }

    private fun batchResult(
        plan: List<BatchRequestPlanner.Planned>,
        ids: Map<Int, DownloadId>,
        missingReason: BatchRejectReason = BatchRejectReason.STORAGE_ERROR
    ) = BatchDownloadResult(plan.map { planned ->
        when (planned) {
            is BatchRequestPlanner.Planned.Invalid ->
                BatchItemResult.Rejected(planned.index, planned.url, planned.reason)

            is BatchRequestPlanner.Planned.Valid -> ids[planned.index]?.let { id ->
                BatchItemResult.Accepted(planned.index, planned.url, id, planned.fileName)
            } ?: BatchItemResult.Rejected(planned.index, planned.url, missingReason)
        }
    })

    /**
     * Saves a download in the queue and does not start it.
     * It stays held while scheduling is off, while a window is already open, and across
     * [reconcileSchedule]. It starts when [resume] is called and the window allows it,
     * or when an enabled schedule reaches its start time.
     *
     * @param destinationSubfolder optional folder inside the public `Download` folder (since
     * 1.8.0), stored with the queued row; same rules as in [startDownload]. Null keeps the
     * `Download` root.
     */
    suspend fun addToQueues(
        url: String,
        fileName: String? = null,
        destinationSubfolder: String? = null
    ): DownloadId {
        val ext = extractExtension(url)
        val finalName = fileName ?: "file_${System.currentTimeMillis()}.$ext"

        val request = DownloadRequest(
            uri = url,
            fileName = finalName,
            threadCount = threadCount,
            autoThreading = autoThreading,
            destinationSubfolder = cleanSubfolder(destinationSubfolder, finalName)
        )

        val downloadId = manager.addToQueue(request)

        return downloadId
    }

    /** 1.7.0 signature, kept for binary compatibility. */
    @Deprecated("Kept for binary compatibility with 1.7.0", level = DeprecationLevel.HIDDEN)
    suspend fun addToQueues(
        url: String,
        fileName: String? = null
    ): DownloadId = addToQueues(url, fileName, null)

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
     * The window does not repeat. After a normal end (the end alarm fires), downloads stay paused
     * until [clearSchedule]. If the process comes back after the window has already ended
     * (device off, force-stop, missed alarm), the saved window is cleared, scheduling stays
     * enabled, and those transfers are not started.
     *
     * A scheduled start waits for a network the same way [startDownload] does. Downloads
     * interrupted mid-window by process death are paused with [com.rarestardev.turbodownloader.state.PauseReason.SCHEDULE]
     * and resume when the window is applied again.
     *
     * On Android 12 and later the window opens on time in the background only when exact
     * alarms are allowed. [exactAlarmAccess] reports that constraint and the settings intent
     * that requests it. Without the permission the library falls back to inexact
     * `setAndAllowWhileIdle` alarms, and if Android refuses to start the foreground service
     * a notification is posted so the user can start the run by tapping it.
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
     * Call this when the process starts if [scheduleEnabled] is already true, and when
     * the host returns to the foreground (so a scheduled start that Android blocked in
     * the background can run).
     *
     * If the window is already open, work starts immediately (after a network wait).
     * If the window has already ended, it is cleared and nothing is started.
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
        scheduler.restoreNow()
        val schedule = scheduler.current()
        if (schedule == null) {
            manager.disarmScheduleWindow()
            return
        }
        manager.armScheduleWindow()
        if (schedule.isActive()) {
            manager.onScheduleStart()
        } else {
            manager.onScheduleEnd()
        }
    }

    /**
     * True when the default network has `NET_CAPABILITY_INTERNET` (and is not suspended).
     * `NET_CAPABILITY_VALIDATED` is not required, see [startDownload]. Reads
     * `ConnectivityManager` only, no network I/O, so it is cheap and safe on the main thread.
     */
    fun isNetworkAvailable(): Boolean = networkMonitor.isNetworkAvailable()

    /**
     * True when the host may post notifications. On Android 13 (API 33) and later
     * this is [android.Manifest.permission.POST_NOTIFICATIONS]; the library cannot
     * request it, so the host should ask before a scheduled run if it wants the
     * status-bar progress, the blocked-start notification, and the timeout notice.
     */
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

    /**
     * True when the host is on the system battery-optimization exemption list
     * (API 23+). See [OemBackgroundRestrictions].
     */
    fun isIgnoringBatteryOptimizations(): Boolean =
        OemBackgroundRestrictions.isIgnoringBatteryOptimizations(context)

    /**
     * Opens the host app's system settings page (Autostart, battery, notifications).
     * No special permission is required.
     */
    fun appDetailsSettingsIntent(): Intent =
        OemBackgroundRestrictions.appDetailsSettingsIntent(context)

    /**
     * Opens the system list of battery-optimized apps (API 23+).
     * No special permission is required.
     */
    fun batteryOptimizationListIntent(): Intent =
        OemBackgroundRestrictions.batteryOptimizationListIntent()

    internal companion object {
        /** Network checks made by [startDownload] and a scheduled start before giving up. */
        const val NETWORK_WAIT_ATTEMPTS = 5

        /** Longest wait for a network between two checks of [startDownload] or a scheduled start. */
        const val NETWORK_WAIT_STEP_MILLIS = 5_000L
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