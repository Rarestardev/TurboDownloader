package com.rarestardev.turbodownloader.engine

import android.content.Context
import android.net.Uri
import android.util.Log
import com.rarestardev.turbodownloader.storage.ChunkEntity
import com.rarestardev.turbodownloader.storage.DownloadDao
import com.rarestardev.turbodownloader.storage.DownloadEntity
import com.rarestardev.turbodownloader.utils.DownloadTempFiles
import com.rarestardev.turbodownloader.utils.MergeChunksHelper
import com.rarestardev.turbodownloader.utils.TurboConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

private const val ACCEPT_ENCODING = "Accept-Encoding"

/** Asks for the uncompressed representation, so sizes and validators match the byte ranges. */
private const val IDENTITY_ENCODING = "identity"

/**
 * Size and validators reported by the server for a URL (HEAD request).
 *
 * @property size `Content-Length`, or -1 when unknown.
 * @property etag `ETag` header, or null.
 * @property lastModified `Last-Modified` header, or null.
 */
data class RemoteFileInfo(
    val size: Long,
    val etag: String?,
    val lastModified: String?
)

/**
 * What the HEAD response says about a URL (library internal): [info] plus the headers and the
 * final URL used to choose a file name when the caller gave none (see
 * [com.rarestardev.turbodownloader.utils.FileNameResolver]).
 *
 * @property finalUrl URL of the response after redirects.
 */
internal data class RemoteHead(
    val info: RemoteFileInfo,
    val contentDisposition: String?,
    val contentType: String?,
    val finalUrl: String?
)

/**
 * Downloads one file as several byte-range chunks in parallel and merges them.
 *
 * Resume model (since 1.6.0):
 * - Progress lives in two places that are kept in sync: the `chunks` rows in Room and the
 *   `.part` files in [DownloadTempFiles.tempDir]. On every start the real `.part` length wins.
 * - Each chunk request asks for `Range: bytes={start + downloaded}-{end}` and sends `If-Range`
 *   with the stored ETag / Last-Modified, so a pause, a retry, a resume from FAILED or a resume
 *   after process death continues where it stopped.
 * - The answer is checked by [ResumeResponsePolicy]; a `200` is never appended blindly to a
 *   partially written chunk.
 * - A chunk is marked completed only when exactly its byte length is on disk.
 * - `.part` files are deleted only by a successful merge (or by a cancel in the manager).
 */
