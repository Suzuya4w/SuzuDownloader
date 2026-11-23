package com.suzu.downloader.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "download_history")
data class DownloadHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val fileName: String,
    val platform: String,
    val thumbnailUri: String? = null,
    val mediaUri: String,
    val isVideo: Boolean = true,
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "COMPLETED")
    val status: String = "COMPLETED", // "COMPLETED", "FAILED", "PAUSED"
    @ColumnInfo(defaultValue = "NULL")
    val sourceUrl: String? = null,
    @ColumnInfo(defaultValue = "NULL")
    val errorMessage: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isAudioOnly: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val downloadedBytes: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val totalBytes: Long = 0L,
    @ColumnInfo(defaultValue = "NULL")
    val workId: String? = null,
    @ColumnInfo(defaultValue = "NULL")
    val scheduledTime: Long? = null,
    @ColumnInfo(defaultValue = "ANY")
    val networkRequirement: String = "ANY", // "ANY", "WIFI_ONLY"
    @ColumnInfo(defaultValue = "NULL")
    val directMediaUrl: String? = null,
    @ColumnInfo(defaultValue = "NULL")
    val customTitle: String? = null,
    @ColumnInfo(defaultValue = "NULL")
    val audioUrl: String? = null,
    @ColumnInfo(defaultValue = "NULL")
    val parentTaskId: Long? = null,
    @ColumnInfo(defaultValue = "NULL")
    val preferredQuality: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isVault: Boolean = false,
    @ColumnInfo(defaultValue = "NULL")
    val headersJson: String? = null,
)
