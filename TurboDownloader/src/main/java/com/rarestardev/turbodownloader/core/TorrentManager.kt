package com.rarestardev.turbodownloader.core

import android.content.Context
import android.util.Log
import com.rarestardev.turbodownloader.utils.TurboConstants

/**
 * Placeholder for a torrent engine that was never implemented.
 *
 * **Torrent downloads are not supported.** [initTorrentDownload] only writes a log line and
 * marks the object as initialized; it does not download anything. The class stays public only
 * so apps compiled against earlier releases keep linking, and it will be removed in the next
 * major version. Do not use it in new code.
 *
 * @param context unused; kept for binary compatibility.
 */
@Deprecated(
    message = "Torrent downloads are not implemented. This placeholder does nothing and will be " +
        "removed in the next major version."
)
class TorrentManager(private val context: Context) {

    /**
     * Flag used for testing to verify if the torrent engine has been initialized.
     */
    internal var isInitialized: Boolean = false
        private set

    /**
     * Does nothing except log a message and mark this object as initialized.
     * No torrent engine exists; see the class documentation.
     */
    @Deprecated(
        message = "Torrent downloads are not implemented. This method does nothing and will be " +
            "removed in the next major version."
    )
    fun initTorrentDownload() {
        Log.d(TurboConstants.TURBO_DOWNLOADER_LOG, "Torrent support is not implemented; ignoring.")
        isInitialized = true
    }
}
