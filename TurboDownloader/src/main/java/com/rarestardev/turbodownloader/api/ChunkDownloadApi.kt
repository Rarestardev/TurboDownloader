package com.rarestardev.turbodownloader.api

import android.annotation.SuppressLint
import android.content.Context
import com.rarestardev.turbodownloader.core.DownloadManager
import com.rarestardev.turbodownloader.listener.DownloadNotificationListener
import com.rarestardev.turbodownloader.listener.NotificationClickListener
import com.rarestardev.turbodownloader.service.DownloadManagerHolder
import com.rarestardev.turbodownloader.storage.DownloadDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Process-wide access to the shared [DownloadManager] and the notification listener.
 *
 * This is a library internal. It is public only for compatibility with earlier releases; apps
 * should use [com.rarestardev.turbodownloader.core.TurboDownloader] instead.
 */
@SuppressLint("StaticFieldLeak")
object ChunkDownloadApi {

    private var listener: DownloadNotificationListener? = null

    /** Java-friendly tap listener (since 1.9.0), set by `TurboDownloader.setNotificationClickListener`. */
    @Volatile
    internal var clickListener: NotificationClickListener? = null

    /**
     * Returns the process-wide [DownloadManager], creating it (and opening the database) on the
     * first call. Thread-safe.
     */
    @Synchronized
    fun get(
        context: Context
    ): DownloadManager {

        if (DownloadManagerHolder.manager == null) {

            val appContext =
                context.applicationContext

            val db = DownloadDatabase.open(appContext)

            val scope =
                CoroutineScope(
                    Dispatchers.IO +
                            SupervisorJob()
                )


            DownloadManagerHolder.manager =
                DownloadManager(
                    db.dao(),
                    scope,
                    appContext
                )
        }

        return DownloadManagerHolder.manager!!
    }

    /** Stores the listener that receives notification taps. The last one set wins. */
    fun setNotificationListener(
        listener: DownloadNotificationListener
    ) {
        this.listener = listener
    }


    /** Returns the listener set with [setNotificationListener], or null. */
    fun getNotificationListener():
            DownloadNotificationListener? {

        return listener
    }
}