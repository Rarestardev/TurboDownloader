package com.rarestardev.turbodownloader.api

import android.annotation.SuppressLint
import android.content.Context
import androidx.room.Room
import com.rarestardev.turbodownloader.core.DownloadManager
import com.rarestardev.turbodownloader.listener.DownloadNotificationListener
import com.rarestardev.turbodownloader.service.DownloadManagerHolder
import com.rarestardev.turbodownloader.storage.DownloadDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@SuppressLint("StaticFieldLeak")
object ChunkDownloadApi {

    private var listener: DownloadNotificationListener? = null

    @Synchronized
    fun get(
        context: Context
    ): DownloadManager {

        if (DownloadManagerHolder.manager == null) {

            val appContext =
                context.applicationContext

            val db =
                Room.databaseBuilder(
                    appContext,
                    DownloadDatabase::class.java,
                    "chunk_downloads.db"
                )
                    .addMigrations(*DownloadDatabase.ALL_MIGRATIONS) // v2->v3->v4, see DownloadDatabase
                    .build()

            val scope =
                CoroutineScope(
                    Dispatchers.IO +
                            SupervisorJob()
                )


            DownloadManagerHolder.manager =
                DownloadManager(
                    db.dao(),
                    scope,
                    appContext
                )
        }

        return DownloadManagerHolder.manager!!
    }

    fun setNotificationListener(
        listener: DownloadNotificationListener
    ) {
        this.listener = listener
    }


    fun getNotificationListener():
            DownloadNotificationListener? {

        return listener
    }
}