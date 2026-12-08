package com.rarestardev.turbodownloader.model

/**
 * @property destinationSubfolder Folder inside the public `Download` folder that receives the
 * finished file (since 1.8.0), for example `روناک فیلم/Silo`. Null means the `Download` root.
 * The library stores the cleaned value (see `TurboDownloader.startDownload`).
 */
data class DownloadRequest(
    val uri: String,
    val fileName: String,
    val threadCount: Int = 4,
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
