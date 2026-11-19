package com.suzu.downloader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadHistoryDao {
    @Query("SELECT * FROM download_history WHERE status != 'PAUSED' ORDER BY timestamp DESC")
    fun getAllHistory(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE status != 'PAUSED'")
    suspend fun getAllHistoryList(): List<DownloadHistoryEntity>

    @Query("SELECT * FROM download_history WHERE status = 'PAUSED' ORDER BY timestamp DESC")
    fun getPausedDownloads(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE status = 'PAUSED'")
    suspend fun getPausedDownloadsList(): List<DownloadHistoryEntity>

    @Query("SELECT * FROM download_history WHERE sourceUrl = :sourceUrl AND status = 'COMPLETED' ORDER BY id ASC")
    suspend fun getCompletedBySourceUrl(sourceUrl: String): List<DownloadHistoryEntity>

    @Query("SELECT COUNT(*) FROM download_history WHERE fileName = :fileName")
    suspend fun countByFileName(fileName: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: DownloadHistoryEntity): Long

    @Query("DELETE FROM download_history WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM download_history WHERE (status = 'PAUSED' OR status = 'FAILED') AND (fileName = :fileName OR sourceUrl = :sourceUrl)")
    suspend fun deletePausedOrFailed(fileName: String, sourceUrl: String?): Int

    @Query("DELETE FROM download_history")
    suspend fun clearAll(): Int
}
