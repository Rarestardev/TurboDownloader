package com.rarestardev.turbodownloader.torrent.internal

import com.rarestardev.turbodownloader.torrent.TorrentDownloadStatus
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentProgressMathTest {

    @Test
    fun phaseWinsOverEverything() {
        assertEquals(
            TorrentDownloadStatus.COMPLETED,
            TorrentProgressMath.status(RecordPhase.COMPLETED, true, true, EngineState.CHECKING)
        )
        assertEquals(
            TorrentDownloadStatus.SAVING,
            TorrentProgressMath.status(RecordPhase.SAVING, true, true, EngineState.DOWNLOADING)
        )
    }

    @Test
    fun errorThenPauseThenEngineState() {
        assertEquals(TorrentDownloadStatus.FAILED, TorrentProgressMath.status(RecordPhase.ACTIVE, true, true, EngineState.DOWNLOADING))
        assertEquals(TorrentDownloadStatus.PAUSED, TorrentProgressMath.status(RecordPhase.ACTIVE, false, true, EngineState.DOWNLOADING))
        assertEquals(TorrentDownloadStatus.CHECKING, TorrentProgressMath.status(RecordPhase.ACTIVE, false, false, EngineState.CHECKING))
        assertEquals(TorrentDownloadStatus.METADATA, TorrentProgressMath.status(RecordPhase.ACTIVE, false, false, EngineState.METADATA))
        assertEquals(TorrentDownloadStatus.SAVING, TorrentProgressMath.status(RecordPhase.ACTIVE, false, false, EngineState.FINISHED))
        assertEquals(TorrentDownloadStatus.DOWNLOADING, TorrentProgressMath.status(RecordPhase.ACTIVE, false, false, EngineState.UNKNOWN))
    }

    @Test
    fun remainingTime() {
        assertEquals(10_000L, TorrentProgressMath.remainingMillis(2_000, 1_000, 100))
        assertEquals(0L, TorrentProgressMath.remainingMillis(0, 0, 100))
        assertEquals(0L, TorrentProgressMath.remainingMillis(1_000, 10, 0))
        assertEquals(0L, TorrentProgressMath.remainingMillis(1_000, 2_000, 10))
    }

    @Test
    fun wantedFiles() {
        assertArrayEquals(booleanArrayOf(true, true, true), TorrentProgressMath.wantedFiles(3, null))
        assertArrayEquals(booleanArrayOf(false, true, false, true), TorrentProgressMath.wantedFiles(4, listOf(1, 3, 9, -1)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun selectionWithoutAnyFileIsRejected() {
        TorrentProgressMath.wantedFiles(2, listOf(5))
    }

    @Test
    fun normalizesIds() {
        assertEquals("ab".repeat(20), TorrentProgressMath.normalizeId("  " + "AB".repeat(20) + " "))
        assertNull(TorrentProgressMath.normalizeId("xyz"))
    }
}
