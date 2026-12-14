package com.rarestardev.turbodownloader.model

/**
 * One download as it is handed to the internal [com.rarestardev.turbodownloader.core.DownloadManager].
 * Apps normally do not build it: `TurboDownloader.startDownload` and `addToQueues` create it.
 *
 * @property destinationSubfolder Folder inside the public `Download` folder that receives the
 * finished file (since 1.8.0), for example `روناک فیلم/Silo`. Null means the `Download` root.
 * The library stores the cleaned value (see `TurboDownloader.startDownload`).
 */
data class DownloadRequest(
    /** Absolute `http` or `https` URL of the file. */
    val uri: String,
    /** Name of the saved file. */
    val fileName: String,
    /** Number of chunks downloaded in parallel (1 to 16). */
    val threadCount: Int = 4,
    /** When true the chunk count is chosen from the file size instead of [threadCount]. */
    val autoThreading: Boolean = false,
    val destinationSubfolder: String? = null
) {
    /** Keeps the 1.7.0 JVM constructors (binary compatibility). */
    @Deprecated("Kept for binary compatibility with 1.7.0", level = DeprecationLevel.HIDDEN)
    constructor(
        uri: String,
        fileName: String,
        threadCount: Int = 4,
        autoThreading: Boolean = false
    ) : this(uri, fileName, threadCount, autoThreading, null)
}
