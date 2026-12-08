package com.rarestardev.turbodownloader.model

import com.rarestardev.turbodownloader.state.DownloadId

/**
 * One link of a batch passed to `TurboDownloader.startDownloads` or
 * `TurboDownloader.addAllToQueues` (since 1.7.0).
 *
 * @property url An absolute `http` or `https` URL. Surrounding whitespace is ignored.
 * @property fileName Optional output name. When null or blank the name is taken from the last
 * path segment of [url] (for example `S01E03.mkv`), or `file_<time>_<position>.<ext>` when the
 * URL has no usable segment. Names that repeat inside one batch get a `_2`, `_3`, … suffix.
 */
data class BatchDownloadItem(
    val url: String,
    val fileName: String? = null
)

/** Why one link of a batch was not saved (since 1.7.0). */
enum class BatchRejectReason {
    /** The URL was empty or only whitespace. */
    BLANK_URL,

    /** The URL is not an absolute `http`/`https` URL with a host. */
    INVALID_URL,

    /** The same URL already appears earlier in this batch; only the first one is kept. */
    DUPLICATE_URL,

    /** `startDownloads` found no usable network, so nothing in the batch was saved. */
    NO_NETWORK,

    /** Saving the row in the download database failed (`addAllToQueues` only). */
    STORAGE_ERROR
}

/** Outcome of one link of a batch, in the same position as the input list (since 1.7.0). */
sealed class BatchItemResult {
    /** Position of the link in the list that was passed in. */
    abstract val index: Int

    /** The link as it was passed in, trimmed. */
    abstract val url: String

    /**
     * The link was saved as its own download. Use [id] with `pause`, `resume`, `cancel` and
     * `downloadState()` exactly like an id returned by `startDownload`.
     */
    data class Accepted(
        override val index: Int,
        override val url: String,
        val id: DownloadId,
        val fileName: String
    ) : BatchItemResult()

    /** The link was skipped; nothing was saved for it. */
    data class Rejected(
        override val index: Int,
        override val url: String,
        val reason: BatchRejectReason
    ) : BatchItemResult()
}

/**
 * Result of `TurboDownloader.startDownloads` / `addAllToQueues` (since 1.7.0).
 * [items] has one entry per input link, in input order.
 */
data class BatchDownloadResult(val items: List<BatchItemResult>) {
    /** Links that became downloads, in input order. */
    val accepted: List<BatchItemResult.Accepted>
        get() = items.filterIsInstance<BatchItemResult.Accepted>()

    /** Links that were skipped, with their reason. */
    val rejected: List<BatchItemResult.Rejected>
        get() = items.filterIsInstance<BatchItemResult.Rejected>()

    /** Ids of the accepted links, in input order. */
    val ids: List<DownloadId>
        get() = accepted.map { it.id }

    /** True when every link was accepted (also true for an empty batch). */
    val allAccepted: Boolean
        get() = items.none { it is BatchItemResult.Rejected }
}
