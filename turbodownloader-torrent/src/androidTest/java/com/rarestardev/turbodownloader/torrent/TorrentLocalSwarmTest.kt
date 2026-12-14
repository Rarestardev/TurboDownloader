package com.rarestardev.turbodownloader.torrent

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rarestardev.turbodownloader.torrent.internal.TorrentConfig
import com.rarestardev.turbodownloader.torrent.internal.TorrentEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Real BitTorrent transfers on the device or emulator, without internet: [LocalSeeder] seeds
 * generated files from a second libtorrent session on 127.0.0.1 and TurboTorrent downloads
 * them through the public API, then the saved files in `Download` are compared byte by byte.
 *
 * Covers a full download, file selection in a folder torrent, pause/resume, an engine restart
 * from saved resume data (the process-death path), cancel, and invalid input.
 */
@RunWith(AndroidJUnit4::class)
class TorrentLocalSwarmTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val stamp = System.currentTimeMillis()
    private val subfolder = "TurboTorrentTest/$stamp"
    private val seeders = mutableListOf<LocalSeeder>()
    private val engines = mutableListOf<TorrentEngine>()
    private val savedUris = mutableListOf<Uri>()
    private val root = File(context.cacheDir, "torrent-engine-$stamp")

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        assertTrue("libtorrent4j native library missing", TurboTorrent.isNativeLibraryAvailable())
    }

    @After
    fun tearDown() {
        engines.forEach { runCatching { it.release() } }
        seeders.forEach { runCatching { it.close() } }
        savedUris.forEach { uri ->
            runCatching {
                if (uri.scheme == "file") File(uri.path!!).delete() else context.contentResolver.delete(uri, null, null)
            }
        }
        root.deleteRecursively()
    }

    private fun newTorrent(): Pair<TurboTorrent, TorrentEngine> {
        val engine = TorrentEngine(
            context,
            TorrentConfig(dhtEnabled = false, lsdEnabled = false, listenInterfaces = "127.0.0.1:0", showNotifications = false),
            root,
            serviceStarter = null
        )
        engine.start()
        engines += engine
        return TurboTorrent.Builder(context).buildWith(engine) to engine
    }

    private fun seeder(files: Map<String, Int>, limit: Int = 0) =
        LocalSeeder(context, files, "pack", limit).also { seeders += it }

    /** Waits for [predicate], reconnecting to the seeder every 2 s (a dropped peer is re-dialed). */
    private fun await(
        torrent: TurboTorrent,
        id: String,
        seeder: LocalSeeder?,
        timeoutMillis: Long = 120_000,
        predicate: (TorrentState) -> Boolean
    ): TorrentState {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var lastDial = 0L
        var last: TorrentState? = null
        while (System.currentTimeMillis() < deadline) {
            val state = torrent.getState(id)
            last = state
            if (state != null && predicate(state)) return state
            if (state?.status == TorrentDownloadStatus.FAILED) fail("torrent failed: ${state.error}")
            if (seeder != null && System.currentTimeMillis() - lastDial > 2_000) {
                torrent.connectPeer(id, "127.0.0.1", seeder.port)
                lastDial = System.currentTimeMillis()
            }
            Thread.sleep(200)
        }
        throw AssertionError("timed out; last state: $last")
    }

    private fun assertSavedContent(state: TorrentState, seeder: LocalSeeder, expectedPaths: List<String>) {
        assertEquals(TorrentDownloadStatus.COMPLETED, state.status)
        assertEquals(expectedPaths.size, state.savedFiles.size)
        savedUris += state.savedFiles
        state.savedFiles.zip(expectedPaths).forEach { (uri, path) ->
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertEquals("content of $path", LocalSeeder.sha256(seeder.contents.getValue(path)), LocalSeeder.sha256(bytes))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.RELATIVE_PATH), null, null, null)!!.use {
                    assertTrue(it.moveToFirst())
                    val folders = path.substringBeforeLast('/', "")
                    val expected = "Download/$subfolder/" + if (folders.isEmpty()) "" else "$folders/"
                    assertEquals(expected, it.getString(0))
                }
            } else {
                assertTrue(uri.toString(), File(uri.path ?: "").path.isNotEmpty() || uri.scheme == "content")
            }
        }
    }

    @Test
    fun downloadsSingleFileTorrentIntoDownloadSubfolder() {
        val seeder = seeder(mapOf("single.bin" to 3 * 1024 * 1024 + 123))
        val (torrent, _) = newTorrent()
        val id = torrent.addTorrentBytes(seeder.torrentBytes, subfolder)
        assertEquals(seeder.infoHash, id)
        assertEquals("adding twice returns the same id", id, torrent.addTorrentBytes(seeder.torrentBytes))
        val done = await(torrent, id, seeder) { it.status == TorrentDownloadStatus.COMPLETED }
        assertEquals(seeder.contents.values.single().size.toLong(), done.totalBytes)
        assertSavedContent(done, seeder, listOf("single.bin"))
        assertFalse("private copy must be deleted", File(root, "data/$id").exists())
    }

    @Test
    fun downloadsOnlySelectedFilesOfAFolderTorrent() {
        val seeder = seeder(mapOf("a.bin" to 600_000, "sub/b.bin" to 1_500_000, "sub/c.txt" to 70_000))
        val (torrent, _) = newTorrent()
        val wanted = seeder.fileIndex("pack/sub/b.bin")
        val id = torrent.addTorrentBytes(seeder.torrentBytes, subfolder, intArrayOf(wanted))
        val metadata = await(torrent, id, null, 20_000) { it.files.isNotEmpty() }
        assertEquals(listOf("pack/a.bin", "pack/sub/b.bin", "pack/sub/c.txt"), metadata.files.map { it.path }.sorted())
        assertEquals(listOf("pack/sub/b.bin"), metadata.files.filter { it.selected }.map { it.path })
        val done = await(torrent, id, seeder) { it.status == TorrentDownloadStatus.COMPLETED }
        assertEquals(1_500_000L, done.totalBytes)
        assertSavedContent(done, seeder, listOf("pack/sub/b.bin"))
    }

    @Test
    fun pauseResumeAndRestartFromResumeData() {
        val size = 6 * 1024 * 1024
        val seeder = seeder(mapOf("big.bin" to size), limit = 300 * 1024)
        var (torrent, engine) = newTorrent()
        val id = torrent.addTorrentBytes(seeder.torrentBytes, subfolder)

        await(torrent, id, seeder) { it.downloadedBytes > 600_000 && it.status == TorrentDownloadStatus.DOWNLOADING }
        assertTrue(torrent.pause(id))
        val paused = await(torrent, id, null, 10_000) { it.status == TorrentDownloadStatus.PAUSED }
        Thread.sleep(3_000)
        val stillPaused = torrent.getState(id)!!
        assertEquals(TorrentDownloadStatus.PAUSED, stillPaused.status)
        assertTrue("bytes grew while paused", stillPaused.downloadedBytes - paused.downloadedBytes < 256 * 1024)

        assertTrue(torrent.resume(id))
        val beforeRestart = await(torrent, id, seeder) {
            it.status == TorrentDownloadStatus.DOWNLOADING && it.downloadedBytes > paused.downloadedBytes + 300_000
        }
        assertTrue(beforeRestart.downloadedBytes < size)

        // Simulates process death: the engine saves resume data and stops; a new one restores.
        engine.release()
        engines.remove(engine)
        val restarted = newTorrent()
        torrent = restarted.first
        engine = restarted.second
        val restored = await(torrent, id, null, 30_000) {
            it.status != TorrentDownloadStatus.CHECKING && it.status != TorrentDownloadStatus.METADATA && it.totalBytes > 0
        }
        assertTrue(
            "restart lost progress: ${restored.downloadedBytes} < ${beforeRestart.downloadedBytes}",
            restored.downloadedBytes >= beforeRestart.downloadedBytes - 512 * 1024
        )
        seeder.setUploadLimit(0)
        val done = await(torrent, id, seeder) { it.status == TorrentDownloadStatus.COMPLETED }
        assertSavedContent(done, seeder, listOf("big.bin"))
    }

    @Test
    fun cancelDeletesPartialData() {
        val seeder = seeder(mapOf("cancel.bin" to 4 * 1024 * 1024), limit = 200 * 1024)
        val (torrent, _) = newTorrent()
        val id = torrent.addTorrentBytes(seeder.torrentBytes)
        await(torrent, id, seeder) { it.downloadedBytes > 100_000 }
        assertTrue(torrent.cancel(id))
        Thread.sleep(1_500)
        assertNull(torrent.getState(id))
        assertFalse(File(root, "data/$id").exists())
        assertFalse("unknown id", torrent.cancel(id))
    }

    @Test
    fun rejectsInvalidInput() {
        val (torrent, _) = newTorrent()
        expectIllegalArgument { torrent.addMagnet("https://example.com") }
        expectIllegalArgument { torrent.addTorrentBytes(byteArrayOf(1, 2, 3)) }
        expectIllegalArgument { torrent.addMagnet("magnet:?xt=urn:btih:" + "a".repeat(40), null, IntArray(0)) }
        assertFalse(torrent.pause("unknown"))
        assertTrue(torrent.getStates().isEmpty())
    }

    @Test
    fun magnetWaitsForMetadataThenDownloads() {
        val seeder = seeder(mapOf("magnet.bin" to 1_000_000))
        val (torrent, _) = newTorrent()
        val id = torrent.addMagnet("magnet:?xt=urn:btih:${seeder.infoHash}&dn=from+magnet", subfolder)
        assertEquals(seeder.infoHash, id)
        val first = torrent.getState(id)!!
        assertEquals("from magnet", first.name)
        val done = await(torrent, id, seeder) { it.status == TorrentDownloadStatus.COMPLETED }
        assertSavedContent(done, seeder, listOf("magnet.bin"))
    }

    private fun expectIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
