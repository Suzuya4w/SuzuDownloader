package com.suzu.downloader.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.suzu.downloader.data.local.dao.DownloadHistoryDao
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity

@Database(
    entities = [DownloadHistoryEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloadHistoryDao(): DownloadHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "suzu_downloader.db",
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
