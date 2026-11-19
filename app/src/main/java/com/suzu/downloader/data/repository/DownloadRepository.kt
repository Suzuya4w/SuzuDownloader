package com.suzu.downloader.data.repository

import com.suzu.downloader.data.local.dao.DownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import kotlinx.coroutines.flow.Flow

class DownloadRepository(
    private val dao: DownloadHistoryDao,
) {
    fun getAllHistory(): Flow<List<DownloadHistoryEntity>> = dao.getAllHistory()

    suspend fun getAllHistoryList(): List<DownloadHistoryEntity> = dao.getAllHistoryList()

    fun getPausedDownloads(): Flow<List<DownloadHistoryEntity>> = dao.getPausedDownloads()

    suspend fun getPausedDownloadsList(): List<DownloadHistoryEntity> = dao.getPausedDownloadsList()

    suspend fun getCompletedBySourceUrl(sourceUrl: String): List<DownloadHistoryEntity> = dao.getCompletedBySourceUrl(sourceUrl)

    suspend fun deletePausedOrFailed(fileName: String, sourceUrl: String?): Int = dao.deletePausedOrFailed(fileName, sourceUrl)

    suspend fun existsByFileName(fileName: String): Boolean = dao.countByFileName(fileName) > 0

    suspend fun insert(item: DownloadHistoryEntity): Long = dao.insert(item)

    suspend fun deleteById(id: Long): Int = dao.deleteById(id)

    suspend fun clearAll(): Int = dao.clearAll()
}
