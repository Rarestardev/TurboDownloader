package com.rarestardev.turbodownloader.storage

import com.rarestardev.turbodownloader.state.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure-function tests for the v1 -> v2 `downloads.status` mapping used by
 * [DownloadDatabase.MIGRATION_1_2].
 */
class DownloadStatusLegacyMapperTest {

    @Test
    fun `integer ordinals map to enum names in declaration order`() {
        DownloadStatus.values().forEach { status ->
            assertEquals(status.name, DownloadStatusLegacyMapper.toEnumName(status.ordinal.toString()))
        }
        assertEquals("IDLE", DownloadStatusLegacyMapper.toEnumName("0"))
        assertEquals("COMPLETED", DownloadStatusLegacyMapper.toEnumName("1"))
        assertEquals("CANCELLED", DownloadStatusLegacyMapper.toEnumName("2"))
        assertEquals("PAUSED", DownloadStatusLegacyMapper.toEnumName("3"))
        assertEquals("RUNNING", DownloadStatusLegacyMapper.toEnumName("4"))
        assertEquals("FAILED", DownloadStatusLegacyMapper.toEnumName("5"))
        assertEquals("QUEUED", DownloadStatusLegacyMapper.toEnumName("6"))
    }

    @Test
    fun `existing enum names are left unchanged`() {
        DownloadStatus.values().forEach { status ->
            assertEquals(status.name, DownloadStatusLegacyMapper.toEnumName(status.name))
        }
    }

    @Test
    fun `unknown values are left unchanged`() {
        assertEquals("7", DownloadStatusLegacyMapper.toEnumName("7"))
        assertEquals("-1", DownloadStatusLegacyMapper.toEnumName("-1"))
        assertEquals("UNKNOWN", DownloadStatusLegacyMapper.toEnumName("UNKNOWN"))
        assertEquals("", DownloadStatusLegacyMapper.toEnumName(""))
    }

    @Test
    fun `SQL CASE covers every ordinal and keeps unknown values`() {
        val sql = DownloadStatusLegacyMapper.statusCaseSql()
        DownloadStatus.values().forEach { status ->
            assertEquals(true, sql.contains("WHEN '${status.ordinal}' THEN '${status.name}'"))
        }
        assertEquals(true, sql.contains("ELSE `status` END"))
        assertEquals(true, sql.startsWith("CASE `status` "))
    }
}
