package com.rarestardev.turbodownloader.model

import com.rarestardev.turbodownloader.state.DownloadId

/**
 * One link of a batch passed to `TurboDownloader.startDownloads` or
 * `TurboDownloader.addAllToQueues` (since 1.7.0).
 *
 * @property url An absolute `http` or `https` URL. Surrounding whitespace is ignored.
 * @property fileName Optional output name. When null or blank the name is taken from the last
 * path segment of [url] (for example `S01E03.mkv`), or `file_<time>_<position>.<ext>` when the
 * URL has no usable segment. Names that repeat inside one folder of one batch get a `_2`,
 * `_3`, … suffix.
 * @property destinationSubfolder Optional folder inside the public `Download` folder for this
 * file (since 1.8.0), for example `روناک فیلم/Silo` → `Download/روناک فیلم/Silo/<fileName>`.
 * Null or blank means the `Download` root (as before 1.8.0), or the batch folder when one is
 * passed to `startDownloads(items, destinationSubfolder)` / `addAllToQueues(items, destinationSubfolder)`.
 * The value is relative to `Download`: separators are normalized, segments trimmed, characters
 * that are not allowed in folder names replaced with `_`; an absolute path or a `..` segment
 * is rejected and the file is saved in the `Download` root.
 */
data class BatchDownloadItem(
    val url: String,
    val fileName: String? = null,
    val destinationSubfolder: String? = null
) {
    /** Keeps the 1.7.0 JVM constructors (binary compatibility). */
    @Deprecated("Kept for binary compatibility with 1.7.0", level = DeprecationLevel.HIDDEN)
    constructor(url: String, fileName: String? = null) : this(url, fileName, null)

    /**
     * Item for [url] with the file name taken from the URL and no subfolder (since 1.9.0). It
     * gives Java callers a one-argument constructor.
     */
    constructor(url: String) : this(url, null, null)
}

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
        /** Id of the new download. */
        val id: DownloadId,
        /** Final file name used for the download, after naming rules were applied. */
        val fileName: String
    ) : BatchItemResult() {
        /** String form of [id] (since 1.9.0); use it from Java, where [id] cannot be read. */
        val idValue: String
            get() = id.value
    }

    /** The link was skipped; nothing was saved for it. */
    data class Rejected(
        override val index: Int,
        override val url: String,
        /** Why the link was skipped. */
        val reason: BatchRejectReason
    ) : BatchItemResult()
}

/**
 * Result of `TurboDownloader.startDownloads` / `addAllToQueues` (since 1.7.0).
 * [items] has one entry per input link, in input order.
 *
 * @property items one result per input link, in input order.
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

    /** String forms of [ids], in input order (since 1.9.0); use it from Java. */
    val idValues: List<String>
        get() = accepted.map { it.id.value }

    /** True when every link was accepted (also true for an empty batch). */
    val allAccepted: Boolean
        get() = items.none { it is BatchItemResult.Rejected }
}
