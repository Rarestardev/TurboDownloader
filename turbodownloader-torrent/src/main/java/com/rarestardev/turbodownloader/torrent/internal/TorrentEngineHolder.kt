package com.rarestardev.turbodownloader.torrent.internal

import android.content.Context
import java.io.File

/** The process-wide [TorrentEngine], shared by every TurboTorrent instance and [TorrentService]. */
internal object TorrentEngineHolder {
    @Volatile
    private var engine: TorrentEngine? = null

    /**
     * Returns the running engine (applying [config] when given) or creates and starts one.
     * Pieces, resume data and records live in `noBackupFilesDir/turbotorrent`.
     */
    @Synchronized
    fun getOrCreate(context: Context, config: TorrentConfig?): TorrentEngine {
        engine?.takeIf { !it.isReleased }?.let { running ->
            config?.let { running.applyConfig(it) }
            return running
        }
        val app = context.applicationContext
        val created = TorrentEngine(
            context = app,
            config = config ?: TorrentConfig(),
            rootDir = File(app.noBackupFilesDir, "turbotorrent"),
            serviceStarter = { TorrentService.start(app) }
        )
        created.start()
        engine = created
        return created
    }
}
