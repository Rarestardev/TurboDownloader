package com.rarestardev.turbodownloader.state

import android.net.Uri
import com.rarestardev.turbodownloader.model.DownloadProgress

/**
 * Identifier of one download, returned by `startDownload`, `addToQueues` and the batch APIs.
 *
 * Pass it to `pause`, `resume`, `cancel` and `removeDownloadFile`, and use it as the key of the
 * map emitted by `downloadState()`.
 *
 * @property value the stable string form of the id (a UUID). It is persisted with the download.
 */
@JvmInline
value class DownloadId(val value: String)

/**
 * Observable state of one download, emitted by `TurboDownloader.downloadState()`.
 *
 * Each variant also exposes the matching [DownloadStatus] in its `status` property.
 */
sealed class DownloadState {
    /**
     * No download is known yet.
     *
     * @property status always [DownloadStatus.IDLE].
     */
    data class Idle(val status: DownloadStatus = DownloadStatus.IDLE) : DownloadState()
    /**
     * The download is saved and waiting to start (queued, or held by a closed schedule window).
     *
     * @property id the download.
     * @property status always [DownloadStatus.QUEUED].
     */
    data class Queued(val id: DownloadId, val status: DownloadStatus = DownloadStatus.QUEUED) :
        DownloadState()

    /**
     * The download is transferring.
     *
     * @property id the download.
     * @property progress bytes, speed and remaining time.
     * @property status always [DownloadStatus.RUNNING].
     */
    data class Running(
        val id: DownloadId,
        val progress: DownloadProgress,
        val status: DownloadStatus = DownloadStatus.RUNNING
    ) : DownloadState()

    /**
     * The download is paused (by the user, the schedule window, the concurrency limit or a
     * process restart) and can be resumed from the saved bytes.
     *
     * @property id the download.
     * @property progress bytes saved so far.
     * @property status always [DownloadStatus.PAUSED].
     */
    data class Paused(
        val id: DownloadId,
        val progress: DownloadProgress,
        val status: DownloadStatus = DownloadStatus.PAUSED
    ) : DownloadState()

    /**
     * The file was saved in the public `Download` folder.
     *
     * @property id the download.
     * @property fileUri `content://` Uri of the saved file (a `file://` Uri when MediaStore indexing
     * failed below Android 10), or null when it is not known.
     * @property status always [DownloadStatus.COMPLETED].
     */
    data class Completed(
        val id: DownloadId,
        val fileUri: Uri?,
        val status: DownloadStatus = DownloadStatus.COMPLETED
    ) : DownloadState()

    /**
     * The download failed after its automatic retries. `resume` continues from the saved bytes.
     *
     * @property id the download.
     * @property error the last error, or null when it is not known.
     * @property status always [DownloadStatus.FAILED].
     */
    data class Failed(
        val id: DownloadId,
        val error: Throwable?,
        val status: DownloadStatus = DownloadStatus.FAILED
    ) : DownloadState()

    /**
     * The download was cancelled and its partial data was deleted.
     *
     * @property id the download.
     * @property status always [DownloadStatus.CANCELLED].
     */
    data class Cancelled(
        val id: DownloadId,
        val status: DownloadStatus = DownloadStatus.CANCELLED
    ) : DownloadState()
}