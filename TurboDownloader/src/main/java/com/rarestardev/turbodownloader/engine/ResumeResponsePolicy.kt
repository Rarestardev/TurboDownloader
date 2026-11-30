package com.rarestardev.turbodownloader.engine

/**
 * Pure decision logic for the HTTP answer to one chunk request. It has no Android or network
 * dependency so it can be unit tested.
 *
 * Every chunk request carries `Range: bytes={startByte}-{end}` and, when a validator is known,
 * `If-Range: {ETag or Last-Modified}`. Rules:
 *
 * - **206** with a `Content-Range` that starts at `startByte` (or without `Content-Range`):
 *   append to the existing `.part` file ([Decision.Append]).
 * - **206** with a different start: retryable error ([Decision.RetryableError]).
 * - **200** and the response validator differs from the stored one: the file changed on the
 *   server ([Decision.RemoteChanged]).
 * - **200** for a chunk that starts at byte 0: the server ignored the range. Truncate only this
 *   chunk's `.part` and read it again from its start ([Decision.RestartChunk]).
 * - **200** for a chunk that starts after byte 0: the body cannot be mapped to this chunk, so the
 *   download fails with a clear error ([Decision.RangeNotSupported]). This is the safe choice:
 *   nothing wrong is written to disk.
 * - **416**: the requested range no longer exists, treated as a changed file.
 * - **408, 429, 5xx**: retryable. Other codes: not retryable.
 */
internal object ResumeResponsePolicy {

    sealed class Decision {
        /** Append the body to the existing `.part` file. */
        object Append : Decision()

        /** Truncate this chunk's `.part` file and write the body from the chunk start. */
        object RestartChunk : Decision()

        /** Fail with [RangeNotSupportedException]. */
        data class RangeNotSupported(val message: String) : Decision()

        /** Fail with [RemoteFileChangedException]. */
        data class RemoteChanged(val message: String) : Decision()

        /** Throw a normal IOException so the retry/backoff loop tries again. */
        data class RetryableError(val message: String) : Decision()

        /** Fail with [NonRetryableDownloadException]. */
        data class FatalError(val message: String) : Decision()
    }

    /**
     * @param code HTTP status code of the response.
     * @param startByte first byte requested (chunk start + bytes already on disk).
     * @param chunkStart first byte of the chunk in the whole file.
     * @param contentRangeStart start parsed from `Content-Range`, or null when absent.
     * @param storedValidator ETag / Last-Modified saved in Room for this download, or null.
     * @param responseValidator the same kind of validator read from this response, or null.
     */
    fun decide(
        code: Int,
        startByte: Long,
        chunkStart: Long,
        contentRangeStart: Long?,
        storedValidator: String?,
        responseValidator: String?
    ): Decision = when {
        code == 206 -> if (contentRangeStart == null || contentRangeStart == startByte) {
            Decision.Append
        } else {
            Decision.RetryableError(
                "Server returned Content-Range starting at $contentRangeStart, expected $startByte"
            )
        }

        code == 200 && storedValidator != null && responseValidator != null &&
                storedValidator != responseValidator -> Decision.RemoteChanged(
            "Remote file changed (validator $storedValidator -> $responseValidator); cancel and download again"
        )

        code == 200 && chunkStart == 0L -> Decision.RestartChunk

        code == 200 -> Decision.RangeNotSupported(
            "Server ignored the Range header (HTTP 200) for a chunk starting at byte $chunkStart; " +
                    "use a single thread for this URL"
        )

        code == 416 -> Decision.RemoteChanged(
            "Requested range bytes=$startByte- is not satisfiable (HTTP 416); the remote file changed"
        )

        code == 408 || code == 429 || code in 500..599 -> Decision.RetryableError("HTTP $code")

        else -> Decision.FatalError("HTTP $code")
    }

    /**
     * Parses the start offset of a `Content-Range: bytes {start}-{end}/{total}` header.
     * Returns null when the header is missing or malformed.
     */
    fun parseContentRangeStart(header: String?): Long? {
        if (header == null) return null
        val spec = header.trim().removePrefix("bytes").trim()
        return spec.substringBefore('-', "").trim().toLongOrNull()
    }

    /**
     * Picks the value for the `If-Range` header. A strong ETag is preferred. Weak ETags
     * (`W/"..."`) are not allowed in `If-Range` (RFC 9110), so then `Last-Modified` is used.
     * Returns null when no usable validator exists; the request is then sent without `If-Range`.
     */
    fun ifRangeValue(etag: String?, lastModified: String?): String? = when {
        !etag.isNullOrBlank() && !etag.startsWith("W/") -> etag
        !lastModified.isNullOrBlank() -> lastModified
        else -> null
    }
}
