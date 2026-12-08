package com.rarestardev.turbodownloader.storage

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v4 (1.7.0) -> v5 (1.8.0): the `destinationSubfolder` column is added as NULL and Room
 * accepts the migrated schema (it validates the table against the v5 entity on open).
 */
@RunWith(AndroidJUnit4::class)
class DownloadDatabaseMigrationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName = "migration-test-v4.db"

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun createVersion4Database() {
        context.deleteDatabase(dbName)
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            // Exactly the tables of schemas/.../4.json.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `downloads` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, " +
                    "`fileName` TEXT NOT NULL, `totalBytes` INTEGER NOT NULL, `chunkCount` INTEGER NOT NULL, " +
                    "`status` TEXT NOT NULL, `pauseReason` TEXT NOT NULL, `etag` TEXT, `lastModified` TEXT, " +
                    "PRIMARY KEY(`id`))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `chunks` (`downloadId` TEXT NOT NULL, `index` INTEGER NOT NULL, " +
                    "`start` INTEGER NOT NULL, `end` INTEGER NOT NULL, `downloaded` INTEGER NOT NULL, " +
                    "`isCompleted` INTEGER NOT NULL, PRIMARY KEY(`downloadId`, `index`))"
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '4a8461d89ec8e286360945f0ae042cc3')"
            )
            db.execSQL(
                "INSERT INTO downloads VALUES ('q1', 'https://a.example/x.mkv', 'x.mkv', 1000, 2, " +
                    "'QUEUED', 'NONE', NULL, NULL)"
            )
            db.execSQL(
                "INSERT INTO downloads VALUES ('p1', 'https://a.example/y.mkv', 'y.mkv', 2000, 4, " +
                    "'PAUSED', 'MANUAL', '\"etag\"', NULL)"
            )
            db.execSQL("INSERT INTO chunks VALUES ('p1', 0, 0, 999, 500, 0)")
            db.version = 4
        }
    }

    @Test
    fun migrate4To5_keepsRows_withNullSubfolder_andNewRowsStoreIt() = runBlocking {
        createVersion4Database()

        val db = Room.databaseBuilder(context, DownloadDatabase::class.java, dbName)
            .addMigrations(*DownloadDatabase.ALL_MIGRATIONS)
            .build()
        try {
            val dao = db.dao()
            val queued = dao.getDownload("q1")
            val paused = dao.getDownload("p1")
            assertNotNull(queued)
            assertNotNull(paused)
            assertNull(queued!!.destinationSubfolder)
            assertNull(paused!!.destinationSubfolder)
            assertEquals("\"etag\"", paused.etag)
            assertEquals(1, dao.getChunks("p1").size)
            assertEquals(5, db.openHelper.readableDatabase.version)

            dao.insertDownload(queued.copy(id = "n1", destinationSubfolder = "روناک فیلم/Silo"))
            assertEquals("روناک فیلم/Silo", dao.getDownload("n1")!!.destinationSubfolder)
        } finally {
            db.close()
        }
    }
}
