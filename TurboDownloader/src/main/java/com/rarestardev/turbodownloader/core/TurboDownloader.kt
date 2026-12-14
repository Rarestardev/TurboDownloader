package com.rarestardev.turbodownloader.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rarestardev.turbodownloader.api.ChunkDownloadApi
import com.rarestardev.turbodownloader.listener.DownloadNotificationListener
import com.rarestardev.turbodownloader.listener.DownloadStateListener
import com.rarestardev.turbodownloader.listener.NotificationClickListener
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
import com.rarestardev.turbodownloader.state.DownloadState
import com.rarestardev.turbodownloader.utils.DestinationSubfolder
import com.rarestardev.turbodownloader.utils.FormatUtils
import com.rarestardev.turbodownloader.utils.NetworkMonitor
import com.rarestardev.turbodownloader.utils.TurboConstants
import com.rarestardev.turbodownloader.utils.OemBackgroundRestrictions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.future.future
import kotlinx.coroutines.launch
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

/**
 * Public entry point of the library: a resumable, multi-threaded download manager.
 *
 * Create it with [Builder]:
 *
 * ```kotlin
 * val downloader = TurboDownloader.Builder(context)
 *     .setThread(8)
 *     .build()
 *
 * lifecycleScope.launch {
 *     val id = downloader.startDownload("https://example.com/video.mp4", "video.mp4")
 * }
 * ```
 *
 * Every instance shares one process-wide download manager, database and foreground service,
 * so several instances see the same downloads. Files are saved in the public `Download`
 * folder (optionally in a `destinationSubfolder`): through MediaStore on Android 10 and later,
 * and with the `WRITE_EXTERNAL_STORAGE` permission, which the host app must request, below
 * Android 10. Observe progress with [downloadState].
 *
 * ## Java
 *
 * Every suspend function has a `CompletableFuture` twin ending in `Async` (for example
 * [startDownloadAsync]), [addDownloadStateListener] replaces the [downloadState] flow, the
 * `String` overloads of [pause], [resume] and [removeDownloadFile] take the id string returned
 * by the async methods, and [setNotificationClickListener] replaces
 * [setNotificationListener]:
 *
 * ```java
 * TurboDownloader downloader = new TurboDownloader.Builder(context).setThread(8).build();
 * downloader.addDownloadStateListener(states -> render(states));
 * downloader.startDownloadAsync("https://example.com/video.mp4", "video.mp4")
 *     .thenAccept(id -> Log.d("App", "started " + id));
 * ```
 */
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
    @Suppress("DEPRECATION")
    private val torrentManager = TorrentManager(context)
    private val networkMonitor by lazy { NetworkMonitor(context) }

    private val scheduler by lazy {
        DownloadScheduler(context)
    }

    /**
     * Has no effect: this class does not download torrents.
     *
     * Setting it to true only marks the placeholder [TorrentManager] as initialized. Since 1.9.0
     * torrents (magnet links and `.torrent` files) are downloaded by
     * `com.rarestardev.turbodownloader.torrent.TurboTorrent` in the optional
     * `turbodownloader-torrent` module. The property stays for binary compatibility and will be
     * removed in the next major version.
     */
    @Deprecated(
        message = "This flag has no effect. Use TurboTorrent from the turbodownloader-torrent " +
            "module (since 1.9.0). It will be removed in the next major version."
    )
    var enableTorrent: Boolean = false
        set(value) {
            field = value
            @Suppress("DEPRECATION")
            if (value && !torrentManager.isInitialized) {
                torrentManager.initTorrentDownload()
            }
        }

    /**
     * Internal getter for TorrentManager used for unit testing.
     */
    @Suppress("DEPRECATION")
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
     * @param fileName name of the saved file. When null or blank the library chooses one since
     * 1.9.0 (before, it was `file_<time>.<ext>`): the `filename*` / `filename` of the
     * `Content-Disposition` header of the HEAD response, else the last path segment of the URL
     * (percent-decoded, without query and fragment), cleaned of `\ / : * ? " < > |` and control
     * characters and limited to 200 characters; an extension from `Content-Type` is added when
     * the name has none, and `file_<time>` is the last resort. A name that already exists in
     * the destination folder is handled as for a name you pass yourself (`name (1).ext` on
     * Android 10+). The name is known once the HEAD request has answered, a moment after this
     * call returns; read it from the download list. A name you pass is used exactly as given.
     * @return the new download id, or null when no network appeared in time.
     */
    suspend fun startDownload(
        url: String,
        fileName: String? = null,
        destinationSubfolder: String? = null
    ): DownloadId? {
        val givenName = fileName?.takeIf { it.isNotBlank() }
        val finalName = givenName ?: UNNAMED_PLACEHOLDER

        if (awaitNetworkForStart()) {
            val request = DownloadRequest(
                uri = url,
                fileName = finalName,
                threadCount = threadCount,
                autoThreading = autoThreading,
                destinationSubfolder = cleanSubfolder(destinationSubfolder, givenName ?: url)
            )
            return manager.enqueue(request, nameFromServer = givenName == null)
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
     * @param fileName name of the saved file; when null or blank it is chosen like in
     * [startDownload] (since 1.9.0).
     */
    suspend fun addToQueues(
        url: String,
        fileName: String? = null,
        destinationSubfolder: String? = null
    ): DownloadId {
        val givenName = fileName?.takeIf { it.isNotBlank() }
        val finalName = givenName ?: UNNAMED_PLACEHOLDER

        val request = DownloadRequest(
            uri = url,
            fileName = finalName,
            threadCount = threadCount,
            autoThreading = autoThreading,
            destinationSubfolder = cleanSubfolder(destinationSubfolder, givenName ?: url)
        )

        val downloadId = manager.addToQueue(request, nameFromServer = givenName == null)

        return downloadId
    }

    /** 1.7.0 signature, kept for binary compatibility. */
    @Deprecated("Kept for binary compatibility with 1.7.0", level = DeprecationLevel.HIDDEN)
    suspend fun addToQueues(
        url: String,
        fileName: String? = null
    ): DownloadId = addToQueues(url, fileName, null)

    /**
     * Pauses [id] and stops its transfer. The saved bytes are kept and [resume] continues from
     * them. A download paused this way is not resumed automatically by
     * the schedule window or the concurrency limit.
     */
    fun pause(id: DownloadId) = manager.pause(id)

    /**
     * Starts or continues [id] from PAUSED, QUEUED or FAILED. Since 1.6.0 a FAILED download
     * keeps its partial data, so this continues from the saved bytes (HTTP `Range`) instead of
     * downloading again from zero.
     */
    fun resume(id: DownloadId) = manager.resume(id)

    /**
     * Removes the record of the COMPLETED download [id]; other states are ignored (use [cancel]).
     *
     * @param withFile true to also delete the saved file from the `Download` folder. The file is
     * deleted only while the completed state is still in [downloadState] (the process that
     * finished the download); after a process restart only the record is removed.
     */
    fun removeDownloadFile(id: DownloadId, withFile: Boolean) =
        manager.removeCompleted(id, withFile)

    /**
     * Cancels [id] in any state. The transfer is stopped and its partial data, chunk rows and
     * database record are deleted. A file already saved by a completed download is not touched.
     */
    suspend fun cancel(id: DownloadId) = manager.cancel(id)

    /**
     * Cleans up temporary data of completed and cancelled downloads. Call it when this
     * instance is no longer needed (for example in `onDestroy`). Downloads keep running in the
     * foreground service; the shared manager stays usable by other instances.
     */
    fun release() {
        // Since 1.9.0 also stops the listeners added with addDownloadStateListener.
        stateListeners.values.forEach { it.cancel() }
        stateListeners.clear()
        manager.release()
    }

    /**
     * Live state of every known download, keyed by [DownloadId]. Collect it to update the UI.
     * The map is empty until a download is started or restored. From Java use
     * [addDownloadStateListener] or [getDownloadStates].
     */
    fun downloadState() = manager.state

    // ---- Java interop (since 1.9.0) -------------------------------------------------------

    /** Runs the `CompletableFuture` wrappers; one per instance, never cancelled. */
    private val javaScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateListeners = ConcurrentHashMap<DownloadStateListener, Job>()

    /**
     * [pause] for the id string returned by [startDownloadAsync] and the other Java methods
     * (since 1.9.0). An unknown id is ignored.
     */
    fun pause(id: String) = manager.pause(DownloadId(id))

    /** [resume] for an id string (since 1.9.0). An unknown id is ignored. */
    fun resume(id: String) = manager.resume(DownloadId(id))

    /** [removeDownloadFile] for an id string (since 1.9.0); same rules. */
    fun removeDownloadFile(id: String, withFile: Boolean) =
        manager.removeCompleted(DownloadId(id), withFile)

    /**
     * Snapshot of [downloadState] keyed by the id string (since 1.9.0), in the same order.
     * Read `DownloadState.status` and `DownloadState.idValue` on each value.
     */
    fun getDownloadStates(): Map<String, DownloadState> =
        manager.state.value.mapKeys { it.key.value }

    /**
     * Calls [listener] on the main thread right away with [getDownloadStates], then on every
     * change (since 1.9.0). The listener alternative to the [downloadState] flow.
     */
    fun addDownloadStateListener(listener: DownloadStateListener) =
        addDownloadStateListener(listener, ContextCompat.getMainExecutor(context))

    /**
     * Like [addDownloadStateListener] but calls [listener] on [executor] (since 1.9.0), for
     * example a background executor or `Runnable::run` for the collecting thread. Adding the
     * same listener again replaces the earlier registration. Stopped by
     * [removeDownloadStateListener] or [release].
     */
    fun addDownloadStateListener(listener: DownloadStateListener, executor: Executor) {
        val job = javaScope.launch {
            manager.state.collect { states ->
                val snapshot = states.mapKeys { it.key.value }
                executor.execute { listener.onDownloadStatesChanged(snapshot) }
            }
        }
        stateListeners.put(listener, job)?.cancel()
    }

    /** Stops a listener added with [addDownloadStateListener] (since 1.9.0). */
    fun removeDownloadStateListener(listener: DownloadStateListener) {
        stateListeners.remove(listener)?.cancel()
    }

    /**
     * Java-friendly tap listener for the download notifications (since 1.9.0); pass null to
     * remove it. It is process-wide (the last one set wins) and is called in addition to the
     * listener set with [setNotificationListener].
     */
    fun setNotificationClickListener(listener: NotificationClickListener?) {
        ChunkDownloadApi.clickListener = listener
    }

    /**
     * [startDownload] as a `CompletableFuture` for Java (since 1.9.0). The future completes
     * with the id string, or null when no network appeared in time.
     */
    @JvmOverloads
    fun startDownloadAsync(
        url: String,
        fileName: String? = null,
        destinationSubfolder: String? = null
    ): CompletableFuture<String?> = javaScope.future {
        startDownload(url, fileName, destinationSubfolder)?.value
    }

    /** [addToQueues] as a `CompletableFuture` for Java (since 1.9.0); completes with the id string. */
    @JvmOverloads
    fun addToQueuesAsync(
        url: String,
        fileName: String? = null,
        destinationSubfolder: String? = null
    ): CompletableFuture<String> = javaScope.future {
        addToQueues(url, fileName, destinationSubfolder).value
    }

    /**
     * [startDownloads] as a `CompletableFuture` for Java (since 1.9.0). Read
     * `BatchDownloadResult.idValues` or `BatchItemResult.Accepted.idValue` for the ids.
     */
    @JvmOverloads
    fun startDownloadsAsync(
        items: List<BatchDownloadItem>,
        destinationSubfolder: String? = null
    ): CompletableFuture<BatchDownloadResult> = javaScope.future {
        startDownloads(items, destinationSubfolder)
    }

    /** [startDownloads] for plain URLs as a `CompletableFuture` for Java (since 1.9.0). */
    @JvmOverloads
    fun startDownloadsFromUrlsAsync(
        urls: List<String>,
        destinationSubfolder: String? = null
    ): CompletableFuture<BatchDownloadResult> = javaScope.future {
        startDownloads(urls.map { BatchDownloadItem(it, null, destinationSubfolder) })
    }

    /** [addAllToQueues] as a `CompletableFuture` for Java (since 1.9.0). */
    @JvmOverloads
    fun addAllToQueuesAsync(
        items: List<BatchDownloadItem>,
        destinationSubfolder: String? = null
    ): CompletableFuture<BatchDownloadResult> = javaScope.future {
        addAllToQueues(items, destinationSubfolder)
    }

    /** [addAllToQueues] for plain URLs as a `CompletableFuture` for Java (since 1.9.0). */
    @JvmOverloads
    fun addAllToQueuesFromUrlsAsync(
        urls: List<String>,
        destinationSubfolder: String? = null
    ): CompletableFuture<BatchDownloadResult> = javaScope.future {
        addAllToQueues(urls.map { BatchDownloadItem(it, null, destinationSubfolder) })
    }

    /**
     * [cancel] for an id string as a `CompletableFuture` for Java (since 1.9.0). The future
     * completes (with null) once the transfer was stopped and its data deleted.
     */
    fun cancelAsync(id: String): CompletableFuture<Void?> = javaScope.future {
        cancel(DownloadId(id))
        null
    }

    /** Emits every stored download record whenever the database changes. */
    fun getAllDownloads() = manager.allDownloads()

    /** Emits the stored records whose status is QUEUED whenever the database changes. */
    fun queuedListDownload() = manager.allQueuedList()

    /**
     * Formats a speed in bytes per second, for example `2.3 MB/s`, when the builder enabled
     * [Builder.setShowFormatter]; otherwise returns the raw number.
     */
    fun formatSpeed(speed: Long): String {
        return if (showFormatter) {
            FormatUtils.formatSpeed(speed)
        } else {
            speed.toString()
        }
    }

    /**
     * Formats a remaining time in seconds, for example `3m 20s`, when the builder enabled
     * [Builder.setShowFormatter]; otherwise returns the raw number.
     */
    fun formatEta(eta: Long): String {
        return if (showFormatter) {
            FormatUtils.formatEta(eta)
        } else {
            eta.toString()
        }
    }

    /**
     * Receives taps on the download notifications. The listener is process-wide: the last one
     * set by any instance wins.
     */
    fun setNotificationListener(listener: DownloadNotificationListener) {
        this.notificationListener = listener
        ChunkDownloadApi.setNotificationListener(listener)
    }

    /** Receives the network-wait callbacks of [startDownload] and [startDownloads]. */
    fun setNetworkConnectionListener(listener: NetworkConnectionListener) {
        this.connectionListener = listener
    }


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

    /**
     * When true, the download service stops and [setScheduledQueueFinishedListener] runs
     * after every download released by a schedule start has completed successfully.
     * Default is false. This is not a builder option. An empty queue, a single completion
     * while others remain, a failure, a pause, or the window ending by itself does not fire it.
     */
    var finishAfterScheduledQueue: Boolean
        get() = scheduler.isFinishAfterScheduledQueue()
        set(value) = scheduler.setFinishAfterScheduledQueue(value)

    /**
     * Called when every download released by a schedule start has completed and
     * [finishAfterScheduledQueue] is true. Pass null to remove the listener.
     */
    fun setScheduledQueueFinishedListener(listener: ScheduledQueueFinishedListener?) {
        queueFinishedListener = listener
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

    /** The last schedule alarm (start or end) that was delivered, or null when none was. */
    fun lastScheduleSignal(): ScheduleSignalRecord? = scheduler.lastSignal()

    /**
     * Whether exact alarms are allowed (needed on Android 12+ for the schedule window to open on
     * time in the background) and the settings intent that requests them.
     */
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

        /** Stands in for the file name until the HEAD response names the download (see `FileNameResolver`). */
        const val UNNAMED_PLACEHOLDER = "download"

        /** Longest wait for a network between two checks of [startDownload] or a scheduled start. */
        const val NETWORK_WAIT_STEP_MILLIS = 5_000L
    }

    /**
     * Configures and creates a [TurboDownloader].
     *
     * @param context any context; the application context is kept.
     */
    class Builder(private val context: Context) {
        private var threadCount: Int = 4
        private var showFormatter: Boolean = false
        private var autoThreading: Boolean = false
        private var scheduleOverride: Boolean? = null
        private var retryPolicy: RetryPolicy = RetryPolicy()

        /**
         * When true, the chunk count of each file is picked from its size (1 chunk below 50 MB, up
         * to 16 for files of 2 GB or more) instead of [setThread]. Default: false.
         */
        fun setAutoThreading(enabled: Boolean) = apply {
            autoThreading = enabled
        }

        /**
         * When true, [formatSpeed] and [formatEta] return readable text (`2.3 MB/s`, `3m 20s`)
         * instead of raw numbers. Default: false.
         */
        fun setShowFormatter(enabled: Boolean) = apply {
            showFormatter = enabled
        }

        /**
         * Number of byte-range chunks downloaded in parallel for one file, from 1 to 16.
         * Default: 4. Use 1 for servers that do not support HTTP range requests. This is separate
         * from [maxConcurrentDownloads], which limits how many files transfer at once.
         */
        fun setThread(count: Int) = apply {
            threadCount = count
        }

        /**
         * Optional initial value for [TurboDownloader.scheduleEnabled].
         * Leave this unset to keep whatever was saved last time, and change it later on the instance.
         */
        @JvmOverloads
        fun enableSchedule(enabled: Boolean = true) = apply { scheduleOverride = enabled }

        /**
         * Automatic retry settings (since 1.6.0). Default: [RetryPolicy] with 5 attempts and an
         * exponential backoff of about 2s, 4s, 8s, 16s (max 60s, ±20% jitter). Every retry
         * resumes from the bytes already saved. Use [RetryPolicy.NONE] to disable retries.
         * The download manager is shared by the whole process, so the last built instance wins.
         */
        fun setRetryPolicy(policy: RetryPolicy) = apply { retryPolicy = policy }

        /**
         * Creates the downloader.
         *
         * @throws IllegalArgumentException when the thread count is not between 1 and 16.
         */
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