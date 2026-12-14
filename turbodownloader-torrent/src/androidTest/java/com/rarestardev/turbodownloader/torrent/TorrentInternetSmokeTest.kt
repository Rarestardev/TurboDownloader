package com.rarestardev.turbodownloader.torrent

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rarestardev.turbodownloader.torrent.internal.TorrentConfig
import com.rarestardev.turbodownloader.torrent.internal.TorrentEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.URL

/**
 * Opt-in internet check with a real, legal torrent. Skipped unless you pass
 * `-e torrentInternet true` (a flaky network test must never run by default).
 *
 * Arguments:
 * - `torrentInternet true` enables the test.
 * - `torrentUrl <url>` a `.torrent` URL (https) or a `magnet:` link. Default: the current Debian
 *   netinst image from cdimage.debian.org.
 * - `torrentComplete true` waits for the whole torrent to be saved in `Download` (the files are
 *   deleted again); otherwise it stops after 1 MB arrived from the swarm.
 * - `torrentTimeoutSeconds <n>` time limit, default 180.
 *
 * Every state sample (status, bytes, speed, peers, seeds) is logged with the tag
 * `TorrentInternet`, so the run shows where the bytes came from. It fails with the last state
 * when the network blocks BitTorrent. Small public-domain example with web seeds (Internet
 * Archive): `https://archive.org/download/C-1967-1353/C-1967-1353_archive.torrent`.
 */
@RunWith(AndroidJUnit4::class)
class TorrentInternetSmokeTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "torrent-internet-" + System.currentTimeMillis())
    private var engine: TorrentEngine? = null
    private var savedFiles: List<Uri> = emptyList()

    @After
    fun tearDown() {
        savedFiles.forEach { uri ->
            runCatching {
                if (uri.scheme == "file") File(uri.path!!).delete() else context.contentResolver.delete(uri, null, null)
            }
        }
        engine?.release()
        root.deleteRecursively()
    }

    @Test
    fun downloadsFromPublicPeers() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("internet torrent test not requested", args.getString("torrentInternet") == "true")
        val complete = args.getString("torrentComplete") == "true"
        val timeoutMillis = (args.getString("torrentTimeoutSeconds")?.toLongOrNull() ?: 180L) * 1_000
        val source = args.getString("torrentUrl") ?: debianNetinstUrl()

        val created = TorrentEngine(context, TorrentConfig(showNotifications = false), root, null).also { it.start() }
        engine = created
        val torrent = TurboTorrent.Builder(context).buildWith(created)
        val started = System.currentTimeMillis()
        val id = if (source.startsWith("magnet:")) torrent.addMagnet(source, "TurboTorrentInternet") else
            torrent.addTorrentUrl(source, "TurboTorrentInternet")
        Log.i(TAG, "added $id from $source")

        val deadline = started + timeoutMillis
        var last: TorrentState? = null
        var maxPeers = 0
        var maxSeeds = 0
        var nextLog = 0L
        while (System.currentTimeMillis() < deadline) {
            last = torrent.getState(id)
            val state = last
            if (state != null) {
                maxPeers = maxOf(maxPeers, state.peers)
                maxSeeds = maxOf(maxSeeds, state.seeds)
                val now = System.currentTimeMillis()
                if (now >= nextLog) {
                    nextLog = now + 2_000
                    Log.i(
                        TAG,
                        "t=" + (now - started) / 1000 + "s status=" + state.status + " " + state.downloadedBytes + "/" +
                            state.totalBytes + " B speed=" + state.downloadSpeedBytesPerSec + " B/s peers=" +
                            state.peers + " seeds=" + state.seeds + " error=" + state.error
                    )
                }
                if (state.status == TorrentDownloadStatus.FAILED) break
                if (complete && state.status == TorrentDownloadStatus.COMPLETED) break
                if (!complete && state.downloadedBytes > MIN_BYTES) break
            }
            Thread.sleep(500)
        }
        val elapsed = (System.currentTimeMillis() - started) / 1000.0
        val final = last
        savedFiles = final?.savedFiles.orEmpty()
        Log.i(
            TAG,
            "RESULT status=" + final?.status + " downloaded=" + final?.downloadedBytes + "/" + final?.totalBytes +
                " in " + elapsed + "s maxPeers=" + maxPeers + " maxSeeds=" + maxSeeds + " savedFiles=" + savedFiles.size +
                " error=" + final?.error
        )
        if (!complete) torrent.cancel(id)
        if (complete) {
            if (final?.status != TorrentDownloadStatus.COMPLETED) throw AssertionError("torrent did not complete; last state: " + final)
            if (savedFiles.isEmpty()) throw AssertionError("no saved files; last state: " + final)
        } else if ((final?.downloadedBytes ?: 0) <= MIN_BYTES) {
            throw AssertionError("no data from public peers; last state: " + final)
        }
    }

    private fun debianNetinstUrl(): String {
        val listing = URL(DEBIAN_TORRENTS).readText()
        val name = Regex("debian-[0-9.]+-amd64-netinst\\.iso\\.torrent").find(listing)?.value
            ?: throw AssertionError("no netinst torrent in " + DEBIAN_TORRENTS)
        return DEBIAN_TORRENTS + name
    }

    private companion object {
        const val TAG = "TorrentInternet"
        const val MIN_BYTES = 1_000_000L
        const val DEBIAN_TORRENTS = "https://cdimage.debian.org/debian-cd/current/amd64/bt-cd/"
    }
}
