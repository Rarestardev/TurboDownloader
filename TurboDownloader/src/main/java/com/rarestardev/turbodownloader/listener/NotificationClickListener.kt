package com.rarestardev.turbodownloader.listener

/**
 * Java-friendly alternative to [DownloadNotificationListener] (since 1.9.0): receives taps on the
 * library's download notifications with the id as a plain `String`.
 *
 * [DownloadNotificationListener] takes a Kotlin value class, so Java code cannot implement it.
 * Register this one with `TurboDownloader.setNotificationClickListener`; it is a functional
 * interface, so a Java lambda works:
 *
 * ```java
 * downloader.setNotificationClickListener(id -> openDownload(id));
 * ```
 *
 * Both listeners can be set; each one is called. The listener is kept process-wide, so the last
 * registered one receives the callbacks.
 */
fun interface NotificationClickListener {
    /**
     * Called on the main thread when the user taps the notification of a download.
     *
     * @param downloadId the id of the tapped download, the same value as `DownloadId.value`.
     */
    fun onNotificationClick(downloadId: String)
}
