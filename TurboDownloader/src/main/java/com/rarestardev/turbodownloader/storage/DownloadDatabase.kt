package com.rarestardev.turbodownloader.storage

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rarestardev.turbodownloader.storage.converter.DownloadConverters

@Database(
    entities = [
        DownloadEntity::class,
        ChunkEntity::class
    ],
    version = 4
)
@TypeConverters(DownloadConverters::class)
abstract class DownloadDatabase : RoomDatabase() {

    abstract fun dao(): DownloadDao

    companion object {

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    ALTER TABLE downloads
                    ADD COLUMN pauseReason TEXT NOT NULL DEFAULT 'NONE'
                    """.trimIndent()
                )
            }
        }

        /**
         * v3 -> v4 (TurboDownloader 1.6.0): adds the nullable `etag` and `lastModified` columns
         * used for `If-Range`. Existing rows get NULL; their validator is filled from the first
         * successful response after the upgrade. No data is lost and no row is recreated.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN etag TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN lastModified TEXT")
            }
        }

        /**
         * Every migration of this database, in order. Pass it to
         * `Room.databaseBuilder(...).addMigrations(*ALL_MIGRATIONS)` so every builder of
         * `chunk_downloads.db` stays in sync.
         */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_2_3, MIGRATION_3_4)
    }
}
