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
 *
 * From Java, read [status] and [idValue] on any state (the `id` getters of the variants use a
 * Kotlin value class and are not callable from Java).
 */
sealed class DownloadState {
    /** The [DownloadStatus] of this state (since 1.9.0 also available on the base class). */
    abstract val status: DownloadStatus

    /**
     * String form of the download id ([DownloadId.value]), or null for [Idle] (since 1.9.0).
     * Use it from Java, where the `id` property of the variants cannot be read.
     */
    val idValue: String?
        get() = when (this) {
            is Idle -> null
            is Queued -> id.value
            is Running -> id.value
            is Paused -> id.value
            is Completed -> id.value
            is Failed -> id.value
            is Cancelled -> id.value
        }

    /**
     * No download is known yet.
     *
     * @property status always [DownloadStatus.IDLE].
     */
    data class Idle(final override val status: DownloadStatus = DownloadStatus.IDLE) : DownloadState()
    /**
     * The download is saved and waiting to start (queued, or held by a closed schedule window).
     *
     * @property id the download.
     * @property status always [DownloadStatus.QUEUED].
     */
    data class Queued(val id: DownloadId, final override val status: DownloadStatus = DownloadStatus.QUEUED) :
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
        final override val status: DownloadStatus = DownloadStatus.RUNNING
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
        final override val status: DownloadStatus = DownloadStatus.PAUSED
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
        final override val status: DownloadStatus = DownloadStatus.COMPLETED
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
        final override val status: DownloadStatus = DownloadStatus.FAILED
    ) : DownloadState()

    /**
     * The download was cancelled and its partial data was deleted.
     *
     * @property id the download.
     * @property status always [DownloadStatus.CANCELLED].
     */
    data class Cancelled(
        val id: DownloadId,
        final override val status: DownloadStatus = DownloadStatus.CANCELLED
    ) : DownloadState()
}