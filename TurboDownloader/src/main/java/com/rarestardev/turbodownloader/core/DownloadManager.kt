package com.rarestardev.turbodownloader.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.rarestardev.turbodownloader.engine.ChunkDownloader
import com.rarestardev.turbodownloader.engine.NonRetryableDownloadException
import com.rarestardev.turbodownloader.engine.RemoteFileInfo
import com.rarestardev.turbodownloader.engine.RemoteHead
import com.rarestardev.turbodownloader.engine.RemoteInfoPolicy
import com.rarestardev.turbodownloader.model.DownloadProgress
import com.rarestardev.turbodownloader.model.DownloadRequest
import com.rarestardev.turbodownloader.model.ScheduleSignal
import com.rarestardev.turbodownloader.service.DownloadService
import com.rarestardev.turbodownloader.state.DownloadId
import com.rarestardev.turbodownloader.state.DownloadState
import com.rarestardev.turbodownloader.state.DownloadStatus
import com.rarestardev.turbodownloader.state.PauseReason
import com.rarestardev.turbodownloader.storage.DownloadDao
import com.rarestardev.turbodownloader.storage.DownloadEntity
import com.rarestardev.turbodownloader.storage.DownloadScheduleStorage
import com.rarestardev.turbodownloader.utils.DownloadTempFiles
import com.rarestardev.turbodownloader.utils.FileNameResolver
import com.rarestardev.turbodownloader.utils.NetworkMonitor
import com.rarestardev.turbodownloader.utils.SpeedCalculator
import com.rarestardev.turbodownloader.utils.TurboConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Coordinates the download queue, transfers, pause/resume/cancel, retries, the schedule window
 * and the published states. One instance is shared by the whole process (see
 * [com.rarestardev.turbodownloader.api.ChunkDownloadApi.get]).
 *
 * This is a library internal. It is public only for compatibility with earlier releases; apps
 * should use [TurboDownloader] instead, and the constructor should never be called directly.
 */
class DownloadManager(
    private val dao: DownloadDao,
    private val scope: CoroutineScope,
    private val context: Context
) {
    private val downloader = ChunkDownloader(dao, context)
    private val networkMonitor by lazy { NetworkMonitor(context) }
    private val _state = MutableStateFlow<Map<DownloadId, DownloadState>>(emptyMap())
    /** Live state of every known download, keyed by id. */
    val state = _state.asStateFlow()
    private val jobs = mutableMapOf<String, Job>()

    private val scheduleStorage = DownloadScheduleStorage(
        context.applicationContext
    )
    private val transfers = ConcurrentTransferGate(scheduleStorage.maxConcurrentDownloads())

    private val manualPausedIds = mutableSetOf<DownloadId>()
    private val schedulePausedIds = mutableSetOf<DownloadId>()

    private val schedulerLock = Any()
    private val cohortLock = Any()
    private var scheduledCohort = emptySet<String>()
    private var cohortNotified = false

    internal var onScheduledQueueFinished: (() -> Unit)? = null

    /**
     * Automatic retry/backoff settings used by every transfer (since 1.6.0).
     * Set through `TurboDownloader.Builder.setRetryPolicy`. The manager is a process-wide
     * singleton, so the last value set wins. Retries always resume from the saved chunks.
     */
    @Volatile
    var retryPolicy: RetryPolicy = RetryPolicy()

    internal fun activeTransferIds(): List<String> = transfers.activeIds()

    internal fun applyMaxConcurrentDownloads(value: Int) {
        val effect = transfers.setCap(value)
        effect.stop.forEach { raw ->
            scope.launch(Dispatchers.IO) { markConcurrencyHeld(DownloadId(raw)) }
        }
        effect.continueRunning.forEach { raw ->
            scope.launch(Dispatchers.IO) {
                dao.updateStatusAndPauseReason(
                    raw,
                    DownloadStatus.RUNNING.name,
                    PauseReason.NONE.name
                )
            }
        }
        effect.start.forEach { raw -> beginTransfer(DownloadId(raw)) }
        Log.i(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Concurrent file downloads active=${transfers.activeIds().size} cap=$value ids=${transfers.activeIds()}"
        )
    }

    private val windowWatcher = ScheduleWindowWatcher(
        scope = scope,
        clock = { System.currentTimeMillis() },
        readSchedule = { scheduleStorage.get() },
        onStart = {
            scheduleStorage.recordSignal(ScheduleSignal.START, System.currentTimeMillis())
            onScheduleStart(releaseHeldQueue = true)
        },
        onEnd = {
            scheduleStorage.recordSignal(ScheduleSignal.END, System.currentTimeMillis())
            onScheduleEnd()
        }
    )

    /**
     * Process-death recovery, started once when the manager is created (since 1.6.0).
     *
     * A row can only be RUNNING in Room while a job of this process transfers it. When the
     * process was killed (swipe from recents, OOM, crash, force-stop, or an Android 15+
     * dataSync timeout) such rows stay RUNNING although nothing downloads them. Here they
     * are moved to PAUSED and a [DownloadState.Paused] is published.
     *
     * If scheduling is enabled and a window is still open, the pause reason is
     * [PauseReason.SCHEDULE] so the next schedule-start (boot alarm, a short-delayed
     * start, or [TurboDownloader.reconcileSchedule]) resumes them. Otherwise the reason is
     * [PauseReason.MANUAL]: the host UI and the paused notification show **Resume**, and
     * they are not restarted automatically. In both cases the transfer continues from the
     * saved chunks.
     *
     * Every path that starts a transfer joins this job first, so recovery can never overwrite
     * a transfer that was started right after launch.
     */
    private val recoveryJob: Job = scope.launch(Dispatchers.IO) {
        recoverInterruptedDownloads()
    }

    /** See [recoveryJob]. */
    private suspend fun recoverInterruptedDownloads() {
        try {
            val stale = dao.getAllDownloadsOnce().filter { it.status == DownloadStatus.RUNNING }
            stale.forEach { entity ->
                val id = DownloadId(entity.id)
                val reason = InterruptedDownloadPolicy.pauseReasonForRecovery(
                    scheduleStorage.isSchedulingEnabled(),
                    scheduleStorage.get(),
                    System.currentTimeMillis()
                )
                if (reason == PauseReason.SCHEDULE) {
                    synchronized(schedulerLock) {
                        schedulePausedIds.add(id)
                    }
                }
                dao.updateStatusAndPauseReason(
                    entity.id,
                    DownloadStatus.PAUSED.name,
                    reason.name
                )
                update(
                    id,
                    DownloadState.Paused(
                        id,
                        DownloadProgress(
                            totalBytes = entity.totalBytes,
                            downloadBytes = downloadedBytes(id),
                            status = DownloadStatus.PAUSED
                        )
                    )
                )
            }
            if (stale.isNotEmpty()) {
                Log.i(
                    TurboConstants.TURBO_DOWNLOADER_LOG,
                    "Recovered ${stale.size} download(s) left RUNNING by a killed process; marked PAUSED"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TurboConstants.TURBO_DOWNLOADER_LOG, "Recovery of interrupted downloads failed: ${e.message}")
        }
    }

    /** Bytes already saved for [id], summed from its Room chunk rows. */
    private suspend fun downloadedBytes(id: DownloadId): Long =
        dao.getChunks(id.value).sumOf { it.downloaded }

    private fun isPaused(id: DownloadId): Boolean =
        synchronized(schedulerLock) {
            id in manualPausedIds || id in schedulePausedIds || transfers.isStopRequested(id.value)
        }

    private fun isManuallyPaused(id: DownloadId): Boolean =
        synchronized(schedulerLock) { id in manualPausedIds }

    private fun canStartNow(): Boolean {
        return ScheduleGate.allowsDownload(
            scheduleStorage.isSchedulingEnabled(),
            scheduleStorage.get(),
            System.currentTimeMillis()
        )
    }

    internal fun armScheduleWindow() = windowWatcher.arm()

    internal fun disarmScheduleWindow() = windowWatcher.disarm()

    /**
     * Saves [request] and starts it (or holds it while a schedule window is closed).
     * Returns the new id.
     */
    fun enqueue(request: DownloadRequest): DownloadId = enqueue(request, nameFromServer = false)

    /**
     * [enqueue] that can choose the file name itself (since 1.9.0). When [nameFromServer] is true
     * [DownloadRequest.fileName] is only a placeholder: the saved name comes from the HEAD
     * response and the URL (see [FileNameResolver]).
     */
    internal fun enqueue(request: DownloadRequest, nameFromServer: Boolean): DownloadId {
        ensureServiceRunning()
        val id = DownloadId(UUID.randomUUID().toString())

        scope.launch(Dispatchers.IO) {
            // HEAD: size + ETag/Last-Modified. The validators are stored for If-Range on resume.
            // A failed HEAD no longer crashes the app: the size is looked up again when the
            // transfer starts, inside the retry loop (see RemoteInfoPolicy).
            val head = fetchRemoteHeadOrUnknown(request.uri)
            val named = if (nameFromServer) request.withServerName(head) else request
            val entity = buildQueuedEntity(id, named, head.info)

            Log.d(
                TurboConstants.TURBO_DOWNLOADER_LOG,
                "Used thread for downloads  = ThreadCount : ${entity.chunkCount} , FileSize : ${entity.totalBytes}"
            )
            dao.insertDownload(entity)

            if (!canStartNow()) {
                update(id, DownloadState.Queued(id))
                return@launch
            }

            beginTransfer(id)
        }

        Log.d(TurboConstants.TURBO_DOWNLOADER_LOG, "queued download...")
        return id
    }

    /**
     * Starts or continues [id]. Works for QUEUED, PAUSED (any reason, including downloads
     * recovered after process death) and FAILED downloads; it is also what the Resume button
     * of the paused and failed notifications calls. The transfer always continues from the
     * saved chunk rows and `.part` files using HTTP `Range` (+ `If-Range`). A COMPLETED
     * download is ignored.
     */
    fun resume(id: DownloadId) {
        scope.launch(Dispatchers.IO) {
            recoveryJob.join()

            val entity = dao.getDownload(id.value) ?: return@launch
            if (entity.status == DownloadStatus.COMPLETED) return@launch

            synchronized(schedulerLock) {
                manualPausedIds.remove(id)
                schedulePausedIds.remove(id)
            }

            if (!canStartNow()) {
                dao.updateStatusAndPauseReason(
                    id.value,
                    DownloadStatus.QUEUED.name,
                    PauseReason.NONE.name
                )

                update(id, DownloadState.Queued(id))
                return@launch
            }

            ensureServiceRunning()
            beginTransfer(id)
        }
    }

    /**
     * Pauses [id] at the user's request ([com.rarestardev.turbodownloader.state.PauseReason.MANUAL]).
     */
    fun pause(id: DownloadId) {
        synchronized(schedulerLock) {
            manualPausedIds.add(id)
            schedulePausedIds.remove(id)
            if (!transfers.isOccupying(id.value)) {
                transfers.onSlotReleased(id.value)
            }
        }

        scope.launch(Dispatchers.IO) {
            dao.updateStatusAndPauseReason(
                id.value,
                DownloadStatus.PAUSED.name,
                PauseReason.MANUAL.name
            )

            val entity = dao.getDownload(id.value) ?: return@launch

            val downloaded = dao.getChunks(id.value).sumOf {
                it.downloaded
            }

            update(
                id,
                DownloadState.Paused(
                    id,
                    DownloadProgress(
                        totalBytes = entity.totalBytes,
                        downloadBytes = downloaded,
                        status = DownloadStatus.PAUSED
                    )
                )
            )
        }
    }

    /**
     * Pauses [id] because the schedule window closed ([com.rarestardev.turbodownloader.state.PauseReason.SCHEDULE]).
     */
    fun pauseByScheduler(id: DownloadId) {
        scope.launch(Dispatchers.IO) {

            val entity = dao.getDownload(id.value) ?: return@launch

            if (entity.status != DownloadStatus.RUNNING) {
                return@launch
            }

            synchronized(schedulerLock) {
                if (id in manualPausedIds) return@launch

                schedulePausedIds.add(id)
            }

            dao.updateStatusAndPauseReason(
                id.value,
                DownloadStatus.PAUSED.name,
                PauseReason.SCHEDULE.name
            )

            val downloaded = dao.getChunks(id.value).sumOf {
                it.downloaded
            }

            update(
                id,
                DownloadState.Paused(
                    id,
                    DownloadProgress(
                        totalBytes = entity.totalBytes,
                        downloadBytes = downloaded,
                        status = DownloadStatus.PAUSED
                    )
                )
            )
        }
    }

    /** Resumes [id] after the schedule window opened, unless the user paused it. */
    fun resumeByScheduler(id: DownloadId) {
        scope.launch(Dispatchers.IO) {

            if (!canStartNow()) return@launch

            val entity = dao.getDownload(id.value) ?: return@launch

            if (entity.pauseReason != PauseReason.SCHEDULE) {
                return@launch
            }

            synchronized(schedulerLock) {
                if (id in manualPausedIds) return@launch
                schedulePausedIds.remove(id)
            }

            ensureServiceRunning()
            beginTransfer(id)
        }
    }

    private fun beginTransfer(id: DownloadId) {
        if (isManuallyPaused(id)) return
        if (!canStartNow()) return
        if (!transfers.requestSlot(id.value)) {
            scope.launch(Dispatchers.IO) { markConcurrencyHeld(id) }
            Log.i(
                TurboConstants.TURBO_DOWNLOADER_LOG,
                "Concurrent file downloads active=${transfers.activeIds().size} cap=${transfers.cap} held=$id"
            )
            return
        }
        Log.i(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Concurrent file downloads active=${transfers.activeIds().size} cap=${transfers.cap} ids=${transfers.activeIds()}"
        )
        synchronized(jobs) {
            if (jobs[id.value]?.isActive == true) return
            val job = scope.launch(Dispatchers.IO) {
                recoveryJob.join()
                if (isManuallyPaused(id)) {
                    startAdmitted(transfers.onSlotReleased(id.value))
                    return@launch
                }
                val entity = dao.getDownload(id.value) ?: run {
                    startAdmitted(transfers.onSlotReleased(id.value))
                    return@launch
                }
                dao.updateStatusAndPauseReason(
                    id.value,
                    DownloadStatus.RUNNING.name,
                    PauseReason.NONE.name
                )
                executeDownload(
                    entity.copy(
                        status = DownloadStatus.RUNNING,
                        pauseReason = PauseReason.NONE
                    )
                )
            }
            jobs[id.value] = job
        }
    }

    private fun startAdmitted(ids: List<String>, afterCurrent: String? = null) {
        val later = if (afterCurrent == null) emptyList() else ids.filter { it == afterCurrent }
        val now = if (afterCurrent == null) ids else ids.filter { it != afterCurrent }
        now.forEach { beginTransfer(DownloadId(it)) }
        if (later.isNotEmpty()) {
            jobs[afterCurrent]?.invokeOnCompletion {
                scope.launch { later.forEach { beginTransfer(DownloadId(it)) } }
            }
        }
    }

    private suspend fun markConcurrencyHeld(id: DownloadId) {
        if (isManuallyPaused(id)) return
        val entity = dao.getDownload(id.value) ?: return
        if (entity.pauseReason == PauseReason.MANUAL) return
        val downloaded = dao.getChunks(id.value).sumOf { it.downloaded }
        dao.updateStatusAndPauseReason(
            id.value,
            DownloadStatus.PAUSED.name,
            PauseReason.CONCURRENCY.name
        )
        update(
            id,
            DownloadState.Paused(
                id,
                DownloadProgress(
                    totalBytes = entity.totalBytes,
                    downloadBytes = downloaded,
                    status = DownloadStatus.PAUSED
                )
            )
        )
    }

    private suspend fun haltTransfer(id: DownloadId, totalBytes: Long, downloaded: Long) {
        val manual = isManuallyPaused(id)
        val schedule = !manual && !canStartNow()
        val concurrency = !manual && !schedule
        when {
            schedule -> persistScheduleHold(id)
            concurrency -> dao.updateStatusAndPauseReason(
                id.value,
                DownloadStatus.PAUSED.name,
                PauseReason.CONCURRENCY.name
            )
        }
        update(
            id,
            DownloadState.Paused(
                id,
                DownloadProgress(
                    totalBytes = totalBytes,
                    downloadBytes = downloaded,
                    status = DownloadStatus.PAUSED
                )
            )
        )
        val next = if (concurrency && transfers.isStopRequested(id.value)) {
            transfers.onConcurrencyStopped(id.value)
        } else {
            transfers.onSlotReleased(id.value)
        }
        startAdmitted(next, id.value)
        Log.i(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Concurrent file downloads active=${transfers.activeIds().size} cap=${transfers.cap} ids=${transfers.activeIds()}"
        )
    }

    /**
     * Called from [com.rarestardev.turbodownloader.service.DownloadService.onTimeout]
     * when Android 15+ ends the dataSync foreground-service quota. Active transfers
     * are paused and persisted immediately so a following stopSelf cannot leave
     * RUNNING rows behind. They are resumable: mid-window as [PauseReason.SCHEDULE],
     * otherwise as [PauseReason.MANUAL]. This method does not start new work.
     */
    internal fun onForegroundServiceTimeout() {
        val reason = InterruptedDownloadPolicy.pauseReasonForRecovery(
            scheduleStorage.isSchedulingEnabled(),
            scheduleStorage.get(),
            System.currentTimeMillis()
        )
        val runningIds = synchronized(jobs) {
            jobs.filterValues { it.isActive }.keys.toList()
        }
        synchronized(schedulerLock) {
            runningIds.forEach { raw ->
                val id = DownloadId(raw)
                if (id in manualPausedIds) return@forEach
                if (reason == PauseReason.SCHEDULE) {
                    schedulePausedIds.add(id)
                } else {
                    manualPausedIds.add(id)
                }
            }
        }
        runBlocking {
            withContext(Dispatchers.IO) {
                val rows = if (runningIds.isNotEmpty()) {
                    dao.getAllDownloadsOnce().filter { it.id in runningIds.toSet() }
                } else {
                    dao.getAllDownloadsOnce().filter { it.status == DownloadStatus.RUNNING }
                }
                rows.forEach { entity ->
                    if (entity.status != DownloadStatus.RUNNING) return@forEach
                    val id = DownloadId(entity.id)
                    val stored = if (id in manualPausedIds) PauseReason.MANUAL else reason
                    if (stored == PauseReason.SCHEDULE) {
                        synchronized(schedulerLock) { schedulePausedIds.add(id) }
                    }
                    dao.updateStatusAndPauseReason(
                        entity.id,
                        DownloadStatus.PAUSED.name,
                        stored.name
                    )
                    update(
                        id,
                        DownloadState.Paused(
                            id,
                            DownloadProgress(
                                totalBytes = entity.totalBytes,
                                downloadBytes = downloadedBytes(id),
                                status = DownloadStatus.PAUSED
                            )
                        )
                    )
                }
            }
        }
        Log.w(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Paused transfers after a foreground-service timeout; reason="
        )
    }

    private suspend fun waitForNetworkLikeStartDownload(): Boolean {
        return networkMonitor.waitUntilAvailable(
            TurboDownloader.NETWORK_WAIT_ATTEMPTS,
            TurboDownloader.NETWORK_WAIT_STEP_MILLIS
        ) { attempt, maxAttempts, stepMillis ->
            Log.w(
                TurboConstants.TURBO_DOWNLOADER_LOG,
                "Scheduled start: no network (attempt $attempt/$maxAttempts), waiting ${stepMillis}ms"
            )
        }
    }

    /**
     * Applies an opened schedule window.
     *
     * @param releaseHeldQueue true to also start items that were only added to the queue.
     */
    fun onScheduleStart(releaseHeldQueue: Boolean = false) =
        openWindow(forced = false, releaseHeldQueue = releaseHeldQueue)

    internal fun releaseScheduleConstraint() =
        openWindow(forced = true, releaseHeldQueue = false)

    private fun openWindow(forced: Boolean, releaseHeldQueue: Boolean) {
        if (!forced && !scheduleStorage.isSchedulingEnabled()) return
        Log.i(TurboConstants.TURBO_DOWNLOADER_LOG, "Applying schedule start")
        if (!canStartNow()) return

        scope.launch(Dispatchers.IO) {
            recoveryJob.join() // never auto-start a row that recovery is about to mark PAUSED
            if (!forced) {
                val connected = waitForNetworkLikeStartDownload()
                if (!connected) {
                    Log.e(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "Scheduled start skipped: no network after ${TurboDownloader.NETWORK_WAIT_ATTEMPTS} checks"
                    )
                    return@launch
                }
                if (!canStartNow()) {
                    Log.i(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "Scheduled start skipped: window ended while waiting for a network"
                    )
                    return@launch
                }
            }
            val downloads = dao.getAllDownloadsOnce()
            if (releaseHeldQueue) {
                val cohort = downloads.filter { entity ->
                    entity.status == DownloadStatus.QUEUED && shouldStartWhenWindowOpens(
                        entity.status,
                        entity.pauseReason,
                        isManuallyPaused(DownloadId(entity.id)),
                        releaseHeldQueue = true
                    )
                }.map { it.id }.toSet()
                if (cohort.isNotEmpty()) beginScheduledCohort(cohort)
            }

            downloads.forEach { entity ->
                val id = DownloadId(entity.id)
                if (!shouldStartWhenWindowOpens(
                        entity.status,
                        entity.pauseReason,
                        isManuallyPaused(id),
                        releaseHeldQueue
                    )
                ) {
                    return@forEach
                }

                Log.i(
                    TurboConstants.TURBO_DOWNLOADER_LOG,
                    "Window opened; starting ${entity.status} download ${entity.fileName}"
                )
                ensureServiceRunning()
                if (entity.status == DownloadStatus.PAUSED &&
                    entity.pauseReason == PauseReason.SCHEDULE
                ) {
                    resumeByScheduler(id)
                } else {
                    beginTransfer(id)
                }
            }
        }
    }

    /** Applies a closed schedule window: running downloads are paused by the scheduler. */
    fun onScheduleEnd() {
        if (!scheduleStorage.isSchedulingEnabled()) return
        Log.i(TurboConstants.TURBO_DOWNLOADER_LOG, "Applying schedule pause")
        val activeIds = synchronized(jobs) {
            jobs.filterValues { it.isActive }.keys.toList()
        }
        synchronized(schedulerLock) {
            activeIds.map { DownloadId(it) }
                .filter { it !in manualPausedIds }
                .forEach { schedulePausedIds.add(it) }
        }
        scope.launch(Dispatchers.IO) {
            val downloads = dao.getAllDownloadsOnce()

            downloads
                .filter { it.status == DownloadStatus.RUNNING }
                .forEach { entity ->
                    pauseByScheduler(DownloadId(entity.id))
                }
        }
    }

    /**
     * Cancels [id] in any state (running, paused, queued or failed).
     *
     * Cancel is one of the only two places that delete partial data (the other is a successful
     * merge): the running job is stopped and awaited, its transfer slot is released, then the
     * chunk rows, the download row and the temp folder [DownloadTempFiles.tempDir] are deleted.
     */
    fun cancel(id: DownloadId) {
        scope.launch(Dispatchers.IO) {
            val job = synchronized(jobs) { jobs.remove(id.value) }

            update(
                id,
                DownloadState.Cancelled(id)
            )

            // Wait until the transfer really stopped so nothing writes into a deleted folder.
            job?.cancelAndJoin()

            synchronized(schedulerLock) {
                manualPausedIds.remove(id)
                schedulePausedIds.remove(id)
            }
            startAdmitted(transfers.onSlotReleased(id.value))

            dao.deleteChunks(id.value)
            dao.deleteDownload(id.value)

            DownloadTempFiles.deleteTempDir(context, id.value)

            stopServiceIfIdle()
        }

        Log.w(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "download cancelled and delete file and chunk"
        )
    }

    private fun enqueueInternal(entity: DownloadEntity) {
        val id = DownloadId(entity.id)

        val job = scope.launch(Dispatchers.IO) {
            try {
                var downloaded = dao.getChunks(id.value).sumOf { it.downloaded }
                var lastByte = downloaded
                var lastTime = System.currentTimeMillis()

                update(
                    id,
                    DownloadState.Running(id, DownloadProgress(entity.totalBytes, downloaded))
                )


                val file = downloader.download(entity, onProgress = { chunkBytes ->
                    downloaded += chunkBytes

                    val now = System.currentTimeMillis()
                    val elapsed = now - lastTime

                    if (elapsed >= 1000) {
                        val speed = ((downloaded - lastByte) * 1000L) / elapsed
                        val remainBytes = entity.totalBytes - downloaded
                        val remainTime = if (speed > 0) remainBytes * 1000L / speed else 0L

                        lastByte = downloaded
                        lastTime = now

                        update(
                            id = id,
                            state = DownloadState.Running(
                                id, DownloadProgress(
                                    totalBytes = entity.totalBytes,
                                    downloadBytes = downloaded,
                                    speedBytesPerSec = speed,
                                    remainingTimeMillis = remainTime,
                                    status = DownloadStatus.RUNNING
                                )
                            )
                        )
                    }
                }) {
                    isPaused(id)
                }
                if (isPaused(id)) {
                    update(
                        id,
                        DownloadState.Paused(id, DownloadProgress(entity.totalBytes, downloaded))
                    )
                    return@launch
                }

                dao.updateStatus(id.value, DownloadStatus.COMPLETED.name)
                // Merge succeeded: the partial data is no longer needed.
                dao.deleteChunks(id.value)
                DownloadTempFiles.deleteTempDir(context, id.value)
                update(id, DownloadState.Completed(id, file))

                Log.d(TurboConstants.TURBO_DOWNLOADER_LOG, "enqueueInternal")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // FAILED keeps chunk rows and .part files so resume() continues from them.
                dao.updateStatus(id.value, DownloadStatus.FAILED.name)
                update(id, DownloadState.Failed(id, e))
            } finally {
                jobs.remove(id.value)
                // Since 1.6.0 nothing is deleted here (previously the wrong cacheDir/{id}_tmp was
                // removed on failure). Temp data is removed only on success (above) or by cancel().
            }
        }

        jobs[id.value] = job
    }

    private fun update(id: DownloadId, state: DownloadState) {
        val map = _state.value.toMutableMap()
        map[id] = state
        _state.value = map
    }

    private fun ensureServiceRunning() {
        val intent = Intent(context, DownloadService::class.java)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(context, intent)
        } else {
            context.startService(intent)
        }
        Log.i(TurboConstants.TURBO_DOWNLOADER_LOG, "ensureServiceRunning.")
    }

    private fun beginScheduledCohort(ids: Set<String>) {
        synchronized(cohortLock) {
            scheduledCohort = ids
            cohortNotified = false
        }
    }

    private suspend fun maybeFinishScheduledQueueRun() {
        if (!scheduleStorage.isFinishAfterScheduledQueue()) return
        val cohort = synchronized(cohortLock) { scheduledCohort }
        val rows = dao.getAllDownloadsOnce()
        val statusById = rows.associate { it.id to it.status }
        val runningIds = rows.filter { it.status == DownloadStatus.RUNNING }.map { it.id }.toSet()
        if (!scheduledQueueRunFinished(true, cohort, statusById, runningIds)) return
        val fire = synchronized(cohortLock) {
            if (cohortNotified || scheduledCohort != cohort) {
                false
            } else {
                cohortNotified = true
                true
            }
        }
        if (!fire) return
        Log.i(TurboConstants.TURBO_DOWNLOADER_LOG, "Scheduled queue finished; stopping download service")
        context.stopService(Intent(context, DownloadService::class.java))
        val callback = onScheduledQueueFinished ?: return
        Handler(Looper.getMainLooper()).post { callback() }
    }

    private fun stopServiceIfIdle() {
        val active =
            _state.value.values.any { it is DownloadState.Running || it is DownloadState.Paused }
        if (!active) {
            val intent = Intent(context, DownloadService::class.java)
            context.stopService(intent)
        }

        Log.e(TurboConstants.TURBO_DOWNLOADER_LOG, "stop service idle.")
    }

    /** Emits every stored download record whenever the database changes. */
    fun allDownloads(): Flow<List<DownloadEntity>> {
        return dao.getAllDownloads()
    }

    /** Emits the stored QUEUED records whenever the database changes. */
    fun allQueuedList(): Flow<List<DownloadEntity>>{
        return dao.getAllQueuedDownloads()
    }

    /**
     * Removes leftover temp folders ([DownloadTempFiles.tempDir]) of COMPLETED or CANCELLED
     * downloads. Folders of PAUSED, FAILED, QUEUED or RUNNING downloads are kept so they can
     * still be resumed.
     */
    fun release() {
        scope.launch(Dispatchers.IO) {
            val downloads = dao.getAllDownloadsOnce()
            downloads.forEach { download ->
                if (download.status == DownloadStatus.COMPLETED || download.status == DownloadStatus.CANCELLED) {
                    DownloadTempFiles.deleteTempDir(context, download.id)
                }
            }
        }

        Log.d(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "release completed"
        )
    }

    /**
     * Runs one transfer of [entity] with automatic retries (rewritten in 1.6.0).
     *
     * - Every attempt, retry and later resume continues from what is already saved: the Room
     *   chunk rows, the `.part` files in [DownloadTempFiles.tempDir] and an HTTP `Range` request
     *   with `If-Range`. The old "full restart" branch that deleted the chunks and reset the
     *   progress to zero was removed.
     * - Between attempts it waits [RetryPolicy.delayForRetry] (exponential backoff with cap and
     *   jitter). A pause, schedule end or concurrency stop during that wait is honored at once.
     * - A [NonRetryableDownloadException] (server ignores ranges, remote file changed, 4xx)
     *   skips the remaining attempts.
     * - After the last attempt the download becomes FAILED and **keeps** its partial data, so
     *   [resume] (or the Resume button of the failed notification) continues from it.
     * - Only after a successful merge are the chunk rows and the temp folder deleted.
     * - Coroutine cancellation (from [cancel]) is rethrown and never counted as a failure.
     */
    private suspend fun executeDownload(entity: DownloadEntity) {
        val id = DownloadId(entity.id)
        val policy = retryPolicy
        var attempt = 1
        // Can become known during an attempt when the HEAD request at enqueue time failed.
        var totalBytes = entity.totalBytes

        while (true) {
            if (shouldStop(id)) {
                haltTransfer(id, totalBytes, downloadedBytes(id))
                return
            }

            // Progress always starts from the bytes already on disk, never from zero.
            val downloadedBeforeAttempt = downloadedBytes(id)

            try {
                dao.updateStatus(id.value, DownloadStatus.RUNNING.name)

                // Re-read the row each attempt so validators learned by a previous attempt are
                // sent in If-Range. A missing row means the download was cancelled meanwhile.
                // When the size is still unknown and no chunk exists yet, send the HEAD request
                // now; a failure is a normal retryable error of this attempt.
                val attemptEntity = resolveRemoteInfo(dao.getDownload(id.value) ?: return)
                totalBytes = attemptEntity.totalBytes

                update(id, DownloadState.Running(id, DownloadProgress(totalBytes, downloadedBeforeAttempt)))

                var downloaded = downloadedBeforeAttempt
                // Smoothed (EMA over ~1s windows) speed; a non-null sample = publish (~1/s).
                // onProgress is called from several chunk coroutines at once, hence the lock.
                val speedCalculator = SpeedCalculator().apply {
                    reset(downloadedBeforeAttempt, System.currentTimeMillis())
                }
                val progressLock = Any()

                val resultUri = downloader.download(
                    attemptEntity,
                    onProgress = { chunkBytes ->
                        val progress = synchronized(progressLock) {
                            downloaded += chunkBytes
                            val speed = speedCalculator.sample(downloaded, System.currentTimeMillis())
                            if (speed == null) {
                                null
                            } else {
                                val remainBytes =
                                    if (totalBytes > 0) totalBytes - downloaded else -1L
                                DownloadProgress(
                                    totalBytes = totalBytes,
                                    downloadBytes = downloaded,
                                    speedBytesPerSec = speed,
                                    // 0 when unknown (no total size or no speed yet), as before.
                                    remainingTimeMillis = speedCalculator.etaMillis(remainBytes).coerceAtLeast(0L),
                                    status = DownloadStatus.RUNNING
                                )
                            }
                        }
                        if (progress != null) update(id, DownloadState.Running(id, progress))
                    },
                    isPaused = { shouldStop(id) }
                )

                if (shouldStop(id)) {
                    haltTransfer(id, totalBytes, downloaded)
                    return
                }

                dao.updateStatus(id.value, DownloadStatus.COMPLETED.name)
                // Merge succeeded: only now are the chunk rows and the temp folder deleted.
                dao.deleteChunks(id.value)
                DownloadTempFiles.deleteTempDir(context, id.value)
                update(id, DownloadState.Completed(id, resultUri))
                startAdmitted(transfers.onSlotReleased(id.value))
                maybeFinishScheduledQueueRun()
                return

            } catch (e: CancellationException) {
                // cancel() stopped this job; it releases the slot and deletes the data itself.
                throw e
            } catch (e: Exception) {
                if (isPaused(id)) {
                    haltTransfer(id, totalBytes, downloadedBytes(id))
                    return
                }

                val retryable = e !is NonRetryableDownloadException
                Log.e(
                    TurboConstants.TURBO_DOWNLOADER_LOG,
                    "Download failed (attempt $attempt/${policy.maxAttempts}, retryable=$retryable): ${e.message}"
                )

                if (retryable && attempt < policy.maxAttempts) {
                    val saved = downloadedBytes(id)
                    val waitMillis = policy.delayForRetry(attempt)
                    Log.i(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "Retrying in ${waitMillis}ms, resuming from $saved bytes (Range)"
                    )
                    update(id, DownloadState.Running(id, DownloadProgress(totalBytes, saved)))
                    waitBeforeRetry(id, waitMillis)
                    attempt++
                } else {
                    // FAILED keeps the chunk rows and .part files: resume() continues from them.
                    dao.updateStatusAndPauseReason(
                        id.value,
                        DownloadStatus.FAILED.name,
                        PauseReason.NONE.name
                    )
                    update(id, DownloadState.Failed(id, e))
                    startAdmitted(transfers.onSlotReleased(id.value))
                    maybeFinishScheduledQueueRun()
                    return
                }
            }
        }
    }

    /**
     * HEAD request that never throws (except cancellation): on any error it logs and returns
     * [RemoteInfoPolicy.UNKNOWN], so [enqueue] / [addToQueue] still save the download and the
     * size is looked up again by [resolveRemoteInfo] when the transfer starts.
     */
    private suspend fun fetchRemoteInfoOrUnknown(url: String): RemoteFileInfo =
        fetchRemoteHeadOrUnknown(url).info

    /** Same as [fetchRemoteInfoOrUnknown], keeping the headers that name the file. */
    private suspend fun fetchRemoteHeadOrUnknown(url: String): RemoteHead = try {
        downloader.fetchRemoteHead(url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "HEAD request failed, the size is looked up again when the transfer starts: ${e.message}"
        )
        RemoteHead(RemoteInfoPolicy.UNKNOWN, null, null, null)
    }

    /**
     * Replaces the placeholder name of this request with the name chosen by [FileNameResolver]
     * from the HEAD response (a failed HEAD leaves only the URL to go on).
     */
    private fun DownloadRequest.withServerName(head: RemoteHead): DownloadRequest {
        val name = FileNameResolver.resolve(
            url = uri,
            finalUrl = head.finalUrl,
            contentDisposition = head.contentDisposition,
            contentType = head.contentType
        )
        Log.d(TurboConstants.TURBO_DOWNLOADER_LOG, "No file name given, saving as: $name")
        return copy(fileName = name)
    }

    /**
     * Sends the HEAD request for [entity] when [RemoteInfoPolicy.needsLookup] says so and saves
     * the size, chunk count and validators it returns. Network errors are thrown to the retry
     * loop of [executeDownload]; a malformed URL is a [NonRetryableDownloadException]. A
     * server that still sends no `Content-Length` keeps the old behavior (size -1).
     */
    private suspend fun resolveRemoteInfo(entity: DownloadEntity): DownloadEntity {
        val hasChunks = dao.getChunks(entity.id).isNotEmpty()
        if (!RemoteInfoPolicy.needsLookup(entity.totalBytes, hasChunks)) return entity

        val remote = try {
            downloader.fetchRemoteInfo(entity.url)
        } catch (e: IllegalArgumentException) {
            throw NonRetryableDownloadException("Invalid download URL: ${e.message}")
        }
        if (remote.size <= 0) return entity

        val chunkCount = RemoteInfoPolicy.chunkCountFor(entity.chunkCount, remote.size)
        dao.updateRemoteInfo(entity.id, remote.size, chunkCount, remote.etag, remote.lastModified)
        return entity.copy(
            totalBytes = remote.size,
            chunkCount = chunkCount,
            etag = remote.etag,
            lastModified = remote.lastModified
        )
    }

    /**
     * Sleeps [waitMillis] before the next retry, in short steps, and returns early as soon as
     * the download should stop (manual pause, schedule end, concurrency stop). The caller's
     * loop then halts the transfer instead of retrying.
     */
    private suspend fun waitBeforeRetry(id: DownloadId, waitMillis: Long) {
        var left = waitMillis
        while (left > 0 && !shouldStop(id)) {
            val step = minOf(left, RETRY_WAIT_STEP_MILLIS)
            delay(step)
            left -= step
        }
    }

    /**
     * Removes the record of the COMPLETED download [id] and, when [deleteFile] is true, its file.
     *
     * The record is always removed. The file is deleted only when the completed state still
     * knows its Uri; a null Uri (for example the file could not be indexed, or the state was
     * restored after a restart) means there is nothing to delete and is not an error.
     */
    fun removeCompleted(id: DownloadId, deleteFile: Boolean) {
        scope.launch(Dispatchers.IO) {
            val entity = dao.getDownload(id.value)
            if (entity == null || entity.status != DownloadStatus.COMPLETED) {
                Log.w(TurboConstants.TURBO_DOWNLOADER_LOG, "Download not found or not completed")
                return@launch
            }

            val currentState = _state.value[id]

            val map = _state.value.toMutableMap()
            map.remove(id)
            _state.value = map

            dao.deleteChunks(id.value)
            dao.deleteDownload(id.value)

            DownloadTempFiles.deleteTempDir(context, id.value)

            if (deleteFile && currentState is DownloadState.Completed) {
                val fileUri: Uri? = currentState.fileUri
                if (fileUri == null) {
                    Log.w(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "No file Uri for this download; the record was removed, no file was deleted"
                    )
                } else {
                    deleteSavedFile(fileUri)
                }
            }

            stopServiceIfIdle()
        }
    }

    /**
     * Deletes the file behind [fileUri] (a `content://` MediaStore Uri, or a `file://` Uri when
     * indexing failed). Never throws: a missing path, a denied delete or a revoked Uri are logged.
     */
    private fun deleteSavedFile(fileUri: Uri) {
        try {
            val deleted = context.contentResolver.delete(fileUri, null, null)
            if (deleted == 0 && fileUri.scheme == "file") {
                fileUri.path?.let { path ->
                    val file = File(path)
                    if (file.exists()) file.delete()
                }
            }
        } catch (e: SecurityException) {
            Log.e(TurboConstants.TURBO_DOWNLOADER_LOG, "Cannot delete file: ${e.message}")
        } catch (e: RuntimeException) {
            Log.e(TurboConstants.TURBO_DOWNLOADER_LOG, "Cannot delete file: ${e.message}")
        }
    }

    private fun shouldStop(id: DownloadId): Boolean {
        return isPaused(id) || (!isManuallyPaused(id) && !canStartNow())
    }

    private suspend fun persistScheduleHold(id: DownloadId) {
        if (isManuallyPaused(id) || canStartNow()) return
        synchronized(schedulerLock) {
            schedulePausedIds.add(id)
        }
        dao.updateStatusAndPauseReason(
            id.value,
            DownloadStatus.PAUSED.name,
            PauseReason.SCHEDULE.name
        )
    }

    private fun computeAutoThreadCount(fileSizeBytes: Long): Int {
        val mb = fileSizeBytes / (1024 * 1024)
        return when {
            mb < 50 -> 1
            mb < 100 -> 2
            mb < 200 -> 4
            mb < 800 -> 6
            mb < 1000 -> 8
            mb < 2000 -> 12
            else -> 16
        }
    }

    /** Saves [request] as QUEUED without starting it and returns its id. */
    suspend fun addToQueue(request: DownloadRequest): DownloadId =
        addToQueue(request, nameFromServer = false)

    /** [addToQueue] that can choose the file name itself; see [enqueue] (since 1.9.0). */
    internal suspend fun addToQueue(request: DownloadRequest, nameFromServer: Boolean): DownloadId {
        val id = DownloadId(UUID.randomUUID().toString())

        // HEAD: size + ETag/Last-Modified. The validators are stored for If-Range on resume.
        // A failed HEAD does not throw to the caller: the size is looked up again when the
        // download is started (see RemoteInfoPolicy).
        val head = withContext(Dispatchers.IO) {
            fetchRemoteHeadOrUnknown(request.uri)
        }
        val remote = head.info
        val totalSize = remote.size

        val actualThreadCount = RemoteInfoPolicy.chunkCountFor(
            if (request.autoThreading && totalSize > 0) {
                computeAutoThreadCount(totalSize)
            } else {
                request.threadCount
            },
            totalSize
        )

        val entity = DownloadEntity(
            id = id.value,
            url = request.uri,
            fileName = if (nameFromServer) request.withServerName(head).fileName else request.fileName,
            totalBytes = totalSize,
            chunkCount = actualThreadCount,
            status = DownloadStatus.QUEUED,
            etag = remote.etag,
            lastModified = remote.lastModified,
            destinationSubfolder = request.destinationSubfolder
        )

        withContext(Dispatchers.IO) {
            dao.insertDownload(entity)
        }

        update(id, DownloadState.Queued(id))
        Log.i(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Held in queue until an explicit start or the schedule start: ${entity.fileName}"
        )

        return id
    }

    /**
     * Batch form of [enqueue] (since 1.7.0): saves every request in list order and starts each
     * one like [enqueue] does. Returns the new ids immediately, in the same order.
     *
     * - HEAD requests run in parallel, at most [BATCH_REMOTE_INFO_PARALLELISM] at a time, but
     *   rows are inserted and handed to the transfer gate strictly in list order. The gate
     *   admits held downloads first-in first-out, so with `maxConcurrentDownloads = 2` episode
     *   1 and 2 run first, then 3 starts when one of them finishes, and so on.
     * - Every item is an independent download (own job, progress, pause, retries). An error
     *   while saving one item publishes [DownloadState.Failed] for that id only; the rest
     *   continue.
     * - While a schedule window is closed the rows stay QUEUED, as with [enqueue].
     */
    fun enqueueAll(requests: List<DownloadRequest>): List<DownloadId> {
        if (requests.isEmpty()) return emptyList()
        ensureServiceRunning()
        val ids = requests.map { DownloadId(UUID.randomUUID().toString()) }

        scope.launch(Dispatchers.IO) {
            val remotes = fetchRemoteInfoInParallel(this, requests)
            requests.forEachIndexed { index, request ->
                val id = ids[index]
                try {
                    val entity = buildQueuedEntity(id, request, remotes[index].await())
                    dao.insertDownload(entity)
                    if (!canStartNow()) {
                        update(id, DownloadState.Queued(id))
                    } else {
                        beginTransfer(id)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "Batch item ${index + 1}/${requests.size} could not be saved: ${e.message}"
                    )
                    update(id, DownloadState.Failed(id, e))
                }
            }
        }

        Log.i(TurboConstants.TURBO_DOWNLOADER_LOG, "Batch of ${requests.size} download(s) accepted")
        return ids
    }

    /**
     * Batch form of [addToQueue] (since 1.7.0): saves every request as QUEUED in list order and
     * starts nothing. HEAD requests run in parallel like [enqueueAll]. The result has one entry
     * per request: the new id, or null when saving that row failed (the others are still saved).
     */
    suspend fun addAllToQueue(requests: List<DownloadRequest>): List<DownloadId?> {
        if (requests.isEmpty()) return emptyList()
        val saved = withContext(Dispatchers.IO) {
            val remotes = fetchRemoteInfoInParallel(this, requests)
            requests.mapIndexed { index, request ->
                val id = DownloadId(UUID.randomUUID().toString())
                try {
                    dao.insertDownload(buildQueuedEntity(id, request, remotes[index].await()))
                    update(id, DownloadState.Queued(id))
                    id
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "Batch item ${index + 1}/${requests.size} could not be queued: ${e.message}"
                    )
                    null
                }
            }
        }
        Log.i(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Held ${saved.count { it != null }} of ${requests.size} batch download(s) in queue"
        )
        return saved
    }

    /** One HEAD per request, at most [BATCH_REMOTE_INFO_PARALLELISM] at a time, results in order. */
    private fun fetchRemoteInfoInParallel(
        scope: CoroutineScope,
        requests: List<DownloadRequest>
    ): List<Deferred<RemoteFileInfo>> {
        val permits = Semaphore(BATCH_REMOTE_INFO_PARALLELISM)
        return requests.map { request ->
            scope.async { permits.withPermit { fetchRemoteInfoOrUnknown(request.uri) } }
        }
    }

    /** The QUEUED row that [enqueue] and the batch forms insert for [request]. */
    private fun buildQueuedEntity(
        id: DownloadId,
        request: DownloadRequest,
        remote: RemoteFileInfo
    ): DownloadEntity {
        val totalSize = remote.size
        val actualThreadCount = RemoteInfoPolicy.chunkCountFor(
            if (request.autoThreading && totalSize > 0) {
                computeAutoThreadCount(totalSize)
            } else {
                request.threadCount
            },
            totalSize
        )
        return DownloadEntity(
            id = id.value,
            url = request.uri,
            fileName = request.fileName,
            totalBytes = totalSize,
            chunkCount = actualThreadCount,
            status = DownloadStatus.QUEUED,
            etag = remote.etag,
            lastModified = remote.lastModified,
            destinationSubfolder = request.destinationSubfolder
        )
    }

    private companion object {
        /** Granularity of [waitBeforeRetry]; how fast a pause during a backoff is noticed. */
        const val RETRY_WAIT_STEP_MILLIS = 250L

        /** Most HEAD requests a batch sends at the same time (since 1.7.0). */
        const val BATCH_REMOTE_INFO_PARALLELISM = 4
    }
}