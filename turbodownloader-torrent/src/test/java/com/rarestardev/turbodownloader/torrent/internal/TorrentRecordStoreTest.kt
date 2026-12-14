package com.rarestardev.turbodownloader.torrent.internal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TorrentRecordStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun record(id: String, added: Long) = TorrentRecord(
        id = id,
        name = "نام فارسی = with: special # chars",
        magnetUri = "magnet:?xt=urn:btih:$id&dn=a%20b",
        destinationSubfolder = "روناک فیلم/Linux",
        selectedFiles = listOf(0, 2, 5),
        phase = RecordPhase.ACTIVE,
        userPaused = true,
        error = "boom\nsecond line",
        savedUris = listOf("content://media/external/downloads/1", "file:///sdcard/Download/x"),
        addedAtMillis = added,
        totalBytes = 123_456_789_012L
    )

    @Test
    fun savesAndLoadsEveryField() {
        val store = TorrentRecordStore(folder.root)
        val saved = record("a".repeat(40), 5)
        store.save(saved)
        assertEquals(listOf(saved), TorrentRecordStore(folder.root).loadAll())
    }

    @Test
    fun overwritesAndOrdersByAddTime() {
        val store = TorrentRecordStore(folder.root)
        store.save(record("b".repeat(40), 20))
        store.save(record("a".repeat(40), 10))
        store.save(record("b".repeat(40), 20).copy(phase = RecordPhase.COMPLETED, userPaused = false))
        val loaded = store.loadAll()
        assertEquals(listOf("a".repeat(40), "b".repeat(40)), loaded.map { it.id })
        assertEquals(RecordPhase.COMPLETED, loaded[1].phase)
    }

    @Test
    fun nullableFieldsStayNull() {
        val store = TorrentRecordStore(folder.root)
        val bare = TorrentRecord("c".repeat(40), null, null, null, null, RecordPhase.SAVING, false, null, emptyList(), 1)
        store.save(bare)
        assertEquals(bare, store.loadAll().single())
    }

    @Test
    fun resumeAndTorrentBytesRoundTripAndDelete() {
        val store = TorrentRecordStore(folder.root)
        val id = "d".repeat(40)
        store.save(record(id, 1))
        store.writeResumeData(id, byteArrayOf(1, 2, 3))
        store.writeResumeData(id, byteArrayOf(4, 5))
        store.writeTorrentFile(id, byteArrayOf(9))
        assertArrayEquals(byteArrayOf(4, 5), store.readResumeData(id))
        assertArrayEquals(byteArrayOf(9), store.readTorrentFile(id))
        store.delete(id)
        assertNull(store.readResumeData(id))
        assertNull(store.readTorrentFile(id))
        assertTrue(store.loadAll().isEmpty())
    }

    @Test
    fun skipsCorruptRecords() {
        val store = TorrentRecordStore(folder.root)
        store.save(record("e".repeat(40), 1))
        folder.newFile("broken.record").writeText("not=a record")
        assertEquals(1, store.loadAll().size)
    }
}
