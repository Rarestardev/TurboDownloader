package com.rarestardev.turbodownloader.utils

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.rarestardev.turbodownloader.storage.ChunkEntity
import okio.use
import java.io.File

object MergeChunksHelper {
    /**
     * Concatenates the `.part` files of [chunks] (ordered by index) into the public Downloads
     * folder and returns the Uri of the result, or null when the merge failed.
     *
     * Since 1.6.0 the `.part` files are deleted only **after** the whole merge succeeded
     * (see [deleteMergedParts]). If writing fails half way, every `.part` file is still on disk,
     * so the manager can retry the merge without downloading anything again.
     * Chunk files are resolved with [DownloadTempFiles.chunkFile].
     */
    fun mergeChunkToDownloads(
        context: Context,
        chunks: List<ChunkEntity>,
        tempDir: File,
        finalFileName: String,
        mimeType: String
    ): Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // use android 10 above
            val nowSeconds = System.currentTimeMillis() / 1000

            val contentValue = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, finalFileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)

                put(MediaStore.Downloads.DATE_ADDED, nowSeconds)
                put(MediaStore.Downloads.DATE_MODIFIED, nowSeconds)

                // مهم برای اینکه اول لیست بیاید
                put(MediaStore.Downloads.DATE_TAKEN, System.currentTimeMillis())
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValue)

            uri?.let {
                try {
                    resolver.openOutputStream(it)?.use { outputStream ->
                        chunks.sortedBy { sort -> sort.index }.forEach { chunk ->
                            val chunkFile = DownloadTempFiles.chunkFile(tempDir, chunk.index)
                            chunkFile.inputStream().use { input ->
                                input.copyTo(outputStream)
                            }
                        }
                    }

                    contentValue.clear()
                    contentValue.put(MediaStore.Downloads.IS_PENDING, 0)
                    val finalNowSeconds = System.currentTimeMillis() / 1000
                    contentValue.put(MediaStore.Downloads.DATE_MODIFIED, finalNowSeconds)

                    contentValue.put(MediaStore.Downloads.DATE_MODIFIED, System.currentTimeMillis() / 1000)
                    resolver.update(uri, contentValue, null, null)
                    // Delete the parts only now that the merged file is complete and published.
                    deleteMergedParts(chunks, tempDir)
                    return uri
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    Log.e(TurboConstants.TURBO_DOWNLOADER_LOG, e.message ?: "")
                    return null
                }
            }
        } else {
            // use android 10  below
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                Log.e(
                    TurboConstants.TURBO_DOWNLOADER_LOG,
                    "Android 10 below need permission write on external storage!"
                )
                throw SecurityException("Android 10 below need permission write on external storage!")
            }

            val downloadsDir =
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val outputFile = File(downloadsDir, finalFileName)
            try {
                outputFile.outputStream().use { outputStream ->
                    chunks.sortedBy { sort -> sort.index }.forEach { chunk ->
                        val chunkFile = DownloadTempFiles.chunkFile(tempDir, chunk.index)
                        chunkFile.inputStream().use { input ->
                            input.copyTo(outputStream)
                        }
                    }
                }

                val nowSeconds = System.currentTimeMillis() / 1000

                val values = ContentValues().apply {
                    put(MediaStore.Files.FileColumns.DATA, outputFile.absolutePath)
                    put(MediaStore.Files.FileColumns.MIME_TYPE, mimeType)

                    put(MediaStore.Files.FileColumns.DATE_ADDED, nowSeconds)
                    put(MediaStore.Files.FileColumns.DATE_MODIFIED, nowSeconds)

                    put(MediaStore.Files.FileColumns.DATE_TAKEN, System.currentTimeMillis())
                }

                val uri = context.contentResolver.insert(
                    MediaStore.Files.getContentUri("external"), values
                )
                // Delete the parts only now that every byte was written.
                deleteMergedParts(chunks, tempDir)
                // The file is complete even if MediaStore indexing failed; never report it as a
                // failed merge (its parts are already gone), fall back to a file:// Uri instead.
                return uri ?: Uri.fromFile(outputFile)
            } catch (e: Exception) {
                outputFile.delete()
                Log.e(TurboConstants.TURBO_DOWNLOADER_LOG, e.message ?: "")
                return null
            }
        }

        return null
    }

    /** Removes the `.part` files of [chunks] after a successful merge. */
    private fun deleteMergedParts(chunks: List<ChunkEntity>, tempDir: File) {
        chunks.forEach { chunk -> DownloadTempFiles.chunkFile(tempDir, chunk.index).delete() }
    }
}