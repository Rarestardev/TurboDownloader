package com.rarestardev.turbodownloader.storage

import androidx.room.Entity

/**
 * One byte range of a download, stored in the `chunks` table so the transfer can resume.
 *
 * @property downloadId id of the download this chunk belongs to.
 * @property index position of the chunk in the file, starting at 0.
 * @property start first byte of the range (inclusive).
 * @property end last byte of the range (inclusive).
 * @property downloaded bytes of this range already saved in its `.part` file.
 * @property isCompleted true when the whole range was saved.
 *
 * This is a library internal. It is public only for compatibility with earlier releases; apps
 * should use [com.rarestardev.turbodownloader.core.TurboDownloader] instead.
 */
@Entity(tableName = "chunks", primaryKeys = ["downloadId", "index"])
data class ChunkEntity(
    val downloadId: String,
    val index: Int,
    val start: Long,
    val end: Long,
    val downloaded: Long,
    val isCompleted: Boolean
)
