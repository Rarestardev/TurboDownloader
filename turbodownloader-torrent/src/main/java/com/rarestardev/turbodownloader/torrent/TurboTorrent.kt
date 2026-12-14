package com.rarestardev.turbodownloader.torrent

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.rarestardev.turbodownloader.torrent.internal.TorrentConfig
import com.rarestardev.turbodownloader.torrent.internal.TorrentEngine
import com.rarestardev.turbodownloader.torrent.internal.TorrentEngineHolder
import com.rarestardev.turbodownloader.torrent.internal.TorrentProgressMath
import com.rarestardev.turbodownloader.torrent.internal.TorrentSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.future.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.LibTorrent
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

/**
 * BitTorrent downloads for TurboDownloader (optional `turbodownloader-torrent` module, since
 * 1.9.0): magnet links and .torrent files (a file, a `content://` Uri, bytes or an `http(s)` URL).
 *
 * ```kotlin
 * val torrent = TurboTorrent.Builder(context).build()
 * val id = torrent.addMagnet("magnet:?xt=urn:btih:...", destinationSubfolder = "Linux")
 * lifecycleScope.launch { torrent.torrentState().collect { states -> render(states[id]) } }
 * ```
 *
 * ```java
 * TurboTorrent torrent = new TurboTorrent.Builder(context).build();
 * String id = torrent.addMagnet("magnet:?xt=urn:btih:...");
 * torrent.addStateListener(states -> render(states.get(id)));
 * ```
 *
 * How it works:
 * - Pieces are downloaded into the app's private storage. When every selected file is
 *   complete, the files are copied into the public `Download` folder (optionally
 *   `destinationSubfolder`, keeping the folders of the torrent): MediaStore on Android 10 and
 *   later, `WRITE_EXTERNAL_STORAGE` (requested by the app) below. The private copy is then
 *   deleted; completed torrents are not seeded.
 * - Torrents and their resume data are saved, so they continue after the process is killed or
 *   the device restarts (as soon as a [TurboTorrent] is built again, or the foreground service
 *   is restarted by the system).
 * - While a torrent is active a `dataSync` foreground service shows one notification per
 *   torrent with Pause / Resume / Cancel, like the core module's downloads. On Android 13+ the
 *   app must hold `POST_NOTIFICATIONS` for them to be visible.
 * - Every instance shares one process-wide libtorrent session; the last built instance decides
 *   the session settings.
 *
 * The native libtorrent engine is not bundled: add the `org.libtorrent4j:libtorrent4j-android-<abi>`
 * artifacts for the ABIs you ship (see the README). [isNativeLibraryAvailable] tells whether
 * one is present for the current device.
 *
 * Torrent ids are the lowercase hex info-hash (see [MagnetLink.infoHash]). All methods are
 * thread-safe and do not block on the network, except [addTorrentUrl] (a suspend function; use
 * [addTorrentUrlAsync] from Java).
 */
