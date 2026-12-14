package com.rarestardev.turbodownloader.torrent.internal

import android.content.Context
import android.net.Uri
import android.util.Log
import com.rarestardev.turbodownloader.torrent.MagnetLink
import com.rarestardev.turbodownloader.torrent.TorrentFile
import com.rarestardev.turbodownloader.torrent.TorrentState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.ErrorCode
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.SaveResumeDataFailedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.libtorrent4j.TorrentStatus as LtStatus

/** Where a new torrent comes from. */
internal sealed class TorrentSource {
    /** A magnet link. */
    data class Magnet(val uri: String) : TorrentSource()

    /** The bytes of a .torrent file. */
    class TorrentBytes(val bytes: ByteArray) : TorrentSource()
}

/**
 * The libtorrent session behind [com.rarestardev.turbodownloader.torrent.TurboTorrent].
 *
 * - Every torrent has a [TorrentRecord] in [TorrentRecordStore] and, until it completes, a
 *   handle in the libtorrent session. Pieces go to a private folder (`<root>/data/<id>`).
 * - Resume data is saved on pause, after the metadata arrives, every 30 s while it changes and
 *   on [release], so a torrent continues after process death without checking everything again.
 * - When every selected file is downloaded the files are copied into `Download` with
 *   [TorrentExporter], the private copy is deleted and the record becomes COMPLETED.
 *
 * Public methods are thread-safe; libtorrent alerts arrive on libtorrent4j's alert thread.
 */
