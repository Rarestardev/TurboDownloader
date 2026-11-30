package com.rarestardev.turbodownloader.engine

import java.io.IOException

/**
 * Base type for download errors that an automatic retry cannot fix.
 *
 * When one of these reaches [com.rarestardev.turbodownloader.core.DownloadManager], the
 * download goes straight to FAILED without waiting for the remaining retry attempts. The
 * `.part` files are still kept; the host can show the error from
 * [com.rarestardev.turbodownloader.state.DownloadState.Failed.error] and let the user cancel.
 */
open class NonRetryableDownloadException(message: String) : IOException(message)

/**
 * The server answered a ranged request for a chunk that does not begin at byte 0 with a full
 * `200 OK` body. That body starts at byte 0 of the file, so it cannot be mapped to this chunk
 * without downloading and throwing away everything before it. The download fails instead of
 * writing wrong bytes into the chunk.
 */
class RangeNotSupportedException(message: String) : NonRetryableDownloadException(message)

/**
 * The remote file changed since the download started: the `ETag` / `Last-Modified` that came
 * back differs from the stored one (the `If-Range` check failed), or the server reported the
 * requested range as no longer satisfiable (HTTP 416). Mixing old and new bytes would corrupt
 * the result, so the download fails. Cancel it and start it again to fetch the new file.
 */
class RemoteFileChangedException(message: String) : NonRetryableDownloadException(message)
