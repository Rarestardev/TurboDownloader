package com.rarestardev.turbodownloader.torrent

import android.content.Context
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
 * Opt-in internet check with a real, legal, well-seeded torrent (the current Debian netinst
 * image). It downloads the .torrent with [TurboTorrent.addTorrentUrl], waits until at least
 * 1 MB arrived from public peers, then cancels. Run it with
 * `-e torrentInternet true`; it is skipped otherwise, and when the network blocks BitTorrent
 * it fails with the last state so the reason is visible.
 */
@RunWith(AndroidJUnit4::class)
class TorrentInternetSmokeTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "torrent-internet-" + System.currentTimeMillis())
    private var engine: TorrentEngine? = null

    @After
    fun tearDown() {
        engine?.release()
        root.deleteRecursively()
    }

    @Test
    fun downloadsFromPublicPeers() = runBlocking {
        val enabled = InstrumentationRegistry.getArguments().getString("torrentInternet") == "true"
        assumeTrue("internet torrent test not requested", enabled)
        val listing = URL(DEBIAN_TORRENTS).readText()
        val name = Regex("debian-[0-9.]+-amd64-netinst\\.iso\\.torrent").find(listing)?.value
            ?: throw AssertionError("no netinst torrent in $DEBIAN_TORRENTS")

        val created = TorrentEngine(context, TorrentConfig(showNotifications = false), root, null).also { it.start() }
        engine = created
        val torrent = TurboTorrent.Builder(context).buildWith(created)
        val id = torrent.addTorrentUrl(DEBIAN_TORRENTS + name)

        val deadline = System.currentTimeMillis() + 180_000
        var last: TorrentState? = null
        while (System.currentTimeMillis() < deadline) {
            last = torrent.getState(id)
            if ((last?.downloadedBytes ?: 0) > 1_000_000) break
            Thread.sleep(1_000)
        }
        torrent.cancel(id)
        if ((last?.downloadedBytes ?: 0) <= 1_000_000) throw AssertionError("no data from public peers; last state: $last")
    }

    private companion object {
        const val DEBIAN_TORRENTS = "https://cdimage.debian.org/debian-cd/current/amd64/bt-cd/"
    }
}
