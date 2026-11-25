package com.suzu.downloader.data.repository

import com.suzu.downloader.data.local.dao.DownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import kotlinx.coroutines.flow.Flow

class DownloadRepository(
    private val dao: DownloadHistoryDao,
) {
    fun getAllHistory(): Flow<List<DownloadHistoryEntity>> = dao.getAllHistory()

    suspend fun getAllHistoryList(): List<DownloadHistoryEntity> = dao.getAllHistoryList()

    fun getVaultHistory(): Flow<List<DownloadHistoryEntity>> = dao.getVaultHistory()

    suspend fun getVaultHistoryList(): List<DownloadHistoryEntity> = dao.getVaultHistoryList()

    suspend fun updateVaultStatus(id: Long, isVault: Boolean): Int = dao.updateVaultStatus(id, isVault)

    suspend fun updateMediaUriAndVault(id: Long, mediaUri: String, isVault: Boolean): Int = dao.updateMediaUriAndVault(id, mediaUri, isVault)

    fun getActiveQueueFlow(): Flow<List<DownloadHistoryEntity>> = dao.getActiveQueueFlow()

    suspend fun getActiveQueueList(): List<DownloadHistoryEntity> = dao.getActiveQueueList()

    fun getPausedDownloads(): Flow<List<DownloadHistoryEntity>> = dao.getPausedDownloads()

    suspend fun getPausedDownloadsList(): List<DownloadHistoryEntity> = dao.getPausedDownloadsList()

    suspend fun getTasksByStatus(status: String): List<DownloadHistoryEntity> = dao.getTasksByStatus(status)

    suspend fun countByStatus(status: String): Int = dao.countByStatus(status)

    suspend fun getOldestQueuedTasks(limit: Int): List<DownloadHistoryEntity> = dao.getOldestQueuedTasks(limit)

    suspend fun getScheduledTasksDue(now: Long): List<DownloadHistoryEntity> = dao.getScheduledTasksDue(now)

    suspend fun activateScheduledTasks(now: Long): Int = dao.activateScheduledTasks(now)

    suspend fun updateStatus(id: Long, status: String): Int = dao.updateStatus(id, status)

    suspend fun updateRunning(id: Long, workId: String): Int = dao.updateRunning(id, workId)

    suspend fun updateProgress(id: Long, downloadedBytes: Long, totalBytes: Long): Int = dao.updateProgress(id, downloadedBytes, totalBytes)

    suspend fun updateTimestamp(id: Long, timestamp: Long): Int = dao.updateTimestamp(id, timestamp)

    suspend fun updateDirectMediaUrl(id: Long, directMediaUrl: String): Int = dao.updateDirectMediaUrl(id, directMediaUrl)

    suspend fun updateMediaUrls(id: Long, directMediaUrl: String, audioUrl: String?): Int = dao.updateMediaUrls(id, directMediaUrl, audioUrl)

    suspend fun getById(id: Long): DownloadHistoryEntity? = dao.getById(id)

    suspend fun getByWorkId(workId: String): DownloadHistoryEntity? = dao.getByWorkId(workId)

    suspend fun getCompletedBySourceUrl(sourceUrl: String): List<DownloadHistoryEntity> = dao.getCompletedBySourceUrl(sourceUrl)

    suspend fun deletePausedOrFailed(fileName: String, sourceUrl: String?): Int = dao.deletePausedOrFailed(fileName, sourceUrl)

    suspend fun existsByFileName(fileName: String): Boolean = dao.countByFileName(fileName) > 0

    suspend fun insert(item: DownloadHistoryEntity): Long = dao.insert(item)

    suspend fun insertAll(items: List<DownloadHistoryEntity>): List<Long> = dao.insertAll(items)

    suspend fun deleteById(id: Long): Int = dao.deleteById(id)

    suspend fun clearCompletedHistory(): Int = dao.clearCompletedHistory()

    suspend fun clearAll(): Int = dao.clearAll()

    fun getDao(): DownloadHistoryDao = dao
}
