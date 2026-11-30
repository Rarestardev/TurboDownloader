package com.rarestardev.turbodownloader.storage

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.rarestardev.turbodownloader.state.DownloadStatus
import com.rarestardev.turbodownloader.state.PauseReason

/**
 * One download row.
 *
 * @property etag `ETag` of the remote file when the download started (since 1.6.0, DB v4).
 * Sent back in `If-Range` so a resumed range is only honored for the same file version.
 * @property lastModified `Last-Modified` of the remote file (since 1.6.0, DB v4). Used for
 * `If-Range` when no strong ETag exists.
 */
@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val url: String,
    val fileName: String,
    val totalBytes: Long,
    val chunkCount: Int,
    val status: DownloadStatus,
    val pauseReason: PauseReason = PauseReason.NONE,
    val etag: String? = null,
    val lastModified: String? = null
)
