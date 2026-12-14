package com.rarestardev.turbodownloader.torrent.internal

import java.io.File
import java.io.IOException
import java.util.Properties

/** Persistent phase of a torrent record (what survives process death). */
internal enum class RecordPhase {
    /** Downloading, paused or failed; the torrent is in the libtorrent session. */
    ACTIVE,

    /** Finished downloading; copying the files into `Download` (repeated after a restart). */
    SAVING,

    /** Saved into `Download`; the private copy is deleted and only this record is kept. */
    COMPLETED
}

/**
 * Everything needed to restore one torrent after process death. Pieces themselves are restored
 * by libtorrent from the resume data and the files on disk.
 *
 * @property magnetUri the magnet link, or null for a torrent added from a .torrent file (its
 * bytes are kept next to the record).
 * @property selectedFiles indexes chosen with `selectFiles`; null means every file.
 * @property totalBytes size of the selected files, saved when the torrent completes.
 */
internal data class TorrentRecord(
    val id: String,
    val name: String?,
    val magnetUri: String?,
    val destinationSubfolder: String?,
    val selectedFiles: List<Int>?,
    val phase: RecordPhase,
    val userPaused: Boolean,
    val error: String?,
    val savedUris: List<String>,
    val addedAtMillis: Long,
    val totalBytes: Long = 0L
)

/**
 * Stores [TorrentRecord]s as small `.properties` files, plus the libtorrent resume data and the
 * original .torrent bytes, in [dir]. Plain java.io, so it is unit tested on the JVM.
 *
 * Every write goes to a temporary file first and is then renamed, so a crash never leaves a
 * half-written record.
 */
internal class TorrentRecordStore(private val dir: File) {

    fun loadAll(): List<TorrentRecord> {
        val files = dir.listFiles { file -> file.name.endsWith(RECORD_SUFFIX) } ?: return emptyList()
        return files.mapNotNull { file -> runCatching { read(file) }.getOrNull() }
            .sortedBy { it.addedAtMillis }
    }

    fun save(record: TorrentRecord) {
        val props = Properties()
        props["id"] = record.id
        record.name?.let { props["name"] = it }
        record.magnetUri?.let { props["magnet"] = it }
        record.destinationSubfolder?.let { props["subfolder"] = it }
        record.selectedFiles?.let { props["selected"] = it.joinToString(",") }
        props["phase"] = record.phase.name
        props["paused"] = record.userPaused.toString()
        record.error?.let { props["error"] = it }
        props["savedCount"] = record.savedUris.size.toString()
        record.savedUris.forEachIndexed { index, uri -> props["saved.$index"] = uri }
        props["addedAt"] = record.addedAtMillis.toString()
        props["total"] = record.totalBytes.toString()
        atomicWrite(recordFile(record.id)) { out -> props.store(out, "TurboTorrent record") }
    }

    fun delete(id: String) {
        recordFile(id).delete()
        resumeFile(id).delete()
        torrentFile(id).delete()
    }

    fun writeResumeData(id: String, bytes: ByteArray) = atomicWrite(resumeFile(id)) { it.write(bytes) }

    fun readResumeData(id: String): ByteArray? = resumeFile(id).takeIf { it.isFile }?.readBytes()

    fun deleteResumeData(id: String) {
        resumeFile(id).delete()
    }

    fun writeTorrentFile(id: String, bytes: ByteArray) = atomicWrite(torrentFile(id)) { it.write(bytes) }

    fun readTorrentFile(id: String): ByteArray? = torrentFile(id).takeIf { it.isFile }?.readBytes()

    private fun read(file: File): TorrentRecord {
        val props = Properties()
        file.inputStream().use { props.load(it) }
        val id = props.getProperty("id") ?: throw IOException("record without id: $file")
        val savedCount = props.getProperty("savedCount")?.toIntOrNull() ?: 0
        return TorrentRecord(
            id = id,
            name = props.getProperty("name"),
            magnetUri = props.getProperty("magnet"),
            destinationSubfolder = props.getProperty("subfolder"),
            selectedFiles = props.getProperty("selected")?.let { value ->
                if (value.isEmpty()) emptyList() else value.split(',').mapNotNull { it.trim().toIntOrNull() }
            },
            phase = props.getProperty("phase")?.let { name ->
                RecordPhase.entries.firstOrNull { it.name == name }
            } ?: RecordPhase.ACTIVE,
            userPaused = props.getProperty("paused")?.toBoolean() ?: false,
            error = props.getProperty("error"),
            savedUris = (0 until savedCount).mapNotNull { props.getProperty("saved.$it") },
            addedAtMillis = props.getProperty("addedAt")?.toLongOrNull() ?: 0L,
            totalBytes = props.getProperty("total")?.toLongOrNull() ?: 0L
        )
    }

    private fun atomicWrite(target: File, write: (java.io.OutputStream) -> Unit) {
        dir.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.outputStream().use(write)
        if (!tmp.renameTo(target)) {
            // Windows (JVM unit tests) cannot rename over an existing file.
            target.delete()
            if (!tmp.renameTo(target)) throw IOException("cannot write $target")
        }
    }

    private fun recordFile(id: String) = File(dir, id + RECORD_SUFFIX)
    private fun resumeFile(id: String) = File(dir, "$id.resume")
    private fun torrentFile(id: String) = File(dir, "$id.torrent")

    private companion object {
        const val RECORD_SUFFIX = ".record"
    }
}
