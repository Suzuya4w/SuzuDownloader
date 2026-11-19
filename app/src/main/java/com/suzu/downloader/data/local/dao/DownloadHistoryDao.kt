package com.suzu.downloader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadHistoryDao {
    @Query("SELECT * FROM download_history ORDER BY timestamp DESC")
    fun getAllHistory(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history")
    suspend fun getAllHistoryList(): List<DownloadHistoryEntity>

    @Query("SELECT COUNT(*) FROM download_history WHERE fileName = :fileName")
    suspend fun countByFileName(fileName: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: DownloadHistoryEntity): Long

    @Query("DELETE FROM download_history WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM download_history")
    suspend fun clearAll(): Int
}
