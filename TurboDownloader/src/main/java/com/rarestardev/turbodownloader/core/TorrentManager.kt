package com.rarestardev.turbodownloader.core

import android.content.Context
import android.util.Log
import com.rarestardev.turbodownloader.utils.TurboConstants

/**
 * Placeholder for a torrent engine that was never implemented.
 *
 * **This class does not download torrents.** [initTorrentDownload] only writes a log line and
 * marks the object as initialized. Since 1.9.0 real torrent downloads (magnet links and
 * `.torrent` files) live in the optional `turbodownloader-torrent` module: use
 * `com.rarestardev.turbodownloader.torrent.TurboTorrent` instead. The class stays public only
 * so apps compiled against earlier releases keep linking, and it will be removed in the next
 * major version. Do not use it in new code.
 *
 * @param context unused; kept for binary compatibility.
 */
@Deprecated(
    message = "This placeholder does nothing. Use TurboTorrent from the turbodownloader-torrent " +
        "module (since 1.9.0) for magnet links and .torrent files. It will be removed in the next " +
        "major version."
)
class TorrentManager(private val context: Context) {

    /**
     * Flag used for testing to verify if the torrent engine has been initialized.
     */
    internal var isInitialized: Boolean = false
        private set

    /**
     * Does nothing except log a message and mark this object as initialized.
     * Use `TurboTorrent` from the `turbodownloader-torrent` module instead; see the class
     * documentation.
     */
    @Deprecated(
        message = "This method does nothing. Use TurboTorrent from the turbodownloader-torrent " +
            "module (since 1.9.0). It will be removed in the next major version."
    )
    fun initTorrentDownload() {
        Log.d(TurboConstants.TURBO_DOWNLOADER_LOG, "Torrent support is not implemented; ignoring.")
        isInitialized = true
    }
}
