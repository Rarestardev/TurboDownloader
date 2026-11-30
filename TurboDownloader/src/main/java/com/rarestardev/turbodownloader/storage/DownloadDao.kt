package com.rarestardev.turbodownloader.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.rarestardev.turbodownloader.state.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(download: DownloadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunk(chunk: ChunkEntity)

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getDownload(id: String): DownloadEntity?

    @Query("SELECT * FROM chunks WHERE downloadId = :id")
    suspend fun getChunks(id: String): List<ChunkEntity>

    @Query("UPDATE downloads SET status = :status WHERE id = :id")
    suspend fun updateStatus(
        id: String,
        status: String
    )

    @Query("""
        UPDATE downloads
        SET status = :status,
            pauseReason = :reason
        WHERE id = :id
    """)
    suspend fun updateStatusAndPauseReason(
        id: String,
        status: String,
        reason: String
    )

    @Query("SELECT * FROM downloads")
    suspend fun getAllDownloadsOnce(): List<DownloadEntity>

    /**
     * Saves the remote validators used for `If-Range` (since 1.6.0).
     * Called when the first successful response of a download that had none is received.
     */
    @Query("UPDATE downloads SET etag = :etag, lastModified = :lastModified WHERE id = :id")
    suspend fun updateValidators(
        id: String,
        etag: String?,
        lastModified: String?
    )

    /**
     * Saves the size, chunk count and validators found by a late HEAD request (since 1.6.0).
     * Used when the HEAD request at enqueue time failed and the transfer looked the file up
     * again before creating its chunks.
     */
    @Query(
        """
        UPDATE downloads SET totalBytes = :totalBytes, chunkCount = :chunkCount,
        etag = :etag, lastModified = :lastModified WHERE id = :id
        """
    )
    suspend fun updateRemoteInfo(
        id: String,
        totalBytes: Long,
        chunkCount: Int,
        etag: String?,
        lastModified: String?
    )

    @Query("SELECT * FROM downloads")
    fun getAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = :status")
    fun getAllQueuedDownloads(
        status: DownloadStatus = DownloadStatus.QUEUED
    ): Flow<List<DownloadEntity>>

    @Query("DELETE FROM chunks WHERE downloadId = :id")
    suspend fun deleteChunks(id: String)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteDownload(id: String)
}