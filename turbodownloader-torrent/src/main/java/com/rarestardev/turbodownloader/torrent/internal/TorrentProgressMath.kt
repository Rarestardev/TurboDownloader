package com.rarestardev.turbodownloader.torrent.internal

import com.rarestardev.turbodownloader.torrent.TorrentDownloadStatus

/** What libtorrent reports about a torrent, reduced to the values the status depends on. */
internal enum class EngineState { CHECKING, METADATA, DOWNLOADING, FINISHED, UNKNOWN }

/** Pure rules that turn libtorrent numbers into a [com.rarestardev.turbodownloader.torrent.TorrentState]. */
internal object TorrentProgressMath {

    /**
     * Status shown for a torrent. The persistent [phase] wins, then an error, then a user pause,
     * then what libtorrent is doing.
     */
    fun status(
        phase: RecordPhase,
        hasError: Boolean,
        paused: Boolean,
        engineState: EngineState
    ): TorrentDownloadStatus = when {
        phase == RecordPhase.COMPLETED -> TorrentDownloadStatus.COMPLETED
        phase == RecordPhase.SAVING -> TorrentDownloadStatus.SAVING
        hasError -> TorrentDownloadStatus.FAILED
        paused -> TorrentDownloadStatus.PAUSED
        engineState == EngineState.CHECKING -> TorrentDownloadStatus.CHECKING
        engineState == EngineState.METADATA -> TorrentDownloadStatus.METADATA
        engineState == EngineState.FINISHED -> TorrentDownloadStatus.SAVING
        else -> TorrentDownloadStatus.DOWNLOADING
    }

    /** Remaining time in milliseconds, or 0 when it cannot be estimated. */
    fun remainingMillis(totalBytes: Long, doneBytes: Long, bytesPerSecond: Long): Long {
        if (totalBytes <= 0 || bytesPerSecond <= 0) return 0L
        val left = (totalBytes - doneBytes).coerceAtLeast(0)
        return left * 1000 / bytesPerSecond
    }

    /**
     * Per-file selection for libtorrent: true for every file in [selected], or for all files when
     * [selected] is null. Indexes outside the torrent are ignored.
     *
     * @throws IllegalArgumentException when [selected] keeps no file of the torrent.
     */
    fun wantedFiles(fileCount: Int, selected: List<Int>?): BooleanArray {
        if (selected == null) return BooleanArray(fileCount) { true }
        val wanted = BooleanArray(fileCount)
        selected.forEach { index -> if (index in 0 until fileCount) wanted[index] = true }
        require(wanted.any { it }) { "No file of the torrent is selected" }
        return wanted
    }

    /** Lowercase, validated torrent id, or null when [id] is not 40 hex characters. */
    fun normalizeId(id: String): String? {
        val value = id.trim().lowercase()
        return if (value.length == 40 && value.all { it in '0'..'9' || it in 'a'..'f' }) value else null
    }
}
