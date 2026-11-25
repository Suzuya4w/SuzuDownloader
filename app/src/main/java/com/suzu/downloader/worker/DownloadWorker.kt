package com.suzu.downloader.worker

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.suzu.downloader.R
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.downloader.MultiThreadDownloadEngine
import com.suzu.downloader.notification.DownloadNotificationManager
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.scraper.ScraperFactory
import com.suzu.downloader.ui.util.LocaleHelper
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

/**
 * Background Worker yang mengorkestrasi seluruh alur pengunduhan:
 * 1. Menerima URL target
 * 2. Evaluasi platform via PlatformDetector (Instagram, Facebook, TikTok, X, Direct)
 * 3. Ekstraksi raw media via Scraper Engine
 * 4. Pengunduhan multi-thread / streaming ke Cache Staging dengan Notifikasi Aktif (ID terpisah)
 * 5. Finalisasi & publish ke MediaStore publik (IS_PENDING = 0)
 * 6. Pembersihan temp file cache
 * 7. Penyimpanan riwayat ke Room Database
 * 8. Menampilkan Notifikasi Sukses dengan Notification Grouping terpisah
 */
class DownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_TASK_ID = "key_task_id"
        const val KEY_URL = "key_target_url"
        const val KEY_AUDIO_ONLY = "key_audio_only"
        const val KEY_TITLE = "key_media_title"
        const val KEY_PROGRESS = "key_progress"
        const val KEY_STATUS = "key_status"
        const val KEY_SPEED = "key_speed"
        const val KEY_MEDIA_URI = "key_media_uri"
        const val KEY_ERROR = "key_error"
        const val KEY_PLATFORM = "key_platform"
        const val KEY_DOWNLOADED_BYTES = "key_downloaded_bytes"
        const val KEY_TOTAL_BYTES = "key_total_bytes"
        const val KEY_DIRECT_URL = "key_direct_url"
        const val KEY_CUSTOM_TITLE = "key_custom_title"
        const val KEY_THUMBNAIL_URL = "key_thumbnail_url"
        const val KEY_AUDIO_URL = "key_audio_url"
        const val KEY_PREFERRED_QUALITY = "key_preferred_quality"
        const val KEY_IS_VAULT = "key_is_vault"
        const val KEY_HEADERS_JSON = "key_headers_json"

        const val TAG_DOWNLOAD = "suzu_download_task"
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val localizedContext = LocaleHelper.getLocalizedContext(applicationContext)
        val activeNotificationId = DownloadNotificationManager.getActiveNotificationId(id.toString())
        val title = inputData.getString(KEY_CUSTOM_TITLE)
            ?: inputData.getString(KEY_TITLE)
            ?: localizedContext.getString(R.string.status_starting_download)

        val notification = DownloadNotificationManager.buildActiveNotification(
            context = applicationContext,
            notificationId = activeNotificationId,
            title = title,
            progress = 5,
            isIndeterminate = true,
            cancelWorkId = id.toString(),
        )

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(activeNotificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(activeNotificationId, notification)
        }
    }

    override suspend fun doWork(): Result {
        try {
            setForeground(getForegroundInfo())
        } catch (_: Exception) {}

        val localizedContext = LocaleHelper.getLocalizedContext(applicationContext)
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        val targetUrl = inputData.getString(KEY_URL)?.trim().orEmpty()
        val isAudioOnly = inputData.getBoolean(KEY_AUDIO_ONLY, false)
        val directMediaUrl = inputData.getString(KEY_DIRECT_URL)?.trim()
        val effectiveTargetUrl = targetUrl.ifBlank { directMediaUrl.orEmpty() }
        val customTitle = inputData.getString(KEY_CUSTOM_TITLE)?.trim()
        val inputThumbnailUrl = inputData.getString(KEY_THUMBNAIL_URL)?.trim()
        val inputAudioUrl = inputData.getString(KEY_AUDIO_URL)?.trim()
        val preferredQuality = inputData.getString(KEY_PREFERRED_QUALITY)?.trim()
        val isVault = inputData.getBoolean(KEY_IS_VAULT, false)
        val headersJson = inputData.getString(KEY_HEADERS_JSON)?.trim()
        val requestHeaders: Map<String, String>? = if (!headersJson.isNullOrBlank()) {
            try {
                val jsonObj = org.json.JSONObject(headersJson)
                val map = mutableMapOf<String, String>()
                val keys = jsonObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    map[key] = jsonObj.optString(key)
                }
                map
            } catch (_: Exception) {
                null
            }
        } else null
        val activeNotificationId = DownloadNotificationManager.getActiveNotificationId(id.toString())

        if (targetUrl.isBlank() && directMediaUrl.isNullOrBlank()) {
            showToast(localizedContext.getString(R.string.error_invalid_url))
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            return Result.failure(workDataOf(KEY_ERROR to "URL tidak boleh kosong"))
        }

        // 1. Evaluasi jenis platform
        val platform = PlatformDetector.detectPlatform(targetUrl.ifBlank { directMediaUrl.orEmpty() })
        if (platform == SupportedPlatform.UNKNOWN && directMediaUrl.isNullOrBlank()) {
            showToast(localizedContext.getString(R.string.error_invalid_url))
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            return Result.failure(workDataOf(KEY_ERROR to "Tautan tidak valid"))
        }

        val extractingTitle = if (isAudioOnly) {
            localizedContext.getString(R.string.status_extracting_audio)
        } else {
            localizedContext.getString(R.string.status_extracting_media)
        }

        DownloadNotificationManager.showActiveNotification(
            context = applicationContext,
            notificationId = activeNotificationId,
            title = extractingTitle,
            progress = 5,
            isIndeterminate = true,
            cancelWorkId = id.toString(),
        )
        setProgress(
            workDataOf(
                KEY_PROGRESS to 5,
                KEY_STATUS to extractingTitle,
                KEY_TITLE to extractingTitle,
                KEY_URL to targetUrl,
                KEY_AUDIO_ONLY to isAudioOnly,
                KEY_PLATFORM to platform.displayName,
            )
        )

        // Inisialisasi komponen data & engine
        val database = AppDatabase.getInstance(applicationContext)
        val repository = DownloadRepository(database.downloadHistoryDao())
        val mediaStoreManager = MediaStoreManager(applicationContext)
        val configuredThreads = com.suzu.downloader.data.preferences.UserPreferencesRepository.getDownloadThreadsSync(applicationContext)
        val downloadEngine = MultiThreadDownloadEngine()
        val hlsEngine = com.suzu.downloader.downloader.HlsDownloadEngine(cacheDir = applicationContext.cacheDir)
        val dashEngine = com.suzu.downloader.downloader.DashDownloadEngine(cacheDir = applicationContext.cacheDir)

        // 2. Dapatkan MediaItem (langsung dari directMediaUrl jika tersedia, atau ekstrak via Scraper)
        val rawMediaItem = if (!directMediaUrl.isNullOrBlank()) {
            val title = customTitle?.takeIf { it.isNotBlank() }
                ?: (targetUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }
                ?: "Suzu_Download_${System.currentTimeMillis()}.${if (isAudioOnly) "m4a" else "mp4"}")
            val isNonMediaArchiveOrDoc = com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(title) ||
                title.endsWith(".bin", ignoreCase = true) ||
                title.endsWith(".pdf", ignoreCase = true) ||
                title.endsWith(".apk", ignoreCase = true)
            com.suzu.downloader.data.model.MediaItem(
                title = title,
                downloadUrls = listOf(directMediaUrl),
                isVideo = !isAudioOnly && !isNonMediaArchiveOrDoc,
                sourcePlatform = platform.displayName,
                thumbnailUri = inputThumbnailUrl,
                audioUrl = inputAudioUrl,
                sourceUrl = targetUrl.ifBlank { directMediaUrl.orEmpty() },
            )
        } else {
            val scraper = ScraperFactory.getScraper(platform)
            val extractionResult = scraper.extract(targetUrl)

            if (extractionResult.isFailure) {
                val exception = extractionResult.exceptionOrNull()
                val errorMsg = exception?.message ?: "Gagal mengekstrak media"
                if (errorMsg == "TIKTOK_MUSIC_PAGE") {
                    showToast(localizedContext.getString(R.string.error_tiktok_music_page))
                } else if (platform == SupportedPlatform.YOUTUBE && errorMsg.isNotBlank()) {
                    showToast(errorMsg)
                } else {
                    showToast(localizedContext.getString(R.string.error_private_or_invalid))
                }
                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                val fallbackTitle = targetUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() } ?: "Download"
                recordFailure(repository, fallbackTitle, platform.displayName, effectiveTargetUrl, errorMsg, isAudioOnly, taskId = taskId, isVault = isVault)
                return Result.failure(workDataOf(KEY_ERROR to errorMsg))
            }

            extractionResult.getOrThrow()
        }
        if (rawMediaItem.downloadUrls.isEmpty()) {
            showToast(localizedContext.getString(R.string.error_invalid_url))
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            recordFailure(repository, rawMediaItem.title.ifBlank { "Download" }, platform.displayName, effectiveTargetUrl, "Daftar URL media kosong", isAudioOnly, rawMediaItem.thumbnailUri, rawMediaItem.isVideo, taskId = taskId, isVault = isVault)
            return Result.failure(workDataOf(KEY_ERROR to "Daftar URL media kosong"))
        }

        val qualityAdjustedMediaItem = if (!preferredQuality.isNullOrBlank() && rawMediaItem.formatOptions.isNotEmpty()) {
            val matchedOption = rawMediaItem.formatOptions.firstOrNull {
                it.id.equals(preferredQuality, ignoreCase = true) ||
                it.qualityLabel.equals(preferredQuality, ignoreCase = true) ||
                it.label.contains(preferredQuality, ignoreCase = true)
            }
            if (matchedOption != null) {
                val isAudio = matchedOption.ext in listOf("mp3", "m4a", "ogg") || !matchedOption.isVideo
                val ext = if (matchedOption.ext.isNotBlank()) ".${matchedOption.ext}" else if (isAudio) ".mp3" else ".mp4"
                val resolvedTitle = if (rawMediaItem.title.contains('.')) {
                    rawMediaItem.title.substringBeforeLast('.') + ext
                } else {
                    "${rawMediaItem.title}$ext"
                }
                rawMediaItem.copy(
                    title = customTitle ?: resolvedTitle,
                    downloadUrls = listOf(matchedOption.downloadUrl),
                    isVideo = !isAudio,
                )
            } else {
                rawMediaItem
            }
        } else {
            rawMediaItem
        }

        // Jika mode Audio Saja aktif dan API scraper (misal TikTok) menyediakan direct audio URL
        val processedMediaItem = if (isAudioOnly && !qualityAdjustedMediaItem.audioUrl.isNullOrBlank()) {
            val audioTitle = if (qualityAdjustedMediaItem.title.contains('.')) {
                qualityAdjustedMediaItem.title.substringBeforeLast('.') + ".mp3"
            } else {
                "${qualityAdjustedMediaItem.title}.mp3"
            }
            com.suzu.downloader.data.model.MediaItem(
                title = audioTitle,
                downloadUrls = listOf(qualityAdjustedMediaItem.audioUrl),
                isVideo = false,
                sourcePlatform = qualityAdjustedMediaItem.sourcePlatform,
                thumbnailUri = qualityAdjustedMediaItem.thumbnailUri,
                author = qualityAdjustedMediaItem.author,
            )
        } else {
            qualityAdjustedMediaItem
        }

        // Terapkan Pola Penamaan Berkas (Custom File Naming Template) dari preferensi pengguna jika judul tidak dikustomisasi manual
        val namingTemplate = UserPreferencesRepository.getFileNameTemplateSync(applicationContext)
        val templateFormattedMediaItem = if (customTitle.isNullOrBlank()) {
            val rawExt = processedMediaItem.title.substringAfterLast('.', if (processedMediaItem.isVideo) "mp4" else "jpg")
            val formatted = com.suzu.downloader.util.FileNameFormatter.format(
                template = namingTemplate,
                title = processedMediaItem.title,
                platform = platform.displayName,
                author = processedMediaItem.author,
                quality = preferredQuality,
                ext = rawExt,
            )
            processedMediaItem.copy(title = formatted)
        } else {
            val titleWithExt = if (!customTitle.contains('.')) {
                val ext = if (processedMediaItem.isVideo) "mp4" else if (isAudioOnly) "m4a" else "mp4"
                "$customTitle.$ext"
            } else {
                customTitle
            }
            processedMediaItem.copy(title = titleWithExt)
        }

        // Aturan Carousel Multi-Item: Jika URL berisi lebih dari 1 item dan directMediaUrl belum diset,
        // unduh item pertama dan daftarkan sisa item ke Room sebagai tugas QUEUED agar tetap mematuhi batas konkurensi.
        val mediaItem = if (templateFormattedMediaItem.downloadUrls.size > 1 && directMediaUrl.isNullOrBlank()) {
            val baseTitle = templateFormattedMediaItem.title.substringBeforeLast('.')
            val ext = templateFormattedMediaItem.title.substringAfterLast('.', if (templateFormattedMediaItem.isVideo) "mp4" else "jpg")

            for (i in 1 until templateFormattedMediaItem.downloadUrls.size) {
                val slideUrl = templateFormattedMediaItem.downloadUrls[i]
                val slideTitle = "${baseTitle}_${i + 1}.$ext"
                val childEntity = DownloadHistoryEntity(
                    fileName = slideTitle,
                    platform = platform.displayName,
                    thumbnailUri = templateFormattedMediaItem.thumbnailUri,
                    mediaUri = "",
                    isVideo = templateFormattedMediaItem.isVideo,
                    timestamp = System.currentTimeMillis() + i,
                    status = "QUEUED",
                    sourceUrl = targetUrl,
                    isAudioOnly = isAudioOnly,
                    directMediaUrl = slideUrl,
                    customTitle = slideTitle,
                    parentTaskId = if (taskId > 0L) taskId else null,
                    preferredQuality = preferredQuality,
                    isVault = isVault,
                    headersJson = headersJson,
                )
                repository.insert(childEntity)
            }
            QueueOrchestrator.dispatchNext(applicationContext)

            val firstTitle = "${baseTitle}_1.$ext"
            templateFormattedMediaItem.copy(
                title = firstTitle,
                downloadUrls = listOf(templateFormattedMediaItem.downloadUrls.first()),
            )
        } else {
            templateFormattedMediaItem
        }

        // Helper untuk Auto-Refresh jika signed URL dari CDN kadaluwarsa (HTTP 403 Forbidden / 410 Gone)
        suspend fun refreshExpiredUrl(
            oldExpiredUrl: String,
            currentMediaItem: com.suzu.downloader.data.model.MediaItem,
        ): Pair<String?, com.suzu.downloader.data.model.MediaItem> {
            if (targetUrl.isBlank()) return Pair(null, currentMediaItem)
            val rePlatform = PlatformDetector.detectPlatform(targetUrl)
            if (rePlatform == SupportedPlatform.UNKNOWN) return Pair(null, currentMediaItem)

            val scraper = ScraperFactory.getScraper(rePlatform)
            val scrapeResult = scraper.extract(targetUrl)
            if (scrapeResult.isFailure) return Pair(null, currentMediaItem)

            val freshItem = scrapeResult.getOrNull() ?: return Pair(null, currentMediaItem)
            val freshAdjusted = if (!preferredQuality.isNullOrBlank() && freshItem.formatOptions.isNotEmpty()) {
                val matched = freshItem.formatOptions.firstOrNull {
                    it.id.equals(preferredQuality, ignoreCase = true) ||
                    it.qualityLabel.equals(preferredQuality, ignoreCase = true) ||
                    it.label.contains(preferredQuality, ignoreCase = true)
                }
                if (matched != null) {
                    val isAudio = matched.ext in listOf("mp3", "m4a", "ogg") || !matched.isVideo
                    freshItem.copy(
                        downloadUrls = listOf(matched.downloadUrl),
                        isVideo = !isAudio,
                    )
                } else freshItem
            } else freshItem

            val newDirectUrl = if (isAudioOnly && !freshAdjusted.audioUrl.isNullOrBlank()) {
                freshAdjusted.audioUrl
            } else {
                freshAdjusted.downloadUrls.firstOrNull()
            }

            if (!newDirectUrl.isNullOrBlank()) {
                if (taskId > 0L) {
                    repository.updateMediaUrls(taskId, newDirectUrl, freshAdjusted.audioUrl)
                }
            }

            return Pair(newDirectUrl, freshAdjusted)
        }

        var lastSavedUri: String? = null
        var lastDisplayName: String = mediaItem.title
        var lastIsVideo: Boolean = mediaItem.isVideo

        // 3. Unduh setiap item media (mendukung single & batch/carousel)
        for ((index, directUrl) in mediaItem.downloadUrls.withIndex()) {
            val displayName = if (mediaItem.downloadUrls.size > 1) {
                val dotIndex = mediaItem.title.lastIndexOf('.')
                if (dotIndex != -1) {
                    val base = mediaItem.title.substring(0, dotIndex)
                    val ext = mediaItem.title.substring(dotIndex)
                    "${base}_${index + 1}$ext"
                } else {
                    "${mediaItem.title}_${index + 1}"
                }
            } else {
                mediaItem.title
            }
            lastDisplayName = displayName

            // Staging di cache privat aplikasi (Seksi 9.2)
            val tempFile = mediaStoreManager.createStagingTempFile(displayName, taskId)

            // Hitung estimasi persentase awal jika melanjutkan unduhan (Resume)
            val metaFile = MultiThreadDownloadEngine.getMetaFile(tempFile)
            val existingMeta = if (metaFile.exists()) MultiThreadDownloadEngine.ResumeMetadata.loadFromFile(metaFile) else null
            val resumeBytes = existingMeta?.chunks?.sumOf { it.downloaded } ?: if (tempFile.exists()) tempFile.length() else 0L
            val taskEntity = if (taskId > 0L) repository.getById(taskId) else null
            val resumeTotal = existingMeta?.totalBytes?.takeIf { it > 0L }
                ?: taskEntity?.totalBytes?.takeIf { it > 0L }
                ?: 0L
            val initialPercent = if (resumeTotal > 0L && resumeBytes > 0L) {
                ((resumeBytes * 100) / resumeTotal).toInt().coerceIn(10, 95)
            } else 10

            var lastProgressPercent = initialPercent
            var currentDirectUrl = directUrl
            var activeMediaItem = mediaItem

            DownloadNotificationManager.showActiveNotification(
                context = applicationContext,
                notificationId = activeNotificationId,
                title = displayName,
                progress = initialPercent,
                isIndeterminate = false,
                cancelWorkId = id.toString(),
            )
            setProgress(
                workDataOf(
                    KEY_PROGRESS to initialPercent,
                    KEY_STATUS to localizedContext.getString(R.string.status_starting_download),
                    KEY_TITLE to displayName,
                    KEY_URL to targetUrl,
                    KEY_AUDIO_ONLY to isAudioOnly,
                    KEY_PLATFORM to platform.displayName,
                    KEY_DOWNLOADED_BYTES to resumeBytes,
                    KEY_TOTAL_BYTES to resumeTotal,
                )
            )

            val refreshCallback: suspend (String) -> String? = { expiredUrl ->
                val (refreshedUrl, freshItem) = refreshExpiredUrl(expiredUrl, activeMediaItem)
                if (!refreshedUrl.isNullOrBlank()) {
                    currentDirectUrl = refreshedUrl
                    activeMediaItem = freshItem
                }
                refreshedUrl
            }

            var downloadSuccess = false
            var downloadAttempts = 0
            val maxDownloadAttempts = 3

            while (!downloadSuccess && downloadAttempts < maxDownloadAttempts) {
                downloadAttempts++
                val isHls = currentDirectUrl.contains(".m3u8", ignoreCase = true)
                val isDash = currentDirectUrl.contains(".mpd", ignoreCase = true)

                val onProgressUpdate: (Long, Long, Long) -> Unit = { bytesRead, totalBytes, speedBytesPerSec ->
                    if (isStopped) {
                        DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                    } else if (totalBytes > 0) {
                        val percent = ((bytesRead * 100) / totalBytes).toInt().coerceIn(10, 90)
                        lastProgressPercent = percent
                        val speedText = DownloadFormatUtils.formatSpeed(speedBytesPerSec)
                        val sizeText = "${DownloadFormatUtils.formatBytes(bytesRead)} / ${DownloadFormatUtils.formatBytes(totalBytes)}"
                        val statusMsg = if (speedText.isNotBlank()) {
                            localizedContext.getString(R.string.status_downloading_with_speed, percent, speedText)
                        } else {
                            localizedContext.getString(R.string.status_downloading_percent, percent)
                        }

                        DownloadNotificationManager.showActiveNotification(
                            context = applicationContext,
                            notificationId = activeNotificationId,
                            title = displayName,
                            progress = percent,
                            isIndeterminate = false,
                            cancelWorkId = id.toString(),
                            speed = speedText,
                            sizeText = sizeText,
                        )
                        com.suzu.downloader.widget.DownloadMonitorWidgetProvider.updateThrottled(
                            context = applicationContext,
                            title = displayName,
                            progress = percent,
                            speed = speedText,
                        )
                        setProgressAsync(
                            workDataOf(
                                KEY_PROGRESS to percent,
                                KEY_STATUS to statusMsg,
                                KEY_TITLE to displayName,
                                KEY_SPEED to speedText,
                                KEY_URL to targetUrl,
                                KEY_AUDIO_ONLY to isAudioOnly,
                                KEY_PLATFORM to platform.displayName,
                                KEY_DOWNLOADED_BYTES to bytesRead,
                                KEY_TOTAL_BYTES to totalBytes,
                            )
                        )
                    } else {
                        val speedText = DownloadFormatUtils.formatSpeed(speedBytesPerSec)
                        val sizeText = DownloadFormatUtils.formatBytes(bytesRead)
                        val statusMsg = if (speedText.isNotBlank()) {
                            "$sizeText ($speedText)"
                        } else {
                            sizeText
                        }

                        DownloadNotificationManager.showActiveNotification(
                            context = applicationContext,
                            notificationId = activeNotificationId,
                            title = displayName,
                            progress = 0,
                            isIndeterminate = true,
                            cancelWorkId = id.toString(),
                            speed = speedText,
                            sizeText = sizeText,
                        )
                        com.suzu.downloader.widget.DownloadMonitorWidgetProvider.updateThrottled(
                            context = applicationContext,
                            title = displayName,
                            progress = 0,
                            speed = speedText,
                        )
                        setProgressAsync(
                            workDataOf(
                                KEY_PROGRESS to 0,
                                KEY_STATUS to statusMsg,
                                KEY_TITLE to displayName,
                                KEY_SPEED to speedText,
                                KEY_URL to targetUrl,
                                KEY_AUDIO_ONLY to isAudioOnly,
                                KEY_PLATFORM to platform.displayName,
                                KEY_DOWNLOADED_BYTES to bytesRead,
                                KEY_TOTAL_BYTES to 0L,
                            )
                        )
                    }
                }

                try {
                    if (isHls) {
                        val hlsRes = hlsEngine.download(
                            url = currentDirectUrl,
                            destinationFile = tempFile,
                            onProgress = onProgressUpdate,
                            onRefreshUrl = refreshCallback,
                            headers = requestHeaders,
                        )
                        hlsRes.getOrThrow()
                    } else if (isDash) {
                        val dashRes = dashEngine.download(
                            url = currentDirectUrl,
                            destinationFile = tempFile,
                            audioOnly = isAudioOnly,
                            onProgress = onProgressUpdate,
                            onRefreshUrl = refreshCallback,
                        )
                        dashRes.getOrThrow()
                    } else {
                        // Jalankan Universal Multi-Threaded Engine dengan kalkulasi Speed & Resume Checkpoint
                        val isDualEnabled = UserPreferencesRepository.isExperimentalDualNetworkSync(applicationContext)
                        val isDirectOrCloud = platform == SupportedPlatform.UNKNOWN ||
                                !PlatformDetector.isSocialCdn(currentDirectUrl)

                        val boundNetworks = if (isDualEnabled && isDirectOrCloud) {
                            com.suzu.downloader.data.network.DualNetworkBinder.acquireWifiAndCellular(applicationContext)
                        } else null

                        try {
                            val cellularClient = boundNetworks?.let {
                                com.suzu.downloader.data.network.NetworkClientProvider.buildBoundDownloadClient(it.cellularNetwork)
                            }

                            downloadEngine.download(
                                url = currentDirectUrl,
                                destinationFile = tempFile,
                                maxDirectThreads = configuredThreads,
                                onProgress = onProgressUpdate,
                                onRefreshUrl = refreshCallback,
                                headers = requestHeaders,
                                secondaryClient = cellularClient,
                            )
                        } finally {
                            boundNetworks?.cleanup?.invoke()
                        }
                    }
                    downloadSuccess = true
                } catch (e: com.suzu.downloader.downloader.ExpiredUrlException) {
                    val (refreshedUrl, freshItem) = refreshExpiredUrl(e.expiredUrl ?: currentDirectUrl, activeMediaItem)
                    if (!refreshedUrl.isNullOrBlank() && refreshedUrl != currentDirectUrl && downloadAttempts < maxDownloadAttempts) {
                        currentDirectUrl = refreshedUrl
                        activeMediaItem = freshItem
                        continue
                    } else {
                        tempFile.delete()
                        MultiThreadDownloadEngine.cleanupResumeMeta(tempFile)
                        DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                        val msg = "Tautan CDN kadaluwarsa (HTTP ${e.statusCode}) dan tidak dapat diperbarui: ${e.message}"
                        recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                        showToast(msg)
                        return Result.failure(workDataOf(KEY_ERROR to msg))
                    }
                } catch (e: IOException) {
                    if (runAttemptCount >= 3) {
                        val errorMsg = "Gagal mengunduh file setelah 3 percobaan: ${e.message ?: "Koneksi terputus"}"
                        recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, errorMsg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                        return Result.failure(workDataOf(KEY_ERROR to errorMsg))
                    }

                    // Jeda unduhan tanpa menghapus file temp agar dapat di-resume saat koneksi internet aktif kembali
                    val pausedLabel = localizedContext.getString(R.string.status_paused)
                    val waitingLabel = localizedContext.getString(R.string.status_waiting_network)
                    DownloadNotificationManager.showActiveNotification(
                        context = applicationContext,
                        notificationId = activeNotificationId,
                        title = "$displayName ($pausedLabel)",
                        progress = lastProgressPercent,
                        isIndeterminate = false,
                        cancelWorkId = id.toString(),
                        speed = waitingLabel,
                    )
                    setProgressAsync(
                        workDataOf(
                            KEY_PROGRESS to lastProgressPercent,
                            KEY_STATUS to "$pausedLabel • $waitingLabel",
                            KEY_TITLE to displayName,
                            KEY_SPEED to waitingLabel,
                            KEY_URL to targetUrl,
                            KEY_AUDIO_ONLY to isAudioOnly,
                            KEY_PLATFORM to platform.displayName,
                        )
                    )
                    return Result.retry()
                } catch (e: CancellationException) {
                    DownloadWorkManager.unmarkPaused(id.toString())
                    DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                    QueueOrchestrator.dispatchNext(applicationContext)
                    throw e
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    tempFile.delete()
                    MultiThreadDownloadEngine.cleanupResumeMeta(tempFile)
                    DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                    val msg = e.localizedMessage ?: "Download error"
                    recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                    showToast("Gagal mengunduh: $msg")
                    return Result.failure(workDataOf(KEY_ERROR to msg))
                }
            }

            // Validasi file unduhan tidak kosong, tidak korup, dan bukan halaman web HTML (302 bytes redirect)
            if (!tempFile.exists() || tempFile.length() < 1024) {
                val size = if (tempFile.exists()) tempFile.length() else 0L
                tempFile.delete()
                MultiThreadDownloadEngine.cleanupResumeMeta(tempFile)
                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                val msg = "File hasil unduhan tidak valid atau korup ($size B)"
                recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                showToast("Gagal: $msg")
                return Result.failure(workDataOf(KEY_ERROR to msg))
            }

            val fileHeader = try {
                tempFile.inputStream().use { input ->
                    val sample = ByteArray(minOf(128, tempFile.length().toInt()))
                    val read = input.read(sample)
                    if (read > 0) String(sample, 0, read, Charsets.UTF_8) else ""
                }
            } catch (_: Exception) {
                ""
            }

            if (fileHeader.contains("<html", ignoreCase = true) || fileHeader.contains("<!doctype", ignoreCase = true)) {
                tempFile.delete()
                MultiThreadDownloadEngine.cleanupResumeMeta(tempFile)
                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                val msg = "Konten yang diunduh berupa halaman web HTML, bukan media."
                recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                showToast("Gagal: $msg")
                return Result.failure(workDataOf(KEY_ERROR to msg))
            }

            var fileToSave = tempFile
            var finalDisplayName = displayName

            // Pulihkan ekstensi asli jika nama masih berakhiran .bin atau tanpa ekstensi lewat magic bytes
            if (finalDisplayName.endsWith(".bin", ignoreCase = true) || !finalDisplayName.contains('.')) {
                val detectedMagicExt = detectArchiveOrDocMagicExtension(tempFile)
                if (detectedMagicExt != null) {
                    val stem = if (finalDisplayName.contains('.')) {
                        finalDisplayName.substringBeforeLast('.')
                    } else {
                        finalDisplayName
                    }
                    finalDisplayName = "$stem.$detectedMagicExt"
                }
            }

            val isArchiveOrDoc = com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(finalDisplayName) ||
                finalDisplayName.endsWith(".bin", ignoreCase = true) ||
                finalDisplayName.endsWith(".pdf", ignoreCase = true) ||
                finalDisplayName.endsWith(".apk", ignoreCase = true) ||
                finalDisplayName.endsWith(".exe", ignoreCase = true)

            var finalIsVideo = mediaItem.isVideo && !isArchiveOrDoc
            if (!finalDisplayName.contains('.') || finalDisplayName.substringAfterLast('.').length > 5) {
                val defaultExt = if (finalIsVideo) "mp4" else if (isAudioOnly) "m4a" else "bin"
                finalDisplayName = "$finalDisplayName.$defaultExt"
            }

            // Jika mode Audio Saja aktif dan file yang diunduh berupa video (misal Reels/X/FB)
            if (isAudioOnly && finalIsVideo) {
                DownloadNotificationManager.showActiveNotification(
                    context = applicationContext,
                    notificationId = activeNotificationId,
                    title = localizedContext.getString(R.string.status_extracting_audio),
                    progress = 92,
                    isIndeterminate = true,
                    cancelWorkId = id.toString(),
                )
                setProgress(
                    workDataOf(
                        KEY_PROGRESS to 92,
                        KEY_STATUS to localizedContext.getString(R.string.status_extracting_audio),
                        KEY_TITLE to displayName,
                    )
                )

                val audioName = if (displayName.contains('.')) {
                    displayName.substringBeforeLast('.') + ".m4a"
                } else {
                    "$displayName.m4a"
                }
                val tempAudioFile = mediaStoreManager.createStagingTempFile(audioName)
                val extractRes = com.suzu.downloader.downloader.AudioExtractor.extractAudio(tempFile, tempAudioFile)
                if (extractRes.isSuccess) {
                    tempFile.delete()
                    fileToSave = tempAudioFile
                    finalDisplayName = audioName
                    finalIsVideo = false
                } else {
                    tempAudioFile.delete()
                }
            }

            // Jika konten berupa Video DASH/video-only yang memerlukan audio terpisah (seperti YouTube 1080p/720p)
            if (!isAudioOnly && finalIsVideo && !mediaItem.audioUrl.isNullOrBlank()) {
                val audioUrlToMux = mediaItem.audioUrl!!
                val audioTempName = "suzu_audio_${System.currentTimeMillis()}.m4a"
                val tempAudioFile = mediaStoreManager.createStagingTempFile(audioTempName)
                val audioStatus = localizedContext.getString(R.string.status_downloading_audio)
                try {
                    DownloadNotificationManager.showActiveNotification(
                        context = applicationContext,
                        notificationId = activeNotificationId,
                        title = audioStatus,
                        progress = 92,
                        isIndeterminate = false,
                        cancelWorkId = id.toString(),
                    )
                    setProgress(
                        workDataOf(
                            KEY_PROGRESS to 92,
                            KEY_STATUS to audioStatus,
                            KEY_TITLE to displayName,
                            KEY_URL to targetUrl,
                            KEY_AUDIO_ONLY to isAudioOnly,
                            KEY_PLATFORM to platform.displayName,
                        )
                    )
                    downloadEngine.download(
                        url = audioUrlToMux,
                        destinationFile = tempAudioFile,
                        maxDirectThreads = configuredThreads,
                        headers = requestHeaders,
                        onRefreshUrl = { expiredAudioUrl ->
                            val (_, freshItem) = refreshExpiredUrl(expiredAudioUrl, activeMediaItem)
                            freshItem.audioUrl
                        },
                        onProgress = { aBytes, aTotal, aSpeed ->
                            if (isStopped) {
                                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                            } else if (aTotal > 0) {
                                val aPercent = ((aBytes * 100) / aTotal).toInt().coerceIn(0, 100)
                                val aSpeedText = DownloadFormatUtils.formatSpeed(aSpeed)
                                val scaledPercent = 92 + (aPercent * 4 / 100)
                                val aSizeText = "${DownloadFormatUtils.formatBytes(aBytes)} / ${DownloadFormatUtils.formatBytes(aTotal)}"
                                DownloadNotificationManager.showActiveNotification(
                                    context = applicationContext,
                                    notificationId = activeNotificationId,
                                    title = displayName,
                                    progress = scaledPercent,
                                    isIndeterminate = false,
                                    cancelWorkId = id.toString(),
                                    speed = aSpeedText,
                                    sizeText = aSizeText,
                                )
                                com.suzu.downloader.widget.DownloadMonitorWidgetProvider.updateThrottled(
                                    context = applicationContext,
                                    title = displayName,
                                    progress = scaledPercent,
                                    speed = aSpeedText,
                                )
                                setProgressAsync(
                                    workDataOf(
                                        KEY_PROGRESS to scaledPercent,
                                        KEY_STATUS to "$audioStatus ($aSizeText)",
                                        KEY_TITLE to displayName,
                                        KEY_SPEED to aSpeedText,
                                        KEY_URL to targetUrl,
                                        KEY_AUDIO_ONLY to isAudioOnly,
                                        KEY_PLATFORM to platform.displayName,
                                        KEY_DOWNLOADED_BYTES to aBytes,
                                        KEY_TOTAL_BYTES to aTotal,
                                    )
                                )
                            }
                        },
                    )
                    if (tempAudioFile.exists() && tempAudioFile.length() > 0) {
                        val muxStatus = localizedContext.getString(R.string.status_combining_media)
                        DownloadNotificationManager.showActiveNotification(
                            context = applicationContext,
                            notificationId = activeNotificationId,
                            title = muxStatus,
                            progress = 97,
                            isIndeterminate = true,
                            cancelWorkId = id.toString(),
                        )
                        setProgress(
                            workDataOf(
                                KEY_PROGRESS to 97,
                                KEY_STATUS to muxStatus,
                                KEY_TITLE to displayName,
                                KEY_URL to targetUrl,
                                KEY_AUDIO_ONLY to isAudioOnly,
                                KEY_PLATFORM to platform.displayName,
                            )
                        )
                        val muxedTempName = "suzu_muxed_${System.currentTimeMillis()}.mp4"
                        val tempMuxedFile = mediaStoreManager.createStagingTempFile(muxedTempName)
                        val muxResult = com.suzu.downloader.downloader.AudioExtractor.muxVideoAndAudio(
                            sourceVideo = fileToSave,
                            sourceAudio = tempAudioFile,
                            outputFile = tempMuxedFile,
                        )
                        if (muxResult.isSuccess) {
                            fileToSave.delete()
                            tempAudioFile.delete()
                            MultiThreadDownloadEngine.cleanupResumeMeta(fileToSave)
                            MultiThreadDownloadEngine.cleanupResumeMeta(tempAudioFile)
                            fileToSave = tempMuxedFile
                        } else {
                            tempAudioFile.delete()
                            tempMuxedFile.delete()
                        }
                    }
                } catch (_: Exception) {
                    tempAudioFile.delete()
                }
            }

            lastDisplayName = finalDisplayName
            lastIsVideo = finalIsVideo

            // 4. Finalisasi: Transfer stream ke MediaStore publik & bersihkan cache
            DownloadNotificationManager.showActiveNotification(
                context = applicationContext,
                notificationId = activeNotificationId,
                title = finalDisplayName,
                progress = 95,
                isIndeterminate = true,
                cancelWorkId = id.toString(),
            )
            setProgress(
                workDataOf(
                    KEY_PROGRESS to 95,
                    KEY_STATUS to localizedContext.getString(R.string.status_saving_media),
                    KEY_TITLE to finalDisplayName,
                )
            )

            val savedMediaUri: Uri?
            val candidateUrl = targetUrl.ifBlank { directMediaUrl.orEmpty() }
            val validSourceUrl = if (candidateUrl.startsWith("http://", ignoreCase = true) || candidateUrl.startsWith("https://", ignoreCase = true)) {
                candidateUrl
            } else null

            // Auto-ekstrak arsip .zip jika di dalamnya terdapat video/audio
            if (finalDisplayName.endsWith(".zip", ignoreCase = true) && !isAudioOnly) {
                val extractDir = File(
                    applicationContext.cacheDir,
                    "zip_extract_${System.currentTimeMillis()}"
                )
                val extractedMedia = try {
                    com.suzu.downloader.util.ZipExtractorHelper.extractMediaFromZip(fileToSave, extractDir)
                } catch (_: Exception) {
                    emptyList()
                }
                if (extractedMedia.isNotEmpty()) {
                    var firstSavedUri: Uri? = null
                    var firstDisplayName: String? = null
                    var firstIsVideo = true
                    val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(applicationContext)

                    extractedMedia.forEachIndexed { idx, entry ->
                        val epSavedUri: Uri?
                        val epActualName: String
                        val epSize = entry.file.length()

                        if (isVault) {
                            val vaultFile = com.suzu.downloader.data.vault.VaultManager.saveToVault(
                                context = applicationContext,
                                sourceFile = entry.file,
                                desiredName = entry.displayName,
                            )
                            epSavedUri = Uri.fromFile(vaultFile)
                            epActualName = vaultFile.name
                        } else {
                            val mUri = mediaStoreManager.saveDownloadedMedia(
                                tempFile = entry.file,
                                displayName = entry.displayName,
                                isVideo = entry.isVideo,
                                customFolderUri = customFolderUri,
                                platform = mediaItem.sourcePlatform,
                                sourceUrl = validSourceUrl,
                            )
                            epSavedUri = mUri
                            epActualName = if (mUri != null) {
                                mediaStoreManager.queryActualDisplayName(mUri) ?: entry.displayName
                            } else {
                                entry.displayName
                            }
                        }

                        if (epSavedUri != null) {
                            if (firstSavedUri == null) {
                                firstSavedUri = epSavedUri
                                firstDisplayName = epActualName
                                firstIsVideo = entry.isVideo
                            }
                            val entity = DownloadHistoryEntity(
                                id = if (idx == 0 && taskId > 0L) taskId else 0L,
                                fileName = epActualName,
                                platform = mediaItem.sourcePlatform,
                                thumbnailUri = if (entry.isVideo) epSavedUri.toString() else mediaItem.thumbnailUri,
                                mediaUri = epSavedUri.toString(),
                                isVideo = entry.isVideo,
                                timestamp = System.currentTimeMillis() + idx,
                                status = "COMPLETED",
                                sourceUrl = validSourceUrl,
                                isAudioOnly = !entry.isVideo,
                                downloadedBytes = epSize,
                                totalBytes = epSize,
                                isVault = isVault,
                            )
                            repository.insert(entity)
                        } else {
                            entry.file.delete()
                        }
                    }

                    fileToSave.delete()
                    MultiThreadDownloadEngine.cleanupResumeMeta(fileToSave)
                    extractDir.deleteRecursively()

                    if (firstSavedUri != null && firstDisplayName != null) {
                        lastSavedUri = firstSavedUri.toString()
                        lastDisplayName = firstDisplayName!!
                        lastIsVideo = firstIsVideo
                        repository.deletePausedOrFailed(finalDisplayName, targetUrl)
                        UserPreferencesRepository.setHistoryExplicitlyClearedSync(applicationContext, false)
                        continue
                    }
                } else {
                    extractDir.deleteRecursively()
                }
            }

            val actualDisplayName: String

            if (isVault) {
                val vaultFile = com.suzu.downloader.data.vault.VaultManager.saveToVault(
                    context = applicationContext,
                    sourceFile = fileToSave,
                    desiredName = finalDisplayName,
                )
                savedMediaUri = Uri.fromFile(vaultFile)
                actualDisplayName = vaultFile.name
            } else {
                val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(applicationContext)
                val mediaUri = mediaStoreManager.saveDownloadedMedia(
                    tempFile = fileToSave,
                    displayName = finalDisplayName,
                    isVideo = finalIsVideo,
                    customFolderUri = customFolderUri,
                    platform = mediaItem.sourcePlatform,
                    sourceUrl = validSourceUrl,
                )
                savedMediaUri = mediaUri
                actualDisplayName = if (mediaUri != null) {
                    mediaStoreManager.queryActualDisplayName(mediaUri) ?: finalDisplayName
                } else {
                    finalDisplayName
                }
            }

            if (savedMediaUri == null) {
                fileToSave.delete()
                MultiThreadDownloadEngine.cleanupResumeMeta(fileToSave)
                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                val msg = "Gagal menyimpan file ke penyimpanan perangkat"
                recordFailure(repository, finalDisplayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, finalIsVideo, taskId = taskId, isVault = isVault)
                showToast(msg)
                return Result.failure(workDataOf(KEY_ERROR to msg))
            }

            lastSavedUri = savedMediaUri.toString()
            lastDisplayName = actualDisplayName

            // Bersihkan entri PAUSED atau FAILED yang sebelumnya tersimpan untuk file/URL ini
            repository.deletePausedOrFailed(actualDisplayName, targetUrl)
            repository.deletePausedOrFailed(finalDisplayName, targetUrl)

            val fileSizeBytes = if (isVault) {
                File(savedMediaUri.path.orEmpty()).length()
            } else {
                fileToSave.length()
            }
            // Prioritaskan URI lokal untuk thumbnail agar video/gambar bisa dimuat instan dan offline
            val resolvedThumbnailUri = when {
                finalIsVideo || !isAudioOnly -> lastSavedUri ?: mediaItem.thumbnailUri
                else -> mediaItem.thumbnailUri
            }

            // 5. Simpan catatan ke Room Database dengan nama file fisik aktual
            val historyEntity = DownloadHistoryEntity(
                id = if (taskId > 0L) taskId else 0L,
                fileName = actualDisplayName,
                platform = mediaItem.sourcePlatform,
                thumbnailUri = resolvedThumbnailUri,
                mediaUri = lastSavedUri,
                isVideo = finalIsVideo,
                timestamp = System.currentTimeMillis(),
                status = "COMPLETED",
                sourceUrl = validSourceUrl,
                isAudioOnly = isAudioOnly,
                downloadedBytes = fileSizeBytes,
                totalBytes = fileSizeBytes,
                preferredQuality = preferredQuality,
                isVault = isVault,
                headersJson = headersJson,
            )
            repository.insert(historyEntity)
            if (!isVault && !validSourceUrl.isNullOrBlank()) {
                com.suzu.downloader.data.local.PersistentHistoryIndex.recordDownload(
                    fileName = actualDisplayName,
                    sourceUrl = validSourceUrl,
                    platform = mediaItem.sourcePlatform
                )
                val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(applicationContext)
                if (!customFolderUri.isNullOrBlank()) {
                    mediaStoreManager.recordSafDownloadHistory(
                        treeUriString = customFolderUri,
                        fileName = actualDisplayName,
                        sourceUrl = validSourceUrl,
                        platform = mediaItem.sourcePlatform
                    )
                }
            }
            UserPreferencesRepository.setHistoryExplicitlyClearedSync(applicationContext, false)
        }

        // Hapus notifikasi proses aktif setelah selesai
        DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)

        // Picu QueueOrchestrator untuk mendispatch antrean berikutnya
        QueueOrchestrator.dispatchNext(applicationContext)

        val targetFolder = if (isVault) {
            "Internal/Vault"
        } else {
            MediaStoreManager.resolveRelativeSubDir(lastDisplayName, lastIsVideo)
        }

        // 6. Alokasikan ID terpisah untuk Notifikasi Sukses (COMPLETED)
        val completedNotificationId = DownloadNotificationManager.getNewCompletedNotificationId()
        if (isVault) {
            // Lindungi privasi metadata: jangan bocorkan judul berkas riil atau thumbnail di notifikasi sistem
            DownloadNotificationManager.showCompletedNotification(
                context = applicationContext,
                notificationId = completedNotificationId,
                title = localizedContext.getString(R.string.vault_download_completed_title),
                mediaUri = "",
                isVideo = false,
                storagePath = "Vault",
            )
        } else {
            DownloadNotificationManager.showCompletedNotification(
                context = applicationContext,
                notificationId = completedNotificationId,
                title = lastDisplayName,
                mediaUri = lastSavedUri ?: "",
                isVideo = lastIsVideo,
                storagePath = targetFolder,
            )
        }

        val completeMsg = localizedContext.getString(R.string.status_download_completed)
        setProgress(workDataOf(KEY_PROGRESS to 100, KEY_STATUS to completeMsg))
        showToast(completeMsg + ": " + localizedContext.getString(R.string.notification_saved_to, targetFolder))

        com.suzu.downloader.widget.DownloadMonitorWidgetProvider.updateImmediate(
            context = applicationContext,
            title = null,
            progress = 100,
            speed = null,
            isRunning = false,
        )

        return Result.success(
            workDataOf(
                KEY_TITLE to mediaItem.title,
                KEY_MEDIA_URI to (lastSavedUri ?: ""),
            )
        )
    }

    private suspend fun recordFailure(
        repository: DownloadRepository,
        fileName: String,
        platformName: String,
        targetUrl: String,
        errorMsg: String,
        isAudioOnly: Boolean,
        thumbnailUri: String? = null,
        isVideo: Boolean = true,
        taskId: Long = -1L,
        isVault: Boolean = false,
    ) {
        try {
            if (taskId > 0L) {
                val failedEntity = DownloadHistoryEntity(
                    id = taskId,
                    fileName = fileName,
                    platform = platformName,
                    thumbnailUri = thumbnailUri,
                    mediaUri = "",
                    isVideo = isVideo,
                    timestamp = System.currentTimeMillis(),
                    status = "FAILED",
                    sourceUrl = targetUrl,
                    errorMessage = errorMsg,
                    isAudioOnly = isAudioOnly,
                    isVault = isVault,
                )
                repository.insert(failedEntity)
            } else {
                repository.deletePausedOrFailed(fileName, targetUrl)
                val failedEntity = DownloadHistoryEntity(
                    fileName = fileName,
                    platform = platformName,
                    thumbnailUri = thumbnailUri,
                    mediaUri = "",
                    isVideo = isVideo,
                    timestamp = System.currentTimeMillis(),
                    status = "FAILED",
                    sourceUrl = targetUrl,
                    errorMessage = errorMsg,
                    isAudioOnly = isAudioOnly,
                    isVault = isVault,
                )
                repository.insert(failedEntity)
            }
            com.suzu.downloader.widget.DownloadMonitorWidgetProvider.updateImmediate(
                context = applicationContext,
                title = null,
                progress = 0,
                speed = null,
                isRunning = false,
            )
        } catch (_: Exception) {}
        QueueOrchestrator.dispatchNext(applicationContext)
    }

    private fun detectArchiveOrDocMagicExtension(file: File): String? {
        return try {
            val header = ByteArray(8)
            val read = file.inputStream().use { it.read(header) }
            if (read < 4) return null
            when {
                // RAR ("Rar!")
                header[0] == 0x52.toByte() && header[1] == 0x61.toByte() &&
                    header[2] == 0x72.toByte() && header[3] == 0x21.toByte() -> "rar"
                // ZIP ("PK\x03\x04")
                header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() && header[3] == 0x04.toByte() -> "zip"
                // 7z ("7z\xBC\xAF\x27\x1C")
                read >= 6 && header[0] == 0x37.toByte() && header[1] == 0x7A.toByte() &&
                    header[2] == 0xBC.toByte() && header[3] == 0xAF.toByte() &&
                    header[4] == 0x27.toByte() && header[5] == 0x1C.toByte() -> "7z"
                // PDF ("%PDF")
                header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
                    header[2] == 0x44.toByte() && header[3] == 0x46.toByte() -> "pdf"
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun showToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
