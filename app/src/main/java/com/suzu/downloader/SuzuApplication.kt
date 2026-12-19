package com.suzu.downloader

import android.app.Application
import android.content.Context
import android.os.Build
import android.webkit.WebView
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.VideoFrameDecoder
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.network.NewPipeDownloader
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.CookieStorageRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.di.AppContainer
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.util.AppStrings
import com.suzu.downloader.ui.util.LocaleHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.NewPipe

val Context.preferencesDataStore: DataStore<Preferences> by preferencesDataStore(name = "suzu_preferences")

class SuzuApplication : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    val containerOrNull: AppContainer?
        get() = if (::container.isInitialized) container else null

    val database: AppDatabase
        get() = container.database

    val downloadRepository: DownloadRepository
        get() = container.downloadRepository

    val userPreferencesRepository: UserPreferencesRepository
        get() = container.userPreferencesRepository

    val cookieStorageRepository: CookieStorageRepository
        get() = container.cookieStorageRepository

    override fun attachBaseContext(base: Context) {
        val appLanguage = UserPreferencesRepository.getAppLanguageSync(base)
        val context = LocaleHelper.applyLocale(base, appLanguage)
        super.attachBaseContext(context)
    }

    override fun onCreate() {
        super.onCreate()
        AppStrings.init(this)

        // Rule: Multi-process WebView isolation untuk proses :auth
        if (isAuthProcess()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WebView.setDataDirectorySuffix("auth")
            }
            // Hindari inisialisasi Room DB, NewPipe, dsb. pada proses :auth demi menjaga RAM 0 KB saat selesai
            return
        }

        container = AppContainer(this, preferencesDataStore)
        RarRelayClient.setAuthPin(UserPreferencesRepository.getRarRelayPinSync(this))
        // Akses awal dependensi inti agar siap digunakan lintas komponen
        container.database
        container.downloadRepository
        container.userPreferencesRepository
        container.cookieStorageRepository

        // Inisialisasi konfigurasi jaringan tersentralisasi (DoH, Proxy, Speed Limiter)
        val initialNetworkConfig = UserPreferencesRepository.getNetworkConfigSync(this)
        NetworkClientProvider.applyConfig(initialNetworkConfig)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                userPreferencesRepository.migrateSensitivePreferencesIfNeeded()
            } catch (_: Exception) {
            }
            // Pre-inisialisasi mesin Adblock di background agar In-App WebView tidak menunggu saat dibuka
            try {
                val adblock = container.adblockManager
                // Jika belum pernah diperbarui sama sekali (fresh install) atau sudah kedaluwarsa > 3 hari,
                // langsung perbarui di background saat aplikasi dibuka agar tidak tertahan antrean WorkManager OEM.
                val lastUpdate = UserPreferencesRepository.getLastAdblockUpdateTimestampSync(this@SuzuApplication)
                val staleThresholdMs = 3L * 24L * 60L * 60L * 1000L
                if (lastUpdate <= 0L || (System.currentTimeMillis() - lastUpdate) > staleThresholdMs) {
                    adblock.updateFilterLists(this@SuzuApplication)
                }
            } catch (_: Throwable) {
            }
            // Pre-warm auto-discovery PC/Laptop RAR Relay di background agar langsung siap saat memutar RAR
            try {
                val rarMode = UserPreferencesRepository.getRarBufferingModeSync(this@SuzuApplication)
                if (rarMode != com.suzu.downloader.data.preferences.RarBufferingMode.DEVICE_ONLY) {
                    val manualHost = UserPreferencesRepository.getRarRelayManualHostSync(this@SuzuApplication)
                    com.suzu.downloader.sniffer.RarRelayClient.resolveActiveRelay(
                        manualHostInput = manualHost,
                        forceRefresh = false,
                    )
                }
            } catch (_: Throwable) {
            }
        }

        // Inisialisasi StreamPlaylistRepository, MusicRadioRepository, SnifferCacheRepository, BrowserBookmarkRepository & LocalZipStreamServer
        com.suzu.downloader.data.repository.StreamPlaylistRepository.init(this)
        com.suzu.downloader.data.repository.MusicRadioRepository.init(this)
        com.suzu.downloader.data.repository.SnifferCacheRepository.init(this)
        com.suzu.downloader.data.repository.BrowserBookmarkRepository.init(this)
        com.suzu.downloader.service.AudioEffectsController.init(this)
        com.suzu.downloader.sniffer.LocalZipStreamServer.init(this)

        // Pulihkan otomatis playlist, lagu disukai, & bookmark browser dari snapshot auto-backup pada instalasi baru
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                com.suzu.downloader.data.backup.MusicPlaylistBackupManager
                    .autoRestoreOnFreshInstallIfEnabled(this@SuzuApplication)
            } catch (_: Throwable) {
            }
            try {
                com.suzu.downloader.data.backup.BrowserBookmarkBackupManager
                    .autoRestoreOnFreshInstallIfEnabled(this@SuzuApplication)
            } catch (_: Throwable) {
            }
        }

        // Inisialisasi NewPipeExtractor untuk ekstraksi YouTube native di perangkat
        try {
            NewPipe.init(NewPipeDownloader())
        } catch (_: Exception) {
        }

        // Jadwalkan pembaruan berkala filter Adblock (3 hari) & langsung perbarui jika masih kosong/kedaluwarsa
        try {
            com.suzu.downloader.worker.AdblockUpdateWorker.schedulePeriodic(this)
            com.suzu.downloader.worker.AdblockUpdateWorker.triggerImmediateIfStale(this)
        } catch (_: Exception) {
        }
    }

    private fun isAuthProcess(): Boolean {
        val procName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            val pid = android.os.Process.myPid()
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            am?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }
        return procName?.endsWith(":auth") == true
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(com.suzu.downloader.ui.util.MediaStoreVideoThumbnailFetcher.Factory(this@SuzuApplication))
                add(VideoFrameDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .memoryCache {
                coil.memory.MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
