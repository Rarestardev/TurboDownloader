package com.rarestardev.turbodownloader.listener

/**
 * Reports the network wait made by `TurboDownloader.startDownload` and `startDownloads`
 * before a download is saved.
 *
 * Register it with `TurboDownloader.setNetworkConnectionListener`.
 */
interface NetworkConnectionListener {
    /**
     * Called before each wait for a usable network.
     *
     * @param attempt the current check, starting at 1.
     * @param maxRetries the number of checks made before giving up.
     * @param delayMs the longest time this wait can take, in milliseconds.
     */
    fun onRetry(attempt: Int,maxRetries: Int,delayMs: Long)

    /** Called when a usable network is available and the download is about to be saved. */
    fun onInternetAvailable()

    /** Called when no network appeared after the last check; nothing was saved. */
    fun onInternetFailed()
}