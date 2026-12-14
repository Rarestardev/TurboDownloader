package com.rarestardev.turbodownloader.listener

import com.rarestardev.turbodownloader.state.DownloadId

/**
 * Receives taps on the library's download notifications.
 *
 * Register it with `TurboDownloader.setNotificationListener`. The listener is kept process-wide,
 * so the last registered listener receives the callbacks.
 */
interface DownloadNotificationListener {
    /**
     * Called on the main thread when the user taps the notification of [downloadId].
     * Typically used to open the screen that shows that download.
     */
    fun onNotificationClick(downloadId: DownloadId)
}