package com.suzu.downloader.data.local.entity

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
)
