package com.rarestardev.turbodownloader.state

/**
 * Lifecycle status of a download, stored in the database and exposed by [DownloadState] and
 * [com.rarestardev.turbodownloader.model.DownloadProgress].
 *
 * - `IDLE`: nothing started yet.
 * - `COMPLETED`: the file was saved.
 * - `CANCELLED`: the download was cancelled.
 * - `PAUSED`: the transfer is stopped and can be resumed.
 * - `RUNNING`: the transfer is active.
 * - `FAILED`: the transfer failed after its retries and can be resumed.
 * - `QUEUED`: saved and waiting to start.
 */
enum class DownloadStatus {
    IDLE, COMPLETED, CANCELLED, PAUSED, RUNNING, FAILED, QUEUED
}