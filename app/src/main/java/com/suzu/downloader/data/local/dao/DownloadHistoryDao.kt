package com.suzu.downloader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadHistoryDao {
    @Query("SELECT * FROM download_history WHERE status IN ('COMPLETED', 'FAILED') AND isVault = 0 ORDER BY timestamp DESC")
    fun getAllHistory(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE status IN ('COMPLETED', 'FAILED') AND isVault = 0 ORDER BY timestamp DESC")
    suspend fun getAllHistoryList(): List<DownloadHistoryEntity>

    @Query("SELECT * FROM download_history WHERE status IN ('COMPLETED', 'FAILED') AND isVault = 1 ORDER BY timestamp DESC")
    fun getVaultHistory(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE status IN ('COMPLETED', 'FAILED') AND isVault = 1 ORDER BY timestamp DESC")
    suspend fun getVaultHistoryList(): List<DownloadHistoryEntity>

    @Query("SELECT * FROM download_history WHERE status IN ('QUEUED', 'RUNNING', 'SCHEDULED', 'PAUSED') ORDER BY timestamp ASC, id ASC")
    fun getActiveQueueFlow(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE status IN ('QUEUED', 'RUNNING', 'SCHEDULED', 'PAUSED') ORDER BY timestamp ASC, id ASC")
    suspend fun getActiveQueueList(): List<DownloadHistoryEntity>

    @Query("SELECT * FROM download_history WHERE status = 'PAUSED' ORDER BY timestamp DESC")
    fun getPausedDownloads(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE status = 'PAUSED'")
    suspend fun getPausedDownloadsList(): List<DownloadHistoryEntity>

    @Query("SELECT * FROM download_history WHERE status = :status ORDER BY timestamp ASC, id ASC")
    suspend fun getTasksByStatus(status: String): List<DownloadHistoryEntity>

    @Query("SELECT COUNT(*) FROM download_history WHERE status = :status")
    suspend fun countByStatus(status: String): Int

    @Query("SELECT * FROM download_history WHERE status = 'QUEUED' ORDER BY timestamp ASC, id ASC LIMIT :limit")
    suspend fun getOldestQueuedTasks(limit: Int): List<DownloadHistoryEntity>

    @Query("SELECT * FROM download_history WHERE status = 'SCHEDULED' AND scheduledTime IS NOT NULL AND scheduledTime <= :now ORDER BY timestamp ASC, id ASC")
    suspend fun getScheduledTasksDue(now: Long): List<DownloadHistoryEntity>

    @Query("UPDATE download_history SET status = 'QUEUED' WHERE status = 'SCHEDULED' AND scheduledTime IS NOT NULL AND scheduledTime <= :now")
    suspend fun activateScheduledTasks(now: Long): Int

    @Query("UPDATE download_history SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String): Int

    @Query("UPDATE download_history SET status = 'FAILED', errorMessage = COALESCE(:errorMessage, errorMessage) WHERE id = :id")
    suspend fun markFailed(id: Long, errorMessage: String?): Int

    @Query("UPDATE download_history SET status = 'RUNNING', workId = :workId WHERE id = :id")
    suspend fun updateRunning(id: Long, workId: String): Int

    @Query("UPDATE download_history SET downloadedBytes = :downloadedBytes, totalBytes = :totalBytes WHERE id = :id")
    suspend fun updateProgress(id: Long, downloadedBytes: Long, totalBytes: Long): Int

    @Query("UPDATE download_history SET timestamp = :timestamp WHERE id = :id")
    suspend fun updateTimestamp(id: Long, timestamp: Long): Int

    @Query("UPDATE download_history SET directMediaUrl = :directMediaUrl WHERE id = :id")
    suspend fun updateDirectMediaUrl(id: Long, directMediaUrl: String): Int

    @Query("UPDATE download_history SET directMediaUrl = :directMediaUrl, audioUrl = :audioUrl WHERE id = :id")
    suspend fun updateMediaUrls(id: Long, directMediaUrl: String, audioUrl: String?): Int

    @Query("SELECT * FROM download_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadHistoryEntity?

    @Query("SELECT * FROM download_history WHERE workId = :workId LIMIT 1")
    suspend fun getByWorkId(workId: String): DownloadHistoryEntity?

    @Query("SELECT * FROM download_history WHERE sourceUrl = :sourceUrl AND status = 'COMPLETED' ORDER BY id ASC")
    suspend fun getCompletedBySourceUrl(sourceUrl: String): List<DownloadHistoryEntity>

    @Query("SELECT COUNT(*) FROM download_history WHERE fileName = :fileName AND status = 'COMPLETED'")
    suspend fun countByFileName(fileName: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: DownloadHistoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<DownloadHistoryEntity>): List<Long>

    @Query("DELETE FROM download_history WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM download_history WHERE status IN ('PAUSED', 'FAILED') AND (fileName = :fileName OR (:sourceUrl IS NOT NULL AND :sourceUrl != '' AND sourceUrl = :sourceUrl))")
    suspend fun deletePausedOrFailed(fileName: String, sourceUrl: String?): Int

    @Query("UPDATE download_history SET isVault = :isVault WHERE id = :id")
    suspend fun updateVaultStatus(id: Long, isVault: Boolean): Int

    @Query("UPDATE download_history SET mediaUri = :mediaUri, isVault = :isVault WHERE id = :id")
    suspend fun updateMediaUriAndVault(id: Long, mediaUri: String, isVault: Boolean): Int

    @Query("DELETE FROM download_history WHERE status IN ('COMPLETED', 'FAILED') AND isVault = 0")
    suspend fun clearCompletedHistory(): Int

    @Query("DELETE FROM download_history")
    suspend fun clearAll(): Int
}
