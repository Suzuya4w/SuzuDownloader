package com.suzu.downloader.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.suzu.downloader.adblock.BraveAdblockManager
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.local.PersistentHistoryIndex
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.CookieStorageRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.ui.viewer.LocalPlaylistStore

/**
 * Kontainer Dependency Injection manual tingkat aplikasi untuk memusatkan dependensi
 * tanpa coupling ke singleton statis di dalam Activity, ViewModel, atau Worker.
 */
class AppContainer(
    context: Context,
    preferencesDataStore: DataStore<Preferences>,
) {
    private val appContext = context.applicationContext

    init {
        PersistentHistoryIndex.init(appContext)
    }

    val database: AppDatabase by lazy {
        AppDatabase.getInstance(appContext)
    }

    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(database.downloadHistoryDao())
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(preferencesDataStore, appContext)
    }

    val cookieStorageRepository: CookieStorageRepository by lazy {
        CookieStorageRepository.getInstance(appContext)
    }

    val mediaStoreManager: MediaStoreManager by lazy {
        MediaStoreManager(appContext)
    }

    val adblockManager: BraveAdblockManager by lazy {
        BraveAdblockManager.getInstance(appContext)
    }

    val localPlaylistStore: LocalPlaylistStore = LocalPlaylistStore()
}
