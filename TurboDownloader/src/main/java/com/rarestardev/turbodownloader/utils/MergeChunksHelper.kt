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

/**
 * Joins the downloaded `.part` files of a download into the final file in the public
 * `Download` folder (MediaStore on Android 10 and later, the file system below).
 *
 * This is a library internal. It is public only for compatibility with earlier releases; apps
 * should use [com.rarestardev.turbodownloader.core.TurboDownloader] instead.
 */
object MergeChunksHelper {
    /**
     * Same as the 6-argument form with no subfolder: the file goes to the `Download` root.
     * Kept so code compiled against 1.7.0 still links.
     */
    fun mergeChunkToDownloads(
        context: Context,
        chunks: List<ChunkEntity>,
        tempDir: File,
        finalFileName: String,
        mimeType: String
    ): Uri? = mergeChunkToDownloads(context, chunks, tempDir, finalFileName, mimeType, null)

    /**
     * Concatenates the `.part` files of [chunks] (ordered by index) into the public Downloads
     * folder and returns the Uri of the result, or null when the merge failed.
     *
     * Since 1.6.0 the `.part` files are deleted only **after** the whole merge succeeded
     * (see [deleteMergedParts]). If writing fails half way, every `.part` file is still on disk,
     * so the manager can retry the merge without downloading anything again.
     * Chunk files are resolved with [DownloadTempFiles.chunkFile].
     *
     * @param destinationSubfolder folder inside `Download` (since 1.8.0), for example
     * `روناک فیلم/Silo`; null means the `Download` root. It is cleaned again with
     * [DestinationSubfolder]. Android 10+ stores the file with
     * `RELATIVE_PATH = Download/<subfolder>` (MediaStore creates the folders); older versions
     * create the folders under the public Downloads directory. When the folder cannot be
     * created the file is saved in the `Download` root instead and a warning is logged, so the
     * download is never lost. A name that already exists in the folder is handled exactly as
     * in the root: MediaStore picks a free name (`name (1).ext`) on Android 10+, and the file
     * is overwritten below Android 10.
     */
    fun mergeChunkToDownloads(
        context: Context,
        chunks: List<ChunkEntity>,
        tempDir: File,
        finalFileName: String,
        mimeType: String,
        destinationSubfolder: String?
    ): Uri? {
        val subfolder = DestinationSubfolder.normalize(destinationSubfolder).let { normalized ->
            normalized.note?.let { note ->
                Log.w(
                    TurboConstants.TURBO_DOWNLOADER_LOG,
                    "Destination subfolder: $note" +
                        if (normalized.value == null) "; saving $finalFileName in the Download root" else ""
                )
            }
            normalized.value
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // use android 10 above
            val nowSeconds = System.currentTimeMillis() / 1000

            fun pendingValues(relativePath: String) = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, finalFileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)

                put(MediaStore.Downloads.DATE_ADDED, nowSeconds)
                put(MediaStore.Downloads.DATE_MODIFIED, nowSeconds)

                // مهم برای اینکه اول لیست بیاید
                put(MediaStore.Downloads.DATE_TAKEN, System.currentTimeMillis())
            }

            val resolver = context.contentResolver
            var contentValue = pendingValues(Environment.DIRECTORY_DOWNLOADS)
            var uri: Uri? = null

            if (subfolder != null) {
                val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$subfolder"
                val subfolderValues = pendingValues(relativePath)
                uri = try {
                    resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, subfolderValues)
                } catch (e: Exception) {
                    Log.w(TurboConstants.TURBO_DOWNLOADER_LOG, "MediaStore rejected $relativePath: ${e.message}")
                    null
                }
                if (uri != null) {
                    contentValue = subfolderValues
                } else {
                    Log.w(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "Could not create $relativePath; saving $finalFileName in the Download root"
                    )
                }
            }

            if (uri == null) {
                uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValue)
            }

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
                    resolver.update(it, contentValue, null, null)
                    // Delete the parts only now that the merged file is complete and published.
                    deleteMergedParts(chunks, tempDir)
                    return it
                } catch (e: Exception) {
                    resolver.delete(it, null, null)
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
            val targetDir = subfolder?.let { legacySubfolderDir(downloadsDir, it, finalFileName) }
                ?: downloadsDir
            val outputFile = File(targetDir, finalFileName)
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

    /**
     * Below Android 10: creates `Download/<subfolder>` and returns it, or null (logged) when it
     * cannot be created or would resolve outside the public Downloads directory.
     */
    private fun legacySubfolderDir(downloadsDir: File, subfolder: String, finalFileName: String): File? {
        val dir = File(downloadsDir, subfolder)
        val ok = try {
            val inside = dir.canonicalPath.startsWith(downloadsDir.canonicalPath + File.separator)
            inside && (dir.isDirectory || dir.mkdirs() || dir.isDirectory)
        } catch (e: Exception) {
            Log.w(TurboConstants.TURBO_DOWNLOADER_LOG, "Cannot create ${dir.path}: ${e.message}")
            false
        }
        if (ok) return dir
        Log.w(
            TurboConstants.TURBO_DOWNLOADER_LOG,
            "Could not create ${dir.path}; saving $finalFileName in the Download root"
        )
        return null
    }

    /** Removes the `.part` files of [chunks] after a successful merge. */
    private fun deleteMergedParts(chunks: List<ChunkEntity>, tempDir: File) {
        chunks.forEach { chunk -> DownloadTempFiles.chunkFile(tempDir, chunk.index).delete() }
    }
}