package com.rarestardev.turbodownloader.torrent

import android.net.Uri

/**
 * Lifecycle status of a torrent, carried by [TorrentState.status].
 */
enum class TorrentDownloadStatus {
    /** Waiting for the torrent metadata (file list) from peers; only magnet links need this. */
    METADATA,

    /** Checking data already on disk, for example after a restart. */
    CHECKING,

    /** Transferring pieces. */
    DOWNLOADING,

    /** Paused by [TurboTorrent.pause]; [TurboTorrent.resume] continues from the saved pieces. */
    PAUSED,

    /** Every selected file is downloaded and is being copied into the public `Download` folder. */
    SAVING,

    /** The selected files are in the public `Download` folder; see [TorrentState.savedFiles]. */
    COMPLETED,

    /**
     * The torrent stopped because of an error ([TorrentState.error]). [TurboTorrent.resume]
     * tries again and keeps the pieces already downloaded.
     */
    FAILED
}

/**
 * One file inside a torrent, as listed in [TorrentState.files].
 *
 * @property index position of the file in the torrent; pass it to [TurboTorrent.selectFiles].
 * @property path path inside the torrent, with `/` separators (for example `Show/E01.mkv`).
 * @property sizeBytes size of the file in bytes.
 * @property downloadedBytes bytes of this file downloaded so far.
 * @property selected true when the file will be downloaded and saved.
 */
data class TorrentFile(
    val index: Int,
    val path: String,
    val sizeBytes: Long,
    val downloadedBytes: Long,
    val selected: Boolean
) {
    /** Name of the file without its folders. */
    val name: String
        get() = path.substringAfterLast('/')
}

/**
 * Snapshot of one torrent, emitted by [TurboTorrent.torrentState] and delivered to
 * [TorrentStateListener]. Every value is a plain Java type, so Java code reads it with getters.
 *
 * @property id stable id of the torrent: the lowercase hex info-hash. It is returned by the
 * `add*` methods and is the key of the state map.
 * @property name torrent name, or the magnet display name (`dn`) or the id while the metadata
 * is not known yet.
 * @property status current [TorrentDownloadStatus].
 * @property totalBytes size of the selected files in bytes, or 0 while the metadata is unknown.
 * @property downloadedBytes bytes of the selected files downloaded and verified so far.
 * @property downloadSpeedBytesPerSec payload download speed in bytes per second.
 * @property uploadSpeedBytesPerSec payload upload speed in bytes per second.
 * @property peers connected peers that do not have the whole torrent.
 * @property seeds connected peers that have the whole torrent.
 * @property remainingTimeMillis estimated time left in milliseconds; 0 when unknown or not
 * downloading.
 * @property files files of the torrent, empty while the metadata is unknown.
 * @property destinationSubfolder cleaned folder inside `Download` that receives the files, or
 * null for the `Download` root.
 * @property savedFiles `content://` Uris (a `file://` Uri when MediaStore indexing failed below
 * Android 10) of the saved files; filled when [status] is [TorrentDownloadStatus.COMPLETED].
 * @property error why the torrent failed, or null.
 */
data class TorrentState(
    val id: String,
    val name: String,
    val status: TorrentDownloadStatus,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val downloadSpeedBytesPerSec: Long,
    val uploadSpeedBytesPerSec: Long,
    val peers: Int,
    val seeds: Int,
    val remainingTimeMillis: Long,
    val files: List<TorrentFile>,
    val destinationSubfolder: String?,
    val savedFiles: List<Uri>,
    val error: String?
) {
    /** Completed percentage from 0 to 100, or 0 while [totalBytes] is unknown. */
    val percent: Int
        get() = if (totalBytes <= 0) 0 else ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)

    /** True while the torrent uses the network or the disk (not paused, completed or failed). */
    val isActive: Boolean
        get() = status == TorrentDownloadStatus.METADATA || status == TorrentDownloadStatus.CHECKING ||
            status == TorrentDownloadStatus.DOWNLOADING || status == TorrentDownloadStatus.SAVING
}
