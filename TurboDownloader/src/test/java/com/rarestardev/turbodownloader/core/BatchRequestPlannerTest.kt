package com.rarestardev.turbodownloader.core

import com.rarestardev.turbodownloader.core.BatchRequestPlanner.Planned
import com.rarestardev.turbodownloader.model.BatchDownloadItem
import com.rarestardev.turbodownloader.model.BatchDownloadResult
import com.rarestardev.turbodownloader.model.BatchItemResult
import com.rarestardev.turbodownloader.model.BatchRejectReason
import com.rarestardev.turbodownloader.state.DownloadId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchRequestPlannerTest {

    private val fallback: (Int, String) -> String = { index, ext ->
        if (ext.isEmpty()) "file_${index + 1}" else "file_${index + 1}.$ext"
    }

    private fun plan(vararg items: BatchDownloadItem) =
        BatchRequestPlanner.plan(items.toList(), fallback)

    private fun urls(vararg urls: String) = plan(*urls.map { BatchDownloadItem(it) }.toTypedArray())

    private fun valid(p: Planned) = p as Planned.Valid
    private fun invalid(p: Planned) = p as Planned.Invalid

    @Test
    fun emptyList_planIsEmpty() {
        assertTrue(BatchRequestPlanner.plan(emptyList(), fallback).isEmpty())
    }

    @Test
    fun seasonOfEpisodes_allValid_inOrder_withNamesFromUrl() {
        val result = urls(
            "https://cdn.example.com/show/s01/S01E01.mkv",
            "https://cdn.example.com/show/s01/S01E02.mkv",
            "https://cdn.example.com/show/s01/S01E03.mkv"
        )
        assertEquals(listOf(0, 1, 2), result.map { it.index })
        assertEquals(
            listOf("S01E01.mkv", "S01E02.mkv", "S01E03.mkv"),
            result.map { valid(it).fileName }
        )
    }

    @Test
    fun blankUrls_areRejected_andOthersKept() {
        val result = urls("", "   ", "https://a.example/x.mp4")
        assertEquals(BatchRejectReason.BLANK_URL, invalid(result[0]).reason)
        assertEquals(BatchRejectReason.BLANK_URL, invalid(result[1]).reason)
        assertEquals("x.mp4", valid(result[2]).fileName)
    }

    @Test
    fun malformedOrNonHttpUrls_areInvalid() {
        val result = urls(
            "not a url",
            "ftp://example.com/a.zip",
            "https://",
            "example.com/a.zip",
            "magnet:?xt=urn:btih:abc",
            "http://example.com/ok.zip"
        )
        result.take(5).forEach { assertEquals(BatchRejectReason.INVALID_URL, invalid(it).reason) }
        assertEquals("ok.zip", valid(result[5]).fileName)
    }

    @Test
    fun urlsAreTrimmed() {
        val result = urls("  https://a.example/ep1.mp4 \n")
        assertEquals("https://a.example/ep1.mp4", result[0].url)
        assertEquals("ep1.mp4", valid(result[0]).fileName)
    }

    @Test
    fun duplicateUrls_keepFirst_rejectLater_evenWithDifferentCaseHostOrSpaces() {
        val result = urls(
            "https://cdn.example.com/a/ep1.mp4",
            "https://cdn.example.com/a/ep2.mp4",
            " HTTPS://CDN.EXAMPLE.COM/a/ep1.mp4 ",
            "https://cdn.example.com:443/a/ep2.mp4"
        )
        assertTrue(result[0] is Planned.Valid)
        assertTrue(result[1] is Planned.Valid)
        assertEquals(BatchRejectReason.DUPLICATE_URL, invalid(result[2]).reason)
        assertEquals(BatchRejectReason.DUPLICATE_URL, invalid(result[3]).reason)
    }

    @Test
    fun differentQueries_areDifferentUrls() {
        val result = urls(
            "https://a.example/get?ep=1",
            "https://a.example/get?ep=2"
        )
        assertTrue(result.all { it is Planned.Valid })
        // No extension in the path: fallback names, unique per position.
        assertEquals(listOf("file_1", "file_2"), result.map { valid(it).fileName })
    }

    @Test
    fun explicitFileName_wins_andIsTrimmedAndSanitized() {
        val result = plan(
            BatchDownloadItem("https://a.example/raw.bin", "  Episode 1.mp4 "),
            BatchDownloadItem("https://a.example/raw2.bin", "a/b:c*?.mp4"),
            BatchDownloadItem("https://a.example/raw3.bin", "   ")
        )
        assertEquals("Episode 1.mp4", valid(result[0]).fileName)
        assertEquals("a_b_c__.mp4", valid(result[1]).fileName)
        assertEquals("raw3.bin", valid(result[2]).fileName)
    }

    @Test
    fun nameFromUrl_isDecoded_ignoresQuery_andUsesLastNonEmptySegment() {
        val result = urls(
            "https://a.example/show/My%20Show%20E01.mkv?token=abc",
            "https://a.example/show/E02.mkv/"
        )
        assertEquals("My Show E01.mkv", valid(result[0]).fileName)
        assertEquals("E02.mkv", valid(result[1]).fileName)
    }

    @Test
    fun noUsableSegment_usesFallback_withExtensionWhenKnown() {
        val result = urls(
            "https://a.example/",
            "https://a.example/download",
            "https://a.example/.hidden"
        )
        assertEquals("file_1", valid(result[0]).fileName)
        assertEquals("file_2", valid(result[1]).fileName)
        assertEquals("file_3", valid(result[2]).fileName)
    }

    @Test
    fun repeatedNames_getNumberedSuffix_caseInsensitive() {
        val result = plan(
            BatchDownloadItem("https://a.example/1/video.mp4"),
            BatchDownloadItem("https://a.example/2/video.mp4"),
            BatchDownloadItem("https://a.example/3/VIDEO.mp4"),
            BatchDownloadItem("https://a.example/4/x.bin", "video_2.mp4"),
            BatchDownloadItem("https://a.example/5/readme", "notes"),
            BatchDownloadItem("https://a.example/6/readme", "notes")
        )
        assertEquals(
            listOf("video.mp4", "video_2.mp4", "VIDEO_3.mp4", "video_2_2.mp4", "notes", "notes_2"),
            result.map { valid(it).fileName }
        )
    }

    @Test
    fun mixedBatch_partialFailure_keepsIndexesAndOrder() {
        val result = urls(
            "https://a.example/e1.mp4",
            "bad",
            "https://a.example/e1.mp4",
            "",
            "https://a.example/e2.mp4"
        )
        assertEquals(listOf(0, 1, 2, 3, 4), result.map { it.index })
        assertTrue(result[0] is Planned.Valid)
        assertEquals(BatchRejectReason.INVALID_URL, invalid(result[1]).reason)
        assertEquals(BatchRejectReason.DUPLICATE_URL, invalid(result[2]).reason)
        assertEquals(BatchRejectReason.BLANK_URL, invalid(result[3]).reason)
        assertEquals("e2.mp4", valid(result[4]).fileName)
    }

    @Test
    fun batchDownloadResult_helpers() {
        val result = BatchDownloadResult(
            listOf(
                BatchItemResult.Accepted(0, "u0", DownloadId("a"), "e1.mp4"),
                BatchItemResult.Rejected(1, "u1", BatchRejectReason.INVALID_URL),
                BatchItemResult.Accepted(2, "u2", DownloadId("b"), "e2.mp4")
            )
        )
        assertEquals(listOf(DownloadId("a"), DownloadId("b")), result.ids)
        assertEquals(listOf(1), result.rejected.map { it.index })
        assertEquals(2, result.accepted.size)
        assertFalse(result.allAccepted)
        assertTrue(BatchDownloadResult(emptyList()).allAccepted)
    }

    @Test
    fun destinationSubfolder_isCleanedPerItem_andNullByDefault() {
        val result = plan(
            BatchDownloadItem("https://a.example/1.mkv"),
            BatchDownloadItem("https://a.example/2.mkv", null, " روناک فیلم \\ Silo/ "),
            BatchDownloadItem("https://a.example/3.mkv", null, "../etc"),
            BatchDownloadItem("https://a.example/4.mkv", null, "   ")
        )
        assertEquals(null, valid(result[0]).destinationSubfolder)
        assertEquals("روناک فیلم/Silo", valid(result[1]).destinationSubfolder)
        assertEquals(null, valid(result[2]).destinationSubfolder)
        assertTrue(valid(result[2]).subfolderNote != null)
        assertEquals(null, valid(result[3]).destinationSubfolder)
    }

    @Test
    fun sameName_inDifferentFolders_isKept_butRepeatsInsideOneFolderAreNumbered() {
        val result = plan(
            BatchDownloadItem("https://a.example/s1/E01.mkv", null, "Show/S1"),
            BatchDownloadItem("https://a.example/s2/E01.mkv", null, "Show/S2"),
            BatchDownloadItem("https://a.example/s1b/E01.mkv", null, "show/s1"),
            BatchDownloadItem("https://a.example/root/E01.mkv"),
            BatchDownloadItem("https://a.example/root2/E01.mkv")
        )
        assertEquals(
            listOf("E01.mkv", "E01.mkv", "E01_2.mkv", "E01.mkv", "E01_2.mkv"),
            result.map { valid(it).fileName }
        )
    }

    @Test
    fun batchDownloadItem_twoArgumentCall_stillCompiles_andHasNoSubfolder() {
        val item = BatchDownloadItem("https://a.example/x.mp4", "x.mp4")
        assertEquals(null, item.destinationSubfolder)
        assertEquals("x.mp4", item.fileName)
    }
}