internal class TorrentEngine(
    private val context: Context,
    config: TorrentConfig,
    private val rootDir: File,
    private val serviceStarter: (() -> Unit)?
) {
    @Volatile
    var config: TorrentConfig = config
        private set

    private val store = TorrentRecordStore(File(rootDir, "records"))
    private val dataRoot = File(rootDir, "data")
    private val exporter = TorrentExporter(context)
    private val session = SessionManager(false)
    private val lock = Any()
    private val records = LinkedHashMap<String, TorrentRecord>()
    private val handles = HashMap<String, TorrentHandle>()
    /** Static file list per torrent: path, size and whether it is a BitTorrent v2 pad file. */
    private val fileMeta = HashMap<String, List<Triple<String, Long, Boolean>>>()
    private val saving = HashSet<String>()
    private val resumeLatches = ConcurrentHashMap<String, CountDownLatch>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _states = MutableStateFlow<Map<String, TorrentState>>(emptyMap())
    private var ticks = 0L

    @Volatile
    var isReleased: Boolean = false
        private set

    /** Live state of every torrent, keyed by id, in the order they were added. */
    val states: StateFlow<Map<String, TorrentState>> = _states.asStateFlow()

    private val alertListener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.TORRENT_FINISHED.swig(),
            AlertType.SAVE_RESUME_DATA.swig(),
            AlertType.SAVE_RESUME_DATA_FAILED.swig(),
            AlertType.TORRENT_ERROR.swig()
        )

        override fun alert(alert: Alert<*>) {
            try {
                onAlert(alert)
            } catch (e: Exception) {
                Log.w(TAG, "alert ${alert.type()} failed", e)
            }
        }
    }

    /** Starts the session and restores every saved torrent. */
    fun start() {
        rootDir.mkdirs()
        session.addListener(alertListener)
        session.start(SessionParams(settingsPack(config)))
        restore()
        scope.launch {
            while (isActive) {
                delay(TICK_MILLIS)
                try {
                    tick()
                } catch (e: Exception) {
                    Log.w(TAG, "tick failed", e)
                }
            }
        }
        publish()
    }

    /** Applies new session settings (rate limits, DHT, LSD, listen interfaces). */
    fun applyConfig(newConfig: TorrentConfig) {
        if (newConfig == config) return
        config = newConfig
        session.applySettings(settingsPack(newConfig))
    }

    /**
     * Adds a torrent and starts it. Returns the id; adding a torrent that is already known
     * returns its id and changes nothing.
     *
     * @throws IllegalArgumentException for an invalid magnet link or .torrent file, or a selection
     * that keeps no file.
     */
    fun add(source: TorrentSource, destinationSubfolder: String?, selectedFiles: IntArray?): String {
        check(!isReleased) { "This TurboTorrent was released" }
        val subfolder = TorrentSubfolder.normalize(destinationSubfolder).let { normalized ->
            normalized.note?.let { Log.w(TAG, "Destination subfolder: $it") }
            normalized.value
        }
        val selection = selectedFiles?.toList()
        require(selection == null || selection.isNotEmpty()) { "selectedFiles must not be empty" }

        val params: AddTorrentParams
        val id: String
        val name: String?
        var fileCount: Int? = null
        var torrentBytes: ByteArray? = null
        when (source) {
            is TorrentSource.Magnet -> {
                val link = MagnetLink.parse(source.uri)
                    ?: throw IllegalArgumentException("Not a valid magnet link: ${source.uri}")
                params = AddTorrentParams.parseMagnetUri(source.uri.trim())
                id = link.infoHash
                name = link.displayName
            }

            is TorrentSource.TorrentBytes -> {
                val info = try {
                    TorrentInfo(source.bytes)
                } catch (e: Exception) {
                    throw IllegalArgumentException("Not a valid .torrent file", e)
                }
                params = AddTorrentParams()
                params.setTorrentInfo(info)
                id = info.infoHashes().best.toHex()
                name = info.name()
                fileCount = info.numFiles()
                torrentBytes = source.bytes
                if (selection != null) TorrentProgressMath.wantedFiles(info.numFiles(), selection)
            }
        }

        synchronized(lock) {
            if (records.containsKey(id)) return id
            val record = TorrentRecord(
                id = id,
                name = name,
                magnetUri = (source as? TorrentSource.Magnet)?.uri?.trim(),
                destinationSubfolder = subfolder,
                selectedFiles = selection,
                phase = RecordPhase.ACTIVE,
                userPaused = false,
                error = null,
                savedUris = emptyList(),
                addedAtMillis = System.currentTimeMillis()
            )
            torrentBytes?.let { store.writeTorrentFile(id, it) }
            store.save(record)
            records[id] = record
            try {
                addToSession(record, params, fileCount)
            } catch (e: Exception) {
                records.remove(id)
                store.delete(id)
                throw e
            }
        }
        publish()
        return id
    }

    /** Pauses [id] and saves its resume data. False when it is unknown or already finished. */
    fun pause(id: String): Boolean {
        synchronized(lock) {
            val record = records[id] ?: return false
            if (record.phase != RecordPhase.ACTIVE) return false
            update(record.copy(userPaused = true))
            handles[id]?.takeIf { it.isValid }?.let { handle ->
                handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                handle.pause()
                handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
            }
        }
        publish()
        return true
    }

    /**
     * Continues [id] after a pause or a failure, from the pieces already downloaded.
     * False when it is unknown or completed.
     */
    fun resume(id: String): Boolean {
        synchronized(lock) {
            val record = records[id] ?: return false
            if (record.phase == RecordPhase.COMPLETED) return false
            val resumed = record.copy(userPaused = false, error = null)
            update(resumed)
            val handle = handles[id]
            if (handle == null || !handle.isValid) {
                handles.remove(id)
                val restored = restoreParams(resumed) ?: return false
                addToSession(resumed, restored.first, restored.second)
            } else {
                handle.swig().clear_error()
                handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                handle.resume()
            }
        }
        publish()
        return true
    }

    /** Stops [id] and deletes its partial data and record. False when it is unknown. */
    fun cancel(id: String): Boolean = remove(id, deleteSavedFiles = false)

    /**
     * Forgets [id]. Partial data is always deleted; files already saved in `Download` are deleted
     * only when [deleteSavedFiles] is true.
     */
    fun remove(id: String, deleteSavedFiles: Boolean): Boolean {
        val record: TorrentRecord
        synchronized(lock) {
            record = records.remove(id) ?: return false
            handles.remove(id)?.takeIf { it.isValid }?.let { session.remove(it, SessionHandle.DELETE_FILES) }
            fileMeta.remove(id)
            store.delete(id)
        }
        File(dataRoot, id).deleteRecursively()
        if (deleteSavedFiles) record.savedUris.forEach { exporter.delete(Uri.parse(it)) }
        publish()
        return true
    }

    /**
     * Chooses the files of [id] to download. Applied at once when the metadata is known
     * (returns true), otherwise saved and applied when it arrives (returns false).
     *
     * @throws IllegalArgumentException when the selection keeps no file.
     * @throws IllegalStateException when [id] is unknown or no longer downloading.
     */
    fun selectFiles(id: String, fileIndexes: IntArray): Boolean {
        val selection = fileIndexes.toList()
        require(selection.isNotEmpty()) { "fileIndexes must not be empty" }
        val applied: Boolean
        synchronized(lock) {
            val record = records[id] ?: throw IllegalStateException("Unknown torrent $id")
            check(record.phase == RecordPhase.ACTIVE) { "Torrent $id is no longer downloading" }
            val handle = handles[id]?.takeIf { it.isValid }
            val count = handle?.let { fileCount(id, it) }
            val wanted = count?.let { TorrentProgressMath.wantedFiles(it, selection) }
            update(record.copy(selectedFiles = selection))
            applied = if (handle != null && wanted != null) {
                handle.prioritizeFiles(priorities(wanted))
                handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
                true
            } else {
                false
            }
        }
        publish()
        return applied
    }

    /** Connects [id] to a known peer, for example a seeder on the local network. */
    fun connectPeer(id: String, host: String, port: Int): Boolean {
        require(port in 1..65535) { "port must be 1..65535" }
        val handle = synchronized(lock) { handles[id]?.takeIf { it.isValid } } ?: return false
        handle.swig().connect_peer(TcpEndpoint(host, port).swig())
        return true
    }

    /**
     * Saves the resume data of every torrent (waiting up to [timeoutMillis]) and stops the
     * session. The engine cannot be used afterwards.
     */
    fun release(timeoutMillis: Long = 5_000L) {
        if (isReleased) return
        isReleased = true
        val live = synchronized(lock) { handles.toMap() }
        val latches = live.mapNotNull { (id, handle) ->
            if (!handle.isValid) return@mapNotNull null
            val latch = CountDownLatch(1)
            resumeLatches[id] = latch
            handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
            latch
        }
        val deadline = System.currentTimeMillis() + timeoutMillis
        latches.forEach { it.await((deadline - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS) }
        scope.cancel()
        session.removeListener(alertListener)
        session.stop()
    }

    // ---------------------------------------------------------------------------------------

    private fun settingsPack(c: TorrentConfig): SettingsPack {
        val pack = SettingsPack()
            .listenInterfaces(c.listenInterfaces)
            .downloadRateLimit(c.downloadRateLimit)
            .uploadRateLimit(c.uploadRateLimit)
        pack.setEnableDht(c.dhtEnabled)
        pack.setEnableLsd(c.lsdEnabled)
        return pack
    }

    /** Must hold [lock]. */
    private fun addToSession(record: TorrentRecord, params: AddTorrentParams, fileCount: Int?) {
        val dir = File(dataRoot, record.id)
        dir.mkdirs()
        params.setSavePath(dir.absolutePath)
        var flags = params.flags
            .and_(TorrentFlags.AUTO_MANAGED.inv())
            .and_(TorrentFlags.PAUSED.inv())
        if (record.userPaused || record.error != null) flags = flags.or_(TorrentFlags.PAUSED)
        params.flags = flags
        if (fileCount != null && record.selectedFiles != null) {
            params.filePriorities(priorities(TorrentProgressMath.wantedFiles(fileCount, record.selectedFiles)))
        }
        val error = ErrorCode(error_code())
        val handle = SessionHandle(session.swig()).addTorrent(params, error)
        if (error.isError || !handle.isValid) {
            throw IllegalStateException("libtorrent could not add the torrent: ${error.message}")
        }
        handles[record.id] = handle
    }

    private fun restore() {
        val loaded = store.loadAll()
        synchronized(lock) {
            for (record in loaded) {
                records[record.id] = record
                if (record.phase == RecordPhase.COMPLETED) continue
                try {
                    val restored = restoreParams(record)
                        ?: throw IllegalStateException("its source was lost")
                    addToSession(record, restored.first, restored.second)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not restore torrent ${record.id}", e)
                    update(record.copy(error = "Could not restore the torrent: ${e.message}"))
                }
            }
        }
    }

    /** Resume data first (keeps pieces and selection), then the .torrent bytes, then the magnet. */
    private fun restoreParams(record: TorrentRecord): Pair<AddTorrentParams, Int?>? {
        store.readResumeData(record.id)?.let { bytes ->
            val error = error_code()
            val params = libtorrent.read_resume_data_ex(Vectors.bytes2byte_vector(bytes), error)
            if (!ErrorCode(error).isError) return AddTorrentParams(params) to null
            Log.w(TAG, "Resume data of ${record.id} rejected: ${ErrorCode(error).message}")
        }
        store.readTorrentFile(record.id)?.let { bytes ->
            val info = TorrentInfo(bytes)
            return AddTorrentParams().apply { setTorrentInfo(info) } to info.numFiles()
        }
        record.magnetUri?.let { return AddTorrentParams.parseMagnetUri(it) to null }
        return null
    }

    /** Must hold [lock]. */
    private fun update(record: TorrentRecord) {
        records[record.id] = record
        store.save(record)
    }

    private fun onAlert(alert: Alert<*>) {
        when (alert) {
            is SaveResumeDataAlert -> {
                val id = idOf(alert.handle()) ?: return
                synchronized(lock) {
                    // A torrent removed or completed meanwhile must not get its file back.
                    if (records[id]?.phase == RecordPhase.ACTIVE || records[id]?.phase == RecordPhase.SAVING) {
                        store.writeResumeData(id, AddTorrentParams.writeResumeDataBuf(alert.params()))
                    }
                }
                resumeLatches.remove(id)?.countDown()
            }

            is SaveResumeDataFailedAlert -> idOf(alert.handle())?.let { resumeLatches.remove(it)?.countDown() }

            is MetadataReceivedAlert -> {
                val id = idOf(alert.handle()) ?: return
                scope.launch { onMetadata(id) }
            }

            is TorrentFinishedAlert -> {
                val id = idOf(alert.handle()) ?: return
                scope.launch { checkFinished(id) }
            }

            is TorrentErrorAlert -> Log.w(TAG, "Torrent error: ${alert.error().message} ${alert.filename()}")

            else -> Unit
        }
    }

    private fun onMetadata(id: String) {
        synchronized(lock) {
            val record = records[id] ?: return
            val handle = handles[id]?.takeIf { it.isValid } ?: return
            val count = fileCount(id, handle) ?: return
            record.selectedFiles?.let { selection ->
                val wanted = runCatching { TorrentProgressMath.wantedFiles(count, selection) }.getOrNull()
                if (wanted != null) handle.prioritizeFiles(priorities(wanted))
            }
            val name = handle.name
            if (!name.isNullOrBlank() && name != record.name) update(record.copy(name = name))
            handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
        }
        publish()
    }

    private fun checkFinished(id: String) {
        val start = synchronized(lock) {
            val record = records[id] ?: return
            val handle = handles[id]?.takeIf { it.isValid } ?: return
            if (id in saving || record.phase == RecordPhase.COMPLETED) return
            if (record.phase == RecordPhase.ACTIVE && (record.userPaused || record.error != null)) return
            val status = handle.status()
            if (!status.hasMetadata() || !status.isFinished) return
            if (record.phase != RecordPhase.SAVING) {
                update(record.copy(phase = RecordPhase.SAVING, totalBytes = status.totalWanted()))
            }
            saving += id
            handle
        }
        scope.launch { save(id, start) }
    }

    private suspend fun save(id: String, handle: TorrentHandle) {
        try {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
            handle.flushCache()
            val info = handle.torrentFile() ?: throw IllegalStateException("metadata missing")
            val storage = info.files()
            val wanted = handle.filePriorities()
            val saveDir = File(dataRoot, id)
            val files = (0 until storage.numFiles())
                .filter { index -> !storage.padFileAt(index) && wanted.getOrNull(index) != Priority.IGNORE }
                .map { index ->
                    val path = storage.filePath(index)
                    ExportFile(File(saveDir, path), TorrentSubfolder.safeRelativePath(path, "file_$index")) to
                        storage.fileSize(index)
                }
            awaitOnDisk(files)
            val subfolder = synchronized(lock) { records[id]?.destinationSubfolder }
            val uris = exporter.export(files.map { it.first }, subfolder)
            synchronized(lock) {
                val record = records[id]
                if (record == null) {
                    // Cancelled while copying: remove what was published.
                    uris.forEach { exporter.delete(it) }
                    return
                }
                handles.remove(id)?.takeIf { it.isValid }?.let { session.remove(it, SessionHandle.DELETE_FILES) }
                update(
                    record.copy(
                        phase = RecordPhase.COMPLETED,
                        userPaused = false,
                        error = null,
                        savedUris = uris.map { it.toString() },
                        totalBytes = files.sumOf { it.second }
                    )
                )
                store.deleteResumeData(id)
            }
            File(dataRoot, id).deleteRecursively()
        } catch (e: Exception) {
            Log.w(TAG, "Could not save torrent $id", e)
            synchronized(lock) {
                records[id]?.let { update(it.copy(phase = RecordPhase.ACTIVE, error = "Could not save the files: ${e.message}")) }
            }
        } finally {
            synchronized(lock) { saving.remove(id) }
            publish()
        }
    }

    /** Waits (up to 10 s) until libtorrent has flushed every file to its full size. */
    private suspend fun awaitOnDisk(files: List<Pair<ExportFile, Long>>) {
        repeat(50) {
            if (files.all { (file, size) -> file.source.isFile && file.source.length() >= size }) return
            delay(200)
        }
        val missing = files.first { (file, size) -> !file.source.isFile || file.source.length() < size }
        throw IllegalStateException("file not complete on disk: ${missing.first.relativePath}")
    }

    private fun tick() {
        ticks++
        val (snapshot, live) = synchronized(lock) { records.values.toList() to handles.toMap() }
        for (record in snapshot) {
            if (record.phase == RecordPhase.COMPLETED || record.id in saving) continue
            val handle = live[record.id]?.takeIf { it.isValid } ?: continue
            val status = handle.status()
            if (status.hasMetadata() && status.isFinished) checkFinished(record.id)
            if (ticks % RESUME_SAVE_TICKS == 0L && handle.needSaveResumeData()) {
                handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
            }
        }
        publish()
    }

    private fun publish() {
        val (snapshot, live) = synchronized(lock) { records.values.toList() to handles.toMap() }
        val states = LinkedHashMap<String, TorrentState>(snapshot.size)
        for (record in snapshot) {
            states[record.id] = try {
                stateOf(record, live[record.id]?.takeIf { it.isValid })
            } catch (e: Exception) {
                stateOf(record, null)
            }
        }
        _states.value = states
        if (serviceStarter != null && config.showNotifications && states.values.any { it.isActive }) {
            serviceStarter.invoke()
        }
    }

    private fun stateOf(record: TorrentRecord, handle: TorrentHandle?): TorrentState {
        val saved = record.savedUris.map { Uri.parse(it) }
        if (handle == null) {
            val total = if (record.phase == RecordPhase.COMPLETED) record.totalBytes else 0L
            return TorrentState(
                id = record.id,
                name = record.name ?: record.id,
                status = TorrentProgressMath.status(record.phase, record.error != null, record.userPaused, EngineState.UNKNOWN),
                totalBytes = total,
                downloadedBytes = total,
                downloadSpeedBytesPerSec = 0,
                uploadSpeedBytesPerSec = 0,
                peers = 0,
                seeds = 0,
                remainingTimeMillis = 0,
                files = emptyList(),
                destinationSubfolder = record.destinationSubfolder,
                savedFiles = saved,
                error = record.error
            )
        }
        val status = handle.status()
        val engineError = status.errorCode().takeIf { it.isError }?.message
        val error = record.error ?: engineError
        val paused = status.flags().and_(TorrentFlags.PAUSED).non_zero()
        val engineState = when (status.state()) {
            LtStatus.State.CHECKING_FILES, LtStatus.State.CHECKING_RESUME_DATA -> EngineState.CHECKING
            LtStatus.State.DOWNLOADING_METADATA -> EngineState.METADATA
            LtStatus.State.FINISHED, LtStatus.State.SEEDING -> EngineState.FINISHED
            LtStatus.State.DOWNLOADING -> EngineState.DOWNLOADING
            else -> EngineState.UNKNOWN
        }
        val hasMetadata = status.hasMetadata()
        val total = if (hasMetadata) status.totalWanted() else 0L
        val done = if (hasMetadata) status.totalWantedDone() else 0L
        val rate = status.downloadPayloadRate().toLong()
        val result = TorrentProgressMath.status(record.phase, error != null, paused || record.userPaused, engineState)
        val downloading = result == com.rarestardev.turbodownloader.torrent.TorrentDownloadStatus.DOWNLOADING
        return TorrentState(
            id = record.id,
            name = status.name()?.takeIf { it.isNotBlank() } ?: record.name ?: record.id,
            status = result,
            totalBytes = total,
            downloadedBytes = done,
            downloadSpeedBytesPerSec = if (downloading) rate else 0L,
            uploadSpeedBytesPerSec = status.uploadPayloadRate().toLong(),
            peers = (status.numPeers() - status.numSeeds()).coerceAtLeast(0),
            seeds = status.numSeeds(),
            remainingTimeMillis = if (downloading) TorrentProgressMath.remainingMillis(total, done, rate) else 0L,
            files = if (hasMetadata) filesOf(record.id, handle) else emptyList(),
            destinationSubfolder = record.destinationSubfolder,
            savedFiles = saved,
            error = error
        )
    }

    private fun filesOf(id: String, handle: TorrentHandle): List<TorrentFile> {
        val meta = synchronized(lock) { fileMeta[id] } ?: run {
            val storage = handle.torrentFile()?.files() ?: return emptyList()
            val list = (0 until storage.numFiles()).map {
                Triple(storage.filePath(it).replace('\\', '/'), storage.fileSize(it), storage.padFileAt(it))
            }
            synchronized(lock) { fileMeta[id] = list }
            list
        }
        val progress = handle.fileProgress(TorrentHandle.PIECE_GRANULARITY)
        val priorities = handle.filePriorities()
        // Pad files are an internal detail of hybrid v1/v2 torrents; indexes stay the torrent's own.
        return meta.mapIndexedNotNull { index, (path, size, pad) ->
            if (pad) return@mapIndexedNotNull null
            TorrentFile(
                index = index,
                path = path,
                sizeBytes = size,
                downloadedBytes = progress.getOrElse(index) { 0L },
                selected = priorities.getOrNull(index) != Priority.IGNORE
            )
        }
    }

    private fun fileCount(id: String, handle: TorrentHandle): Int? {
        fileMeta[id]?.let { return it.size }
        if (!handle.status().hasMetadata()) return null
        return handle.torrentFile()?.numFiles()
    }

    private fun idOf(handle: TorrentHandle): String? = synchronized(lock) {
        handles.entries.firstOrNull { it.value == handle }?.key
    }

    private fun priorities(wanted: BooleanArray): Array<Priority> =
        Array(wanted.size) { if (wanted[it]) Priority.DEFAULT else Priority.IGNORE }

    private companion object {
        const val TAG = "TurboTorrent"
        const val TICK_MILLIS = 1_000L
        const val RESUME_SAVE_TICKS = 30L
    }
}
