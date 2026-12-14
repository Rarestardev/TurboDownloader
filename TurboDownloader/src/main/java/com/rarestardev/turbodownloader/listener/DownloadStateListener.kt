package com.rarestardev.turbodownloader.listener

import com.rarestardev.turbodownloader.state.DownloadState

/**
 * Listener alternative to the `TurboDownloader.downloadState()` flow (since 1.9.0), for Java
 * and other code that does not use coroutines.
 *
 * Register it with `TurboDownloader.addDownloadStateListener`. It is called once right away
 * with the current states and again whenever any download changes. It is a functional
 * interface, so a Java lambda works:
 *
 * ```java
 * downloader.addDownloadStateListener(states -> render(states));
 * ```
 */
fun interface DownloadStateListener {
    /**
     * Called with a snapshot of every known download.
     *
     * @param states every known download keyed by its id string (`DownloadId.value`), in the
     * same order as the `downloadState()` map. Read `DownloadState.status` and
     * `DownloadState.idValue` on each value; cast to `DownloadState.Running` and the other
     * variants for their extra fields.
     */
    fun onDownloadStatesChanged(states: Map<String, @JvmSuppressWildcards DownloadState>)
}
