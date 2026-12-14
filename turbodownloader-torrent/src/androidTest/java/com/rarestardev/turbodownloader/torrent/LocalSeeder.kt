package com.rarestardev.turbodownloader.torrent

import android.content.Context
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.ErrorCode
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentBuilder
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.error_code
import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/**
 * A second, independent libtorrent session in the test process that seeds generated files on
 * 127.0.0.1. Tests connect TurboTorrent to it with `connectPeer("127.0.0.1", port)`, so no
 * internet, tracker or DHT is needed. Usable from Kotlin and Java tests.
 *
 * @param files relative path to size; one entry makes a single-file torrent, more entries a
 * folder torrent named [name].
 */
class LocalSeeder @JvmOverloads constructor(
    context: Context,
    files: Map<String, Int>,
    name: String = "turbo-torrent-test",
    uploadLimitBytesPerSec: Int = 0
) : Closeable {
    private val root = File(context.cacheDir, "seed-" + System.nanoTime()).apply { mkdirs() }
    private val session = SessionManager(false)
    private val handle: TorrentHandle

    /** Content of every seeded file, by its path inside the torrent (`name/a.bin` or `a.bin`). */
    val contents = LinkedHashMap<String, ByteArray>()

    /** Bytes of the generated .torrent file. */
    val torrentBytes: ByteArray

    /** TCP port the seeder listens on (on 127.0.0.1). */
    val port: Int

    init {
        val random = Random(42)
        val single = files.size == 1
        val base = if (single) root else File(root, name)
        files.forEach { (path, size) ->
            val bytes = random.nextBytes(size)
            val file = File(base, path).apply { parentFile?.mkdirs(); writeBytes(bytes) }
            contents[if (single) path else "$name/$path"] = bytes
            if (single) check(file.isFile)
        }
        val source = if (single) File(root, files.keys.single()) else base
        torrentBytes = TorrentBuilder().path(source).creator("TurboDownloader tests").generate().entry().bencode()

        val settings = SettingsPack().listenInterfaces("127.0.0.1:0")
        settings.setEnableDht(false)
        settings.setEnableLsd(false)
        session.start(SessionParams(settings))

        val params = AddTorrentParams()
        params.setTorrentInfo(TorrentInfo(torrentBytes))
        params.setSavePath(root.absolutePath)
        params.flags = params.flags.or_(TorrentFlags.SEED_MODE)
            .and_(TorrentFlags.AUTO_MANAGED.inv())
            .and_(TorrentFlags.PAUSED.inv())
        val error = ErrorCode(error_code())
        handle = SessionHandle(session.swig()).addTorrent(params, error)
        check(!error.isError) { "seeder could not add the torrent: ${error.message}" }
        if (uploadLimitBytesPerSec > 0) handle.uploadLimit = uploadLimitBytesPerSec

        var listen = 0
        val deadline = System.currentTimeMillis() + 10_000
        while (listen <= 0 && System.currentTimeMillis() < deadline) {
            listen = SessionHandle(session.swig()).listenPort
            if (listen <= 0) Thread.sleep(100)
        }
        check(listen > 0) { "seeder did not start listening" }
        port = listen
    }

    /** Info-hash (torrent id) of the seeded torrent. */
    val infoHash: String get() = TorrentInfo(torrentBytes).infoHashes().best.toHex()

    /** Index of [path] inside the torrent, for `selectFiles`. */
    fun fileIndex(path: String): Int {
        val storage = TorrentInfo(torrentBytes).files()
        return (0 until storage.numFiles()).first { storage.filePath(it).replace('\\', '/') == path }
    }

    /** Changes the seeder's upload limit (bytes per second, 0 = unlimited). */
    fun setUploadLimit(bytesPerSec: Int) {
        handle.uploadLimit = if (bytesPerSec > 0) bytesPerSec else -1
    }

    override fun close() {
        session.stop()
        root.deleteRecursively()
    }

    /** Helpers for checking saved files. */
    companion object {
        /** Lowercase hex SHA-256 of [bytes]. */
        @JvmStatic
        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
