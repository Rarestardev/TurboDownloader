package com.rarestardev.turbodownloader.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DestinationSubfolderTest {

    private fun value(raw: String?) = DestinationSubfolder.normalize(raw).value

    @Test
    fun nullOrBlank_meansDownloadRoot_withoutNote() {
        listOf(null, "", "   ", "\t").forEach { raw ->
            val n = DestinationSubfolder.normalize(raw)
            assertNull(n.value)
            assertNull(n.note)
        }
    }

    @Test
    fun persianFolderNames_areKeptAsIs() {
        val n = DestinationSubfolder.normalize("روناک فیلم/Silo")
        assertEquals("روناک فیلم/Silo", n.value)
        assertNull(n.note)
        // Zero-width non-joiner (common in Persian) is kept.
        assertEquals("می\u200Cخواهم", value("می\u200Cخواهم"))
    }

    @Test
    fun separators_areNormalized_andSegmentsTrimmed() {
        assertEquals("روناک فیلم/Silo", value("  روناک فیلم  \\  Silo  "))
        assertEquals("a/b/c", value("a//b///c/"))
        assertEquals("a/b", value("a/./b"))
        assertEquals("Season 1", value(" Season 1 "))
    }

    @Test
    fun absolutePaths_andUrls_areRejected() {
        listOf(
            "/sdcard/Download/x",
            "\\x\\y",
            "\\\\server\\share",
            "C:\\Users\\x",
            "c:/x",
            "file:///sdcard/x",
            "content://media/x"
        ).forEach { raw ->
            val n = DestinationSubfolder.normalize(raw)
            assertNull(raw, n.value)
            assertNotNull(raw, n.note)
        }
    }

    @Test
    fun parentSegments_areRejected() {
        listOf("..", "../x", "a/../b", "a/..", " .. /x", "a\\..\\b").forEach { raw ->
            val n = DestinationSubfolder.normalize(raw)
            assertNull(raw, n.value)
            assertNotNull(raw, n.note)
        }
    }

    @Test
    fun forbiddenCharacters_areReplaced() {
        val n = DestinationSubfolder.normalize("a:b*c?d\"e<f>g|h/x\u0000y")
        assertEquals("a_b_c_d_e_f_g_h/x_y", n.value)
        assertNotNull(n.note)
    }

    @Test
    fun onlyEmptySegments_meansDownloadRoot() {
        val n = DestinationSubfolder.normalize(" / . / ")
        // A leading "/" is an absolute path.
        assertNull(n.value)
        assertNull(value("./."))
    }

    @Test
    fun dotsInsideNames_areFine() {
        assertEquals("v1.2/...", value("v1.2/..."))
    }

    @Test
    fun longSegments_areShortenedOnACharacterBoundary() {
        val long = "ف".repeat(200) // 400 UTF-8 bytes
        val result = value(long)!!
        assert(result.toByteArray(Charsets.UTF_8).size <= DestinationSubfolder.MAX_SEGMENT_BYTES)
        assertEquals(127, result.length)
    }
}
