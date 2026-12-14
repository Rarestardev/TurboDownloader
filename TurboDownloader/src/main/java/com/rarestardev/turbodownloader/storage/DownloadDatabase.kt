package com.rarestardev.turbodownloader.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rarestardev.turbodownloader.state.DownloadStatus
import com.rarestardev.turbodownloader.storage.converter.DownloadConverters

/**
 * Room database of the library (`chunk_downloads.db`, schema version 5) with its migrations.
 *
 * This is a library internal. It is public only for compatibility with earlier releases; apps
 * should use [com.rarestardev.turbodownloader.core.TurboDownloader] instead.
 */
@Database(
    entities = [
        DownloadEntity::class,
        ChunkEntity::class
    ],
    version = 5
)
@TypeConverters(DownloadConverters::class)
abstract class DownloadDatabase : RoomDatabase() {

    /** Returns the DAO for downloads and chunks. */
    abstract fun dao(): DownloadDao

    /** Database name, migrations and the factory used by the library. */
    companion object {

        /** File name of the database. */
        const val DB_NAME = "chunk_downloads.db"

        /**
         * v1 (library 1.2.1–1.2.3) -> v2 (library 1.4.0). The 1.4.0 release only
         * bumped the `@Database` version; the columns were unchanged. Room still
         * needs an explicit migration or it cannot open a v1 `chunk_downloads.db`
         * (the error hosts saw after jumping to 1.6.1: "A migration from 1 to 4
         * was required but not found").
         *
         * The table is rebuilt so `status` is TEXT using the [DownloadStatus]
         * name. A v1 database created without a TypeConverter may have stored
         * the enum ordinal (INTEGER); those values also match `'0'`..`'6'` here.
         * Names already stored as text are kept. The result matches the exported
         * v2 schema.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloads_new` (
                      `id` TEXT NOT NULL,
                      `url` TEXT NOT NULL,
                      `fileName` TEXT NOT NULL,
                      `totalBytes` INTEGER NOT NULL,
                      `chunkCount` INTEGER NOT NULL,
                      `status` TEXT NOT NULL,
                      PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `downloads_new` (
                      `id`, `url`, `fileName`, `totalBytes`, `chunkCount`, `status`
                    )
                    SELECT
                      `id`, `url`, `fileName`, `totalBytes`, `chunkCount`,
                      ${DownloadStatusLegacyMapper.statusCaseSql()}
                    FROM `downloads`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `downloads`")
                db.execSQL("ALTER TABLE `downloads_new` RENAME TO `downloads`")
            }
        }

        /** v2 -> v3: adds the `pauseReason` column. */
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
         * v4 -> v5 (TurboDownloader 1.8.0): adds the nullable `destinationSubfolder` column.
         * Existing rows get NULL, which means the `Download` root, so queued, paused and failed
         * downloads saved by 1.7.x still finish exactly where they did before.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN destinationSubfolder TEXT")
            }
        }

        /**
         * Every migration of this database, in order. Use [open] so every
         * builder of [DB_NAME] stays in sync (v1 -> v2 -> v3 -> v4 -> v5).
         */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5
        )

        /**
         * Opens [DB_NAME] and applies [ALL_MIGRATIONS].
         *
         * [RoomDatabase.Builder.fallbackToDestructiveMigration] and
         * [RoomDatabase.Builder.fallbackToDestructiveMigrationOnDowngrade]
         * are last resorts only. This database holds resumable chunk state,
         * so dropping it loses in-flight resume data but never the finished
         * files on disk.
         */
        fun open(context: Context): DownloadDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                DownloadDatabase::class.java,
                DB_NAME
            )
                .addMigrations(*ALL_MIGRATIONS)
                .fallbackToDestructiveMigrationOnDowngrade(true)
                .fallbackToDestructiveMigration(true)
                .build()
        }
    }
}
