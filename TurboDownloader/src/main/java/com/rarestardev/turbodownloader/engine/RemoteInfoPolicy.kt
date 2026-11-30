package com.rarestardev.turbodownloader.engine

/**
 * Pure rules for the HEAD lookup (size + `ETag` / `Last-Modified`) of a download (since 1.6.0).
 * No Android or network dependency, so it is unit tested.
 *
 * `startDownload` / `addToQueues` send a HEAD request before the download row is saved. That
 * request can fail (no route, DNS, TLS, cleartext blocked by the network security policy, a
 * server that rejects HEAD). Before 1.6.0 the exception escaped from a library coroutine and
 * crashed the host app. Now:
 *
 * - The row is saved with [UNKNOWN] (size -1, no validators) and the download goes on.
 * - When the transfer starts, [needsLookup] is true (size unknown and no chunk rows yet), so
 *   the HEAD request is sent again inside the retry loop. A failure there is a normal retryable
 *   error: backoff, then FAILED with a Resume button, never a crash.
 * - The chunk count is clamped with [chunkCountFor] once the size is known.
 */
internal object RemoteInfoPolicy {

    /** Remote info used when the HEAD request failed: size unknown, no validators. */
    val UNKNOWN = RemoteFileInfo(size = -1, etag = null, lastModified = null)

    /**
     * True when the transfer must look the remote file up before the chunks are created:
     * the size is unknown and no chunk rows exist yet. Once chunks exist their ranges are fixed,
     * so they are never re-planned.
     */
    fun needsLookup(totalBytes: Long, hasChunks: Boolean): Boolean =
        totalBytes <= 0 && !hasChunks

    /**
     * Number of chunks for a file of [sizeBytes]: [requested] clamped to at least 1 and at most
     * the size, so every chunk has at least one byte. An unknown size (<= 0) keeps [requested]
     * (at least 1).
     */
    fun chunkCountFor(requested: Int, sizeBytes: Long): Int {
        val atLeastOne = requested.coerceAtLeast(1)
        if (sizeBytes <= 0) return atLeastOne
        return if (sizeBytes < atLeastOne) sizeBytes.toInt() else atLeastOne
    }
}
