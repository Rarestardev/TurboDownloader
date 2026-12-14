package com.rarestardev.turbodownloader.model

import com.rarestardev.turbodownloader.state.DownloadStatus

/**
 * Progress of a running or paused download, carried by
 * [com.rarestardev.turbodownloader.state.DownloadState.Running] and `Paused`.
 */
data class DownloadProgress(
    /** Size of the remote file in bytes, or 0 or less when the server did not report it. */
    val totalBytes: Long,
    /** Bytes saved so far, across all chunks. */
    val downloadBytes: Long,
    /** Smoothed transfer speed in bytes per second; 0 while paused. */
    val speedBytesPerSec: Long = 0L,
    /** Estimated time left in milliseconds; 0 when unknown or paused. */
    val remainingTimeMillis: Long = 0L,
    /** Status at the time of this snapshot. */
    val status: DownloadStatus = DownloadStatus.RUNNING
){
    /** Completed percentage from 0 to 100, or 0 when [totalBytes] is unknown. */
    val percent : Int
        get() = if (totalBytes <= 0) 0 else ((downloadBytes * 100) / totalBytes).toInt()
}