class TurboTorrent private constructor(
    private val context: Context,
    private val engineProvider: () -> TorrentEngine
) {
    private val engine: TorrentEngine get() = engineProvider()
    private val listenerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val listenerJobs = ConcurrentHashMap<TorrentStateListener, Job>()

    /**
     * Adds a magnet link and starts it. The file list arrives from peers first
     * ([TorrentDownloadStatus.METADATA]).
     *
     * @param magnetUri `magnet:?xt=urn:btih:...` (see [MagnetLink.parse]).
     * @param destinationSubfolder optional folder inside `Download`, cleaned like the core
     * module's `destinationSubfolder` (for example `"Linux/Debian"`); null for the root.
     * @param selectedFiles indexes of the files to download, applied when the file list is
     * known; null downloads every file. Change it later with [selectFiles].
     * @return the torrent id. Adding a torrent that is already known returns its id.
     * @throws IllegalArgumentException when [magnetUri] is not a valid magnet link or
     * [selectedFiles] is empty.
     */
    @JvmOverloads
    fun addMagnet(magnetUri: String, destinationSubfolder: String? = null, selectedFiles: IntArray? = null): String =
        engine.add(TorrentSource.Magnet(magnetUri), destinationSubfolder, selectedFiles)

    /**
     * Adds a .torrent file from the file system and starts it.
     *
     * @param destinationSubfolder optional folder inside `Download`; see [addMagnet].
     * @param selectedFiles indexes of the files to download (see [TorrentState.files]); null for
     * every file.
     * @return the torrent id.
     * @throws IllegalArgumentException when the file is not a valid torrent or the selection keeps
     * no file.
     * @throws IOException when the file cannot be read.
     */
    @JvmOverloads
    fun addTorrentFile(file: File, destinationSubfolder: String? = null, selectedFiles: IntArray? = null): String =
        addTorrentBytes(file.readBytes(), destinationSubfolder, selectedFiles)

    /**
     * Adds a .torrent file from a `content://` or `file://` Uri (for example from the system file
     * picker) and starts it.
     *
     * @param destinationSubfolder optional folder inside `Download`; see [addMagnet].
     * @param selectedFiles indexes of the files to download; null for every file.
     * @return the torrent id.
     * @throws IllegalArgumentException when the content is not a valid torrent.
     * @throws IOException when the Uri cannot be read.
     */
    @JvmOverloads
    fun addTorrentUri(uri: Uri, destinationSubfolder: String? = null, selectedFiles: IntArray? = null): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("Cannot read $uri")
        return addTorrentBytes(bytes, destinationSubfolder, selectedFiles)
    }

    /**
     * Adds a torrent from the bytes of a .torrent file and starts it.
     *
     * @param destinationSubfolder optional folder inside `Download`; see [addMagnet].
     * @param selectedFiles indexes of the files to download; null for every file.
     * @return the torrent id.
     * @throws IllegalArgumentException when [torrent] is not a valid torrent or the selection keeps
     * no file.
     */
    @JvmOverloads
    fun addTorrentBytes(torrent: ByteArray, destinationSubfolder: String? = null, selectedFiles: IntArray? = null): String =
        engine.add(TorrentSource.TorrentBytes(torrent), destinationSubfolder, selectedFiles)

    /**
     * Downloads a .torrent file from an `http`/`https` URL (at most 10 MB) and adds it.
     *
     * @param destinationSubfolder optional folder inside `Download`; see [addMagnet].
     * @param selectedFiles indexes of the files to download; null for every file.
     * @return the torrent id.
     * @throws IOException when the URL cannot be downloaded.
     * @throws IllegalArgumentException when the response is not a valid torrent.
     */
    suspend fun addTorrentUrl(url: String, destinationSubfolder: String? = null, selectedFiles: IntArray? = null): String {
        val bytes = withContext(Dispatchers.IO) { fetchTorrent(url) }
        return addTorrentBytes(bytes, destinationSubfolder, selectedFiles)
    }

    /**
     * [addTorrentUrl] for Java: the future completes with the torrent id, or exceptionally with
     * the same errors. Cancelling the future cancels the request.
     */
    @JvmOverloads
    fun addTorrentUrlAsync(
        url: String,
        destinationSubfolder: String? = null,
        selectedFiles: IntArray? = null
    ): CompletableFuture<String> = listenerScope.future { addTorrentUrl(url, destinationSubfolder, selectedFiles) }

    /**
     * Chooses which files of torrent [id] are downloaded and saved, by index in
     * [TorrentState.files]. Files that are no longer selected are not saved.
     *
     * @return true when applied now; false when the file list is not known yet (the selection
     * is saved and applied as soon as it arrives).
     * @throws IllegalArgumentException when no index selects a file.
     * @throws IllegalStateException when [id] is unknown or already saving or completed.
     */
    fun selectFiles(id: String, fileIndexes: IntArray): Boolean = engine.selectFiles(idOf(id), fileIndexes)

    /**
     * Pauses torrent [id]. Its pieces and resume data are kept; [resume] continues from them,
     * also after a restart.
     *
     * @return false when [id] is unknown or no longer downloading.
     */
    fun pause(id: String): Boolean = engine.pause(idOf(id))

    /**
     * Continues torrent [id] after [pause] or a failure, from the pieces already downloaded.
     *
     * @return false when [id] is unknown or completed.
     */
    fun resume(id: String): Boolean = engine.resume(idOf(id))

    /**
     * Stops torrent [id] and deletes its partial data and record. Files already saved in
     * `Download` are kept.
     *
     * @return false when [id] is unknown.
     */
    fun cancel(id: String): Boolean = engine.cancel(idOf(id))

    /**
     * Forgets torrent [id] in any state (an active one is cancelled first).
     *
     * @param deleteFiles true to also delete the files already saved in `Download`.
     * @return false when [id] is unknown.
     */
    fun remove(id: String, deleteFiles: Boolean): Boolean = engine.remove(idOf(id), deleteFiles)

    /**
     * Connects torrent [id] to a peer you know, for example a seeder on the local network or a
     * private swarm without trackers. Peers from trackers, DHT and local discovery are found
     * automatically; this is only an extra.
     *
     * @return false when [id] is unknown or no longer in the session.
     */
    fun connectPeer(id: String, host: String, port: Int): Boolean = engine.connectPeer(idOf(id), host, port)

    /**
     * Live state of every torrent (completed ones included until [remove]), keyed by torrent id,
     * in the order they were added. Updated about once per second while a torrent is active.
     */
    fun torrentState(): StateFlow<Map<String, TorrentState>> = engine.states

    /** Current state of torrent [id], or null when it is unknown. */
    fun getState(id: String): TorrentState? = engine.states.value[idOf(id)]

    /** Current state of every torrent, in the order they were added. */
    fun getStates(): List<TorrentState> = engine.states.value.values.toList()

    /**
     * Java-friendly alternative to [torrentState]: [listener] gets the current states at once
     * and then every change, on [executor] (the main thread when null). Remove it with
     * [removeStateListener]; registering the same listener again replaces it.
     */
    @JvmOverloads
    fun addStateListener(listener: TorrentStateListener, executor: Executor? = null) {
        val target = executor ?: mainExecutor
        val job = listenerScope.launch {
            engine.states.collect { states -> target.execute { listener.onTorrentStatesChanged(states) } }
        }
        listenerJobs.put(listener, job)?.cancel()
    }

    /** Stops [listener] registered with [addStateListener]. */
    fun removeStateListener(listener: TorrentStateListener) {
        listenerJobs.remove(listener)?.cancel()
    }

    /**
     * Removes the listeners of this instance. Torrents keep running in the shared session and
     * the foreground service; use [pause] or [cancel] to stop them.
     */
    fun release() {
        listenerJobs.values.forEach { it.cancel() }
        listenerJobs.clear()
        listenerScope.cancel()
    }

    private fun idOf(id: String): String = TorrentProgressMath.normalizeId(id) ?: id

    private fun fetchTorrent(url: String): ByteArray {
        val parsed = URL(url)
        require(parsed.protocol == "http" || parsed.protocol == "https") { "Only http and https URLs are supported: $url" }
        val connection = parsed.openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Accept", "application/x-bittorrent, */*")
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("HTTP ${connection.responseCode} for $url")
            }
            connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_TORRENT_FILE_BYTES) throw IOException("The .torrent file is larger than 10 MB")
                }
                return out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Native library check and constants. */
    companion object {
        private const val MAX_TORRENT_FILE_BYTES = 10 * 1024 * 1024

        /** libtorrent4j version this module is built and tested with; use it for the native artifacts. */
        const val LIBTORRENT4J_VERSION = "2.1.0-39"

        private val mainExecutor = Executor { command -> Handler(Looper.getMainLooper()).post(command) }

        @Volatile
        private var nativeAvailable: Boolean? = null

        /**
         * True when a libtorrent4j native library for this device's ABI is packaged in the app
         * (`org.libtorrent4j:libtorrent4j-android-<abi>`). [Builder.build] throws without it.
         */
        @JvmStatic
        fun isNativeLibraryAvailable(): Boolean = nativeAvailable ?: try {
            LibTorrent.version()
            true
        } catch (_: Throwable) {
            false
        }.also { nativeAvailable = it }
    }

    /**
     * Configures and creates a [TurboTorrent].
     *
     * @param context any context; the application context is kept.
     */
    class Builder(context: Context) {
        private val appContext = context.applicationContext ?: context
        private var config = TorrentConfig()

        /** Uses the BitTorrent DHT to find peers without trackers (magnet links need it). Default: true. */
        fun setDhtEnabled(enabled: Boolean) = apply { config = config.copy(dhtEnabled = enabled) }

        /** Finds peers on the local network (LSD multicast). Default: true. */
        fun setLocalPeerDiscoveryEnabled(enabled: Boolean) = apply { config = config.copy(lsdEnabled = enabled) }

        /** Download limit for all torrents in bytes per second; 0 (default) is unlimited. */
        fun setDownloadRateLimit(bytesPerSecond: Int) = apply {
            require(bytesPerSecond >= 0) { "bytesPerSecond must be >= 0" }
            config = config.copy(downloadRateLimit = bytesPerSecond)
        }

        /** Upload limit for all torrents in bytes per second; 0 (default) is unlimited. */
        fun setUploadRateLimit(bytesPerSecond: Int) = apply {
            require(bytesPerSecond >= 0) { "bytesPerSecond must be >= 0" }
            config = config.copy(uploadRateLimit = bytesPerSecond)
        }

        /**
         * libtorrent `listen_interfaces`, for example `"0.0.0.0:6881"`. Default `"0.0.0.0:0,[::]:0"`
         * (a free port chosen by the system).
         */
        fun setListenInterfaces(interfaces: String) = apply { config = config.copy(listenInterfaces = interfaces) }

        /**
         * When false, no foreground service or notification is used. Torrents then only run
         * while the app process is alive. Default: true.
         */
        fun setShowNotifications(enabled: Boolean) = apply { config = config.copy(showNotifications = enabled) }

        /**
         * Starts (or reuses) the process-wide torrent session and restores saved torrents.
         *
         * @throws IllegalStateException when no libtorrent4j native library is packaged for this
         * device (see [isNativeLibraryAvailable]).
         */
        fun build(): TurboTorrent {
            check(isNativeLibraryAvailable()) {
                "libtorrent4j native library missing: add org.libtorrent4j:libtorrent4j-android-<abi>:" +
                    "$LIBTORRENT4J_VERSION for this device's ABI (see the TurboDownloader README)"
            }
            val engine = TorrentEngineHolder.getOrCreate(appContext, config)
            return TurboTorrent(appContext) { engine }
        }

        /** Builds an instance on a private engine (tests). */
        internal fun buildWith(engine: TorrentEngine): TurboTorrent = TurboTorrent(appContext) { engine }
    }
}
