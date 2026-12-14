package com.rarestardev.turbodownloader.service

import android.annotation.SuppressLint
import com.rarestardev.turbodownloader.core.DownloadManager

/**
 * Holds the process-wide [DownloadManager] so the service and receivers can reach it.
 *
 * This is a library internal. It is public only for compatibility with earlier releases; apps
 * should use [com.rarestardev.turbodownloader.core.TurboDownloader] instead.
 */
@SuppressLint("StaticFieldLeak")
object DownloadManagerHolder {
    /**
     * The shared manager, or null before [com.rarestardev.turbodownloader.api.ChunkDownloadApi.get] was called.
     */
    var manager: DownloadManager? = null
}