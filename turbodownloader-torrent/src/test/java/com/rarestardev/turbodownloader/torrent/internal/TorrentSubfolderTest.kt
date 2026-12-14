package com.rarestardev.turbodownloader.torrent.internal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentSubfolderTest {

    @Test
    fun keepsTorrentFoldersButNeverEscapes() {
        assertEquals("Show/Season 1/E01.mkv", TorrentSubfolder.safeRelativePath("Show/Season 1/E01.mkv", "f"))
        assertEquals("Show/E01.mkv", TorrentSubfolder.safeRelativePath("../Show/./E01.mkv", "f"))
        assertEquals("etc/passwd", TorrentSubfolder.safeRelativePath("/etc/passwd", "f"))
        assertEquals("a/b_c.txt", TorrentSubfolder.safeRelativePath("a\\b:c.txt", "f"))
        assertEquals("فیلم/قسمت ۱.mkv", TorrentSubfolder.safeRelativePath("فیلم/قسمت ۱.mkv", "f"))
        assertEquals("file_3", TorrentSubfolder.safeRelativePath("../..", "file_3"))
    }

    @Test
    fun destinationSubfolderUsesTheCoreRules() {
        assertEquals("روناک فیلم/Linux", TorrentSubfolder.valueOf(" روناک فیلم // Linux/ "))
        assertNull(TorrentSubfolder.valueOf("/sdcard/Download"))
        assertNull(TorrentSubfolder.valueOf("a/../b"))
        assertNull(TorrentSubfolder.valueOf(null))
    }
}
