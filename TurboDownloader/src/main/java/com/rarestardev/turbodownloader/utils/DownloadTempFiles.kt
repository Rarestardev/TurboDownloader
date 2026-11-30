package com.rarestardev.turbodownloader.utils

import android.content.Context
import java.io.File

/**
 * Single source of truth for where a download keeps its partial data.
 *
 * Every download owns one private folder: `filesDir/{downloadId}_tmp`. Each chunk is written
 * to `chunk_{index}.part` inside that folder. [com.rarestardev.turbodownloader.engine.ChunkDownloader],
 * [MergeChunksHelper] and [com.rarestardev.turbodownloader.core.DownloadManager] must all go
 * through this object, so resume, retry, cancel and cleanup always look at the same files.
 *
 * Lifecycle rule (since 1.6.0): the folder and its `.part` files are deleted **only** after the
 * user cancels the download or after the chunks were merged successfully. They are kept on
 * retry, on pause, on process death and in the FAILED state, so a later resume continues
 * from the bytes already on disk instead of starting from zero.
 */
internal object DownloadTempFiles {

    private const val TEMP_DIR_SUFFIX = "_tmp"

    /** Returns `filesDir/{downloadId}_tmp`. The folder is not created. */
    fun tempDir(context: Context, downloadId: String): File =
        File(context.filesDir, "$downloadId$TEMP_DIR_SUFFIX")

    /** Returns the `.part` file of chunk [index] inside [tempDir]. */
    fun chunkFile(tempDir: File, index: Int): File =
        File(tempDir, "chunk_$index.part")

    /**
     * Deletes the whole temp folder of [downloadId].
     * Call it only after a cancel or after a successful merge.
     *
     * @return true when nothing is left on disk.
     */
    fun deleteTempDir(context: Context, downloadId: String): Boolean {
        val dir = tempDir(context, downloadId)
        return !dir.exists() || dir.deleteRecursively()
    }
}