class ChunkDownloader(
    private val dao: DownloadDao,
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient()
) {

    /** Returns the `Content-Length` of [url] from a HEAD request, or -1 when unknown. */
    suspend fun getFileSize(url: String): Long = fetchRemoteInfo(url).size

    /**
     * Sends a HEAD request and returns the size plus the `ETag` / `Last-Modified` validators.
     * The validators are stored with the download and later sent back in `If-Range`.
     *
     * The request asks for `Accept-Encoding: identity`. Without it OkHttp asks for gzip, and
     * servers such as dl.google.com then report the size and `ETag` of the compressed
     * representation. The chunk requests (which carry `Range`) receive the uncompressed one, so
     * the planned size was wrong and `If-Range` never matched: the first chunk answered 200 and
     * the download failed with [RemoteFileChangedException].
     */
    suspend fun fetchRemoteInfo(url: String): RemoteFileInfo = fetchRemoteHead(url).info

    /**
     * Same HEAD request as [fetchRemoteInfo], also returning `Content-Disposition`,
     * `Content-Type` and the URL after redirects. Used to name a download whose caller gave
     * no file name (since 1.9.0).
     */
    internal suspend fun fetchRemoteHead(url: String): RemoteHead {
        val request = Request.Builder()
            .url(url)
            .head()
            .header(ACCEPT_ENCODING, IDENTITY_ENCODING)
            .build()
        client.newCall(request).execute().use { response ->
            return RemoteHead(
                info = RemoteFileInfo(
                    size = response.header("Content-Length")?.toLongOrNull() ?: -1,
                    etag = response.header("ETag"),
                    lastModified = response.header("Last-Modified")
                ),
                contentDisposition = response.header("Content-Disposition"),
                contentType = response.header("Content-Type"),
                finalUrl = response.request.url.toString()
            )
        }
    }

    /**
     * Downloads all missing bytes of [download] and merges the chunks.
     *
     * @return the merged file Uri, or null when [isPaused] stopped the transfer before every
     * chunk was complete. The `.part` files and chunk rows are kept in that case.
     * @throws IOException on network/HTTP errors (retryable) or a [NonRetryableDownloadException].
     * The partial data is kept in every error case, so a retry continues from it.
     */
    suspend fun download(
        download: DownloadEntity,
        mimeType: String = "*/*",
        onProgress: (Long) -> Unit,
        isPaused: () -> Boolean
    ): Uri? {
        val chunks = dao.getChunks(download.id).ifEmpty {
            createChunks(download)
        }

        val tempDir = DownloadTempFiles.tempDir(context, download.id)
        tempDir.mkdirs()

        val validators = ValidatorState(download.id, download.etag, download.lastModified)

        coroutineScope {
            chunks.map { chunk ->
                async(Dispatchers.IO) {
                    downloadChunk(download.url, chunk, tempDir, validators, onProgress, isPaused)
                }
            }.awaitAll()
        }

        val latestChunks = dao.getChunks(download.id)

        if (latestChunks.any { !it.isCompleted }) {
            if (isPaused()) return null
            throw IOException("Download stopped before all chunks were complete")
        }

        // MergeChunksHelper deletes the .part files only after the whole merge succeeded.
        return MergeChunksHelper.mergeChunkToDownloads(
            context = context,
            chunks = latestChunks,
            tempDir = tempDir,
            finalFileName = download.fileName,
            mimeType = mimeType,
            destinationSubfolder = download.destinationSubfolder
        ) ?: throw IOException("Merging chunks failed; partial files were kept for a retry")
    }

    private suspend fun createChunks(download: DownloadEntity): List<ChunkEntity> {
        val chunkSize = download.totalBytes / download.chunkCount

        val chunks = (0 until download.chunkCount).map { index ->
            val start = index * chunkSize
            val end =
                if (index == download.chunkCount - 1) download.totalBytes - 1 else (start + chunkSize - 1)

            ChunkEntity(
                downloadId = download.id,
                index = index,
                start = start,
                end = end,
                downloaded = 0,
                isCompleted = false
            )
        }

        chunks.forEach { dao.insertChunk(it) }
        return chunks
    }

    /**
     * Downloads the missing tail of one chunk.
     *
     * 1. Syncs the Room row with the real `.part` length (a larger file than the chunk is
     *    treated as corrupt and truncated to 0).
     * 2. Skips the request when the chunk is already full.
     * 3. Requests `Range: bytes={startByte}-{end}` (+ `If-Range`) and applies
     *    [ResumeResponsePolicy]: append on 206, truncate and restart only this chunk on a 200
     *    for a chunk that starts at byte 0, or fail clearly.
     * 4. Never writes more than the chunk length, and marks the chunk completed only when the
     *    full length is on disk; a short body throws so the retry loop resumes it.
     *
     * [onProgress] receives byte deltas. When a chunk is restarted it receives a negative delta
     * equal to the discarded bytes, so the total shown to the user stays correct.
     */
    private suspend fun downloadChunk(
        url: String,
        chunk: ChunkEntity,
        outputDir: File,
        validators: ValidatorState,
        onProgress: (Long) -> Unit,
        isPaused: () -> Boolean
    ) {
        if (chunk.isCompleted) return

        var current = chunk
        val chunkFile = DownloadTempFiles.chunkFile(outputDir, current.index)
        val expectedLength = if (current.end >= current.start) current.end - current.start + 1 else -1L

        if (chunkFile.exists()) {
            var realDownloaded = chunkFile.length()
            if (expectedLength >= 0 && realDownloaded > expectedLength) {
                Log.w(
                    TurboConstants.TURBO_DOWNLOADER_LOG,
                    "Chunk ${current.index} is larger than expected ($realDownloaded > $expectedLength), truncating it"
                )
                truncate(chunkFile, 0)
                realDownloaded = 0
            }
            if (realDownloaded != current.downloaded) {
                current = current.copy(downloaded = realDownloaded)
                dao.insertChunk(current)
            }
        } else {
            if (current.downloaded > 0) {
                Log.w(TurboConstants.TURBO_DOWNLOADER_LOG, "Chunk file missing for chunk ${current.index}, resetting to 0")
                current = current.copy(downloaded = 0, isCompleted = false)
                dao.insertChunk(current)
            }
        }

        if (expectedLength >= 0 && current.downloaded >= expectedLength) {
            dao.insertChunk(current.copy(isCompleted = true))
            return
        }

        val startByte = current.start + current.downloaded
        val rangeEnd = if (expectedLength >= 0) current.end.toString() else ""
        val ifRange = validators.ifRangeValue()
        val request = Request.Builder()
            .url(url)
            .addHeader("Range", "bytes=$startByte-$rangeEnd")
            // Same representation as the HEAD request (see fetchRemoteInfo).
            .header(ACCEPT_ENCODING, IDENTITY_ENCODING)
            .apply { if (ifRange != null) addHeader("If-Range", ifRange) }
            .build()

        client.newCall(request).execute().use { response ->
            val decision = ResumeResponsePolicy.decide(
                code = response.code,
                startByte = startByte,
                chunkStart = current.start,
                contentRangeStart = ResumeResponsePolicy.parseContentRangeStart(response.header("Content-Range")),
                storedValidator = ifRange,
                responseValidator = validators.sameKindFrom(response, ifRange)
            )

            when (decision) {
                ResumeResponsePolicy.Decision.Append -> validators.rememberFrom(response)

                ResumeResponsePolicy.Decision.RestartChunk -> {
                    Log.w(
                        TurboConstants.TURBO_DOWNLOADER_LOG,
                        "Server ignored Range for chunk ${current.index}; restarting only this chunk from its start"
                    )
                    if (current.downloaded > 0) onProgress(-current.downloaded)
                    truncate(chunkFile, 0)
                    current = current.copy(downloaded = 0, isCompleted = false)
                    dao.insertChunk(current)
                    validators.rememberFrom(response)
                }

                is ResumeResponsePolicy.Decision.RangeNotSupported ->
                    throw RangeNotSupportedException(decision.message)

                is ResumeResponsePolicy.Decision.RemoteChanged ->
                    throw RemoteFileChangedException(decision.message)

                is ResumeResponsePolicy.Decision.RetryableError ->
                    throw IOException(decision.message)

                is ResumeResponsePolicy.Decision.FatalError ->
                    throw NonRetryableDownloadException(decision.message)
            }

            val body = response.body
            FileOutputStream(chunkFile, true).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val remaining =
                            if (expectedLength >= 0) expectedLength - current.downloaded else Long.MAX_VALUE
                        if (remaining <= 0) break

                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read == -1) break

                        if (isPaused()) {
                            dao.insertChunk(current)
                            return
                        }

                        output.write(buffer, 0, read)
                        current = current.copy(downloaded = current.downloaded + read)
                        dao.insertChunk(current)
                        onProgress(read.toLong())
                    }
                }
            }
        }

        if (expectedLength >= 0 && current.downloaded < expectedLength) {
            dao.insertChunk(current)
            throw IOException(
                "Chunk ${current.index} ended early (${current.downloaded}/$expectedLength bytes); will resume"
            )
        }

        dao.insertChunk(current.copy(isCompleted = true))
    }

    /** Shrinks [file] to [length] bytes (creates it when missing). */
    private fun truncate(file: File, length: Long) {
        RandomAccessFile(file, "rw").use { it.setLength(length) }
    }

    /**
     * Shared, thread-safe view of the download's validators for all parallel chunks.
     * When the download has no validator yet (for example a row created by 1.5.x or a server
     * that sends none on HEAD), the first successful response fills it and saves it to Room.
     */
    private inner class ValidatorState(
        private val downloadId: String,
        @Volatile private var etag: String?,
        @Volatile private var lastModified: String?
    ) {
        /** Value for `If-Range`, see [ResumeResponsePolicy.ifRangeValue]. */
        fun ifRangeValue(): String? = ResumeResponsePolicy.ifRangeValue(etag, lastModified)

        /** Reads from [response] the same validator type that was sent in `If-Range`. */
        fun sameKindFrom(response: Response, sent: String?): String? = when {
            sent == null -> null
            sent == etag -> response.header("ETag")
            else -> response.header("Last-Modified")
        }

        /** Stores validators from [response] once, when none are known yet. */
        suspend fun rememberFrom(response: Response) {
            if (etag != null || lastModified != null) return
            val newEtag = response.header("ETag")
            val newLastModified = response.header("Last-Modified")
            if (newEtag == null && newLastModified == null) return
            val changed = synchronized(this) {
                if (etag != null || lastModified != null) {
                    false
                } else {
                    etag = newEtag
                    lastModified = newLastModified
                    true
                }
            }
            if (changed) dao.updateValidators(downloadId, newEtag, newLastModified)
        }
    }
}
