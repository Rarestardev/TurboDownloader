package com.rarestardev.turbodownloader.storage

import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey
import com.rarestardev.turbodownloader.state.DownloadStatus
import com.rarestardev.turbodownloader.state.PauseReason

/**
 * One download row of the `downloads` table.
 *
 * This is a library internal. It is public only for compatibility with earlier releases; apps
 * should use [com.rarestardev.turbodownloader.core.TurboDownloader] instead.
 *
 * @property etag `ETag` of the remote file when the download started (since 1.6.0, DB v4).
 * Sent back in `If-Range` so a resumed range is only honored for the same file version.
 * @property lastModified `Last-Modified` of the remote file (since 1.6.0, DB v4). Used for
 * `If-Range` when no strong ETag exists.
 * @property destinationSubfolder Cleaned folder inside the public `Download` folder that
 * receives the finished file (since 1.8.0, DB v5), for example `روناک فیلم/Silo`. Null means
 * the `Download` root; rows saved before 1.8.0 migrate with null.
 */
@Entity(tableName = "downloads")
data class DownloadEntity(
    /** Download id (the value of [com.rarestardev.turbodownloader.state.DownloadId]). */
    @PrimaryKey val id: String,
    /** Source URL. */
    val url: String,
    /** Name of the saved file. */
    val fileName: String,
    /** Remote file size in bytes, or 0 or less when unknown. */
    val totalBytes: Long,
    /** Number of byte-range chunks the file is split into. */
    val chunkCount: Int,
    /** Current status. */
    val status: DownloadStatus,
    /** Why the download is paused; [PauseReason.NONE] when it is not paused. */
    val pauseReason: PauseReason = PauseReason.NONE,
    val etag: String? = null,
    val lastModified: String? = null,
    val destinationSubfolder: String? = null
) {
    /** Keeps the 1.7.0 JVM constructors (binary compatibility). Room uses the primary one. */
    @Ignore
    @Deprecated("Kept for binary compatibility with 1.7.0", level = DeprecationLevel.HIDDEN)
    constructor(
        id: String,
        url: String,
        fileName: String,
        totalBytes: Long,
        chunkCount: Int,
        status: DownloadStatus,
        pauseReason: PauseReason = PauseReason.NONE,
        etag: String? = null,
        lastModified: String? = null
    ) : this(id, url, fileName, totalBytes, chunkCount, status, pauseReason, etag, lastModified, null)
}
