package com.rarestardev.turbodownloader.torrent.internal

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.util.Locale

/** One downloaded file to publish: its private copy and its cleaned path inside the torrent. */
internal data class ExportFile(val source: File, val relativePath: String)

/**
 * Copies finished torrent files into the public `Download` folder, like the core module does for
 * HTTP downloads: MediaStore (`RELATIVE_PATH`) on Android 10 and later, the file system with
 * `WRITE_EXTERNAL_STORAGE` below. Folders inside the torrent are kept.
 */
internal class TorrentExporter(private val context: Context) {

    /**
     * Publishes [files] under `Download/[subfolder]` and returns their Uris in the same order.
     * When one file fails, the files already published by this call are removed again and the
     * error is thrown, so a retry starts clean.
     */
    fun export(files: List<ExportFile>, subfolder: String?): List<Uri> {
        val published = ArrayList<Uri>(files.size)
        try {
            for (file in files) {
                published += if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    exportWithMediaStore(file, subfolder)
                } else {
                    exportLegacy(file, subfolder)
                }
            }
            return published
        } catch (e: Exception) {
            published.forEach { delete(it) }
            throw e
        }
    }

    /** Deletes a file published by [export]; false when it was already gone. */
    fun delete(uri: Uri): Boolean = try {
        if (uri.scheme == "file") {
            uri.path?.let { File(it).delete() } ?: false
        } else {
            context.contentResolver.delete(uri, null, null) > 0
        }
    } catch (_: Exception) {
        false
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun exportWithMediaStore(file: ExportFile, subfolder: String?): Uri {
        val folders = listOfNotNull(
            Environment.DIRECTORY_DOWNLOADS,
            subfolder,
            file.relativePath.substringBeforeLast('/', "").ifEmpty { null }
        ).joinToString("/")
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.relativePath.substringAfterLast('/'))
            put(MediaStore.Downloads.MIME_TYPE, mimeType(file.relativePath))
            put(MediaStore.Downloads.RELATIVE_PATH, "$folders/")
            put(MediaStore.Downloads.IS_PENDING, 1)
            put(MediaStore.Downloads.DATE_ADDED, now / 1000)
            put(MediaStore.Downloads.DATE_MODIFIED, now / 1000)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore refused $folders/${file.relativePath.substringAfterLast('/')}")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("cannot open $uri")
            out.use { output -> file.source.inputStream().use { it.copyTo(output) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun exportLegacy(file: ExportFile, subfolder: String?): Uri {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("Below Android 10 the app must grant WRITE_EXTERNAL_STORAGE")
        }
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val base = subfolder?.let { File(downloads, it) } ?: downloads
        val target = File(base, file.relativePath)
        if (!target.canonicalPath.startsWith(downloads.canonicalPath + File.separator)) {
            throw IOException("refusing to write outside Download: $target")
        }
        target.parentFile?.let { parent -> if (!parent.isDirectory && !parent.mkdirs()) throw IOException("cannot create $parent") }
        file.source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
        val values = ContentValues().apply {
            put(MediaStore.Files.FileColumns.DATA, target.absolutePath)
            put(MediaStore.Files.FileColumns.MIME_TYPE, mimeType(file.relativePath))
            put(MediaStore.Files.FileColumns.DATE_ADDED, System.currentTimeMillis() / 1000)
        }
        val indexed = runCatching {
            context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
        }.getOrNull()
        return indexed ?: Uri.fromFile(target)
    }

    private fun mimeType(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
