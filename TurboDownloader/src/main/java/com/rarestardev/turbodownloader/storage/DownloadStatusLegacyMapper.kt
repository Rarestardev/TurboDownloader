package com.rarestardev.turbodownloader.storage

import com.rarestardev.turbodownloader.state.DownloadStatus

/**
 * Maps a v1 `downloads.status` cell to the TEXT [DownloadStatus] name used from v2 on.
 *
 * Room without a TypeConverter stored the enum as an INTEGER ordinal. Those values
 * may appear as `"0"`..`"6"` when read as text. Names already stored as text are
 * returned unchanged. [statusCaseSql] is the SQLite form of the same mapping,
 * used by [DownloadDatabase.MIGRATION_1_2]; in SQLite, `WHEN '0'` also matches
 * an INTEGER `0`.
 *
 * Ordinals follow the enum declaration order at 1.2.1 (unchanged through 1.6.2):
 * IDLE, COMPLETED, CANCELLED, PAUSED, RUNNING, FAILED, QUEUED.
 */
internal object DownloadStatusLegacyMapper {

    fun toEnumName(raw: String): String {
        val ordinal = raw.toIntOrNull()
        if (ordinal != null) {
            val values = DownloadStatus.values()
            if (ordinal in values.indices) return values[ordinal].name
        }
        return raw
    }

    /**
     * SQLite `CASE` expression that applies [toEnumName] to a column.
     */
    fun statusCaseSql(column: String = "status"): String {
        val whenClauses = DownloadStatus.values().joinToString(separator = " ") { status ->
            "WHEN '${status.ordinal}' THEN '${status.name}'"
        }
        return "CASE `$column` $whenClauses ELSE `$column` END"
    }
}
