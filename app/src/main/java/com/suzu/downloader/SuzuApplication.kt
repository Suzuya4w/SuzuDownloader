package com.suzu.downloader

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.network.NewPipeDownloader
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.ui.util.LocaleHelper
import org.schabi.newpipe.extractor.NewPipe

val Context.preferencesDataStore: DataStore<Preferences> by preferencesDataStore(name = "suzu_preferences")

class SuzuApplication : Application(), ImageLoaderFactory {

    lateinit var database: AppDatabase
        private set

    lateinit var downloadRepository: DownloadRepository
        private set

    lateinit var userPreferencesRepository: UserPreferencesRepository
        private set

    override fun attachBaseContext(base: Context) {
        val appLanguage = UserPreferencesRepository.getAppLanguageSync(base)
        val context = LocaleHelper.applyLocale(base, appLanguage)
        super.attachBaseContext(context)
    }

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        downloadRepository = DownloadRepository(database.downloadHistoryDao())
        userPreferencesRepository = UserPreferencesRepository(preferencesDataStore, this)

        // Inisialisasi NewPipeExtractor untuk ekstraksi YouTube native di perangkat
        try {
            NewPipe.init(NewPipeDownloader(NetworkClientProvider.defaultClient))
        } catch (_: Exception) {
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(true)
            .build()
    }
}
