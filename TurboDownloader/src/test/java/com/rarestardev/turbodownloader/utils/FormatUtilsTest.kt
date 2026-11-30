package com.rarestardev.turbodownloader.utils

import org.junit.Assert.assertEquals
import org.junit.Test

/** Unit tests for the size/speed formatting used in notifications (added in 1.6.0). */
class FormatUtilsTest {

    @Test
    fun `formatBytes picks a binary unit`() {
        assertEquals("0 B", FormatUtils.formatBytes(0))
        assertEquals("512 B", FormatUtils.formatBytes(512))
        assertEquals("1.5 KB", FormatUtils.formatBytes(1536))
        assertEquals("120.5 MB", FormatUtils.formatBytes((120.5 * 1024 * 1024).toLong()))
        assertEquals("1.20 GB", FormatUtils.formatBytes((1.2 * 1024 * 1024 * 1024).toLong()))
        assertEquals("2.00 TB", FormatUtils.formatBytes(2L * 1024 * 1024 * 1024 * 1024))
    }

    @Test
    fun `formatBytes marks unknown sizes`() {
        assertEquals("?", FormatUtils.formatBytes(-1))
    }

    @Test
    fun `speed and progress text`() {
        assertEquals("0 B/s", FormatUtils.formatBytesPerSecond(0))
        assertEquals("2.3 MB/s", FormatUtils.formatBytesPerSecond((2.3 * 1024 * 1024).toLong()))
        assertEquals("1.0 MB / 2.0 MB", FormatUtils.formatProgressBytes(1024 * 1024, 2 * 1024 * 1024))
        assertEquals("1.0 MB", FormatUtils.formatProgressBytes(1024 * 1024, -1))
    }
}
