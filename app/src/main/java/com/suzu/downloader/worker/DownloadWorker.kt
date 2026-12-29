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
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        return try {
            doWorkInternal(taskId)
        } finally {
            com.suzu.downloader.downloader.DownloadTelemetryTracker.clear(taskId)
        }
    }

    private suspend fun doWorkInternal(taskId: Long): Result {
        try {
            setForeground(getForegroundInfo())
        } catch (_: Exception) {}

        val localizedContext = LocaleHelper.getLocalizedContext(applicationContext)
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
        var requestHeaders: Map<String, String>? = DownloadPostProcessor.parseRequestHeaders(headersJson)
        val activeNotificationId = DownloadNotificationManager.getActiveNotificationId(id.toString())

        if (targetUrl.isBlank() && directMediaUrl.isNullOrBlank()) {
            showToast(localizedContext.getString(R.string.error_invalid_url))
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            return Result.failure(workDataOf(KEY_ERROR to localizedContext.getString(R.string.error_empty_url)))
        }

        // 1. Evaluasi jenis platform
        val platform = PlatformDetector.detectPlatform(targetUrl.ifBlank { directMediaUrl.orEmpty() })
        if (platform == SupportedPlatform.UNKNOWN && directMediaUrl.isNullOrBlank()) {
            showToast(localizedContext.getString(R.string.error_invalid_url))
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            return Result.failure(workDataOf(KEY_ERROR to localizedContext.getString(R.string.error_invalid_url)))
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

        // Inisialisasi komponen data & engine melalui AppContainer jika tersedia
        val appContainer = (applicationContext as? com.suzu.downloader.SuzuApplication)?.container
        val database = appContainer?.database ?: AppDatabase.getInstance(applicationContext)
        val repository = appContainer?.downloadRepository ?: DownloadRepository(database.downloadHistoryDao())
        val mediaStoreManager = appContainer?.mediaStoreManager ?: MediaStoreManager(applicationContext)
        val configuredThreads = com.suzu.downloader.data.preferences.UserPreferencesRepository.getDownloadThreadsSync(applicationContext)
        val downloadEngine = MultiThreadDownloadEngine()
        val hlsEngine = com.suzu.downloader.downloader.HlsDownloadEngine(cacheDir = applicationContext.cacheDir)
        val dashEngine = com.suzu.downloader.downloader.DashDownloadEngine(cacheDir = applicationContext.cacheDir)

        // 2. Dapatkan MediaItem (langsung dari directMediaUrl jika tersedia, atau ekstrak via Scraper)
        val resolvedResult = resolveInitialMediaItem(
            targetUrl = targetUrl,
            effectiveTargetUrl = effectiveTargetUrl,
            directMediaUrl = directMediaUrl,
            customTitle = customTitle,
            isAudioOnly = isAudioOnly,
            platform = platform,
            inputThumbnailUrl = inputThumbnailUrl,
            inputAudioUrl = inputAudioUrl,
            preferredQuality = preferredQuality,
            taskId = taskId,
            isVault = isVault,
            headersJson = headersJson,
            initialHeaders = requestHeaders,
            activeNotificationId = activeNotificationId,
            localizedContext = localizedContext,
            repository = repository,
        )
        if (resolvedResult.failure != null) {
            return resolvedResult.failure
        }
        val mediaItem = resolvedResult.mediaItem!!
        requestHeaders = resolvedResult.mergedHeaders
        val effectiveExtractUrl = resolvedResult.effectiveExtractUrl

        // Helper untuk Auto-Refresh jika signed URL dari CDN kadaluwarsa (HTTP 403 Forbidden / 410 Gone)
        suspend fun refreshExpiredUrl(
            oldExpiredUrl: String,
            currentMediaItem: com.suzu.downloader.data.model.MediaItem,
        ): Pair<String?, com.suzu.downloader.data.model.MediaItem> {
            if (effectiveExtractUrl.isBlank()) return Pair(null, currentMediaItem)
            val rePlatform = PlatformDetector.detectPlatform(effectiveExtractUrl)
            if (rePlatform == SupportedPlatform.UNKNOWN) return Pair(null, currentMediaItem)

            val scraper = ScraperFactory.getScraper(rePlatform)
            val scrapeResult = scraper.extract(effectiveExtractUrl)
            if (scrapeResult.isFailure) return Pair(null, currentMediaItem)

            val freshItem = scrapeResult.getOrNull() ?: return Pair(null, currentMediaItem)
            val freshAdjusted = DownloadPostProcessor.applyPreferredQuality(
                rawMediaItem = freshItem,
                preferredQuality = preferredQuality,
                customTitle = customTitle,
                isAudioOnly = isAudioOnly,
            )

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
            com.suzu.downloader.downloader.DownloadTelemetryTracker.start(
                taskId = taskId,
                initialDownloaded = resumeBytes,
                totalBytes = resumeTotal,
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
                val allowHtmlTarget = DownloadPostProcessor.isExplicitHtmlTarget(currentDirectUrl, displayName)

                val onProgressUpdate: (Long, Long, Long) -> Unit = { bytesRead, totalBytes, speedBytesPerSec ->
                    val modeTag = when {
                        isHls -> "HLS"
                        isDash -> "DASH"
                        else -> null
                    }
                    com.suzu.downloader.downloader.DownloadTelemetryTracker.recordProgress(
                        taskId = taskId,
                        downloadedBytes = bytesRead,
                        totalBytes = totalBytes,
                        speedBytesPerSec = speedBytesPerSec,
                        engineMode = modeTag,
                    )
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
                    runSingleEngineDownload(
                        isHls = isHls,
                        isDash = isDash,
                        currentDirectUrl = currentDirectUrl,
                        tempFile = tempFile,
                        isAudioOnly = isAudioOnly,
                        platform = platform,
                        configuredThreads = configuredThreads,
                        requestHeaders = requestHeaders,
                        allowHtmlTarget = allowHtmlTarget,
                        hlsEngine = hlsEngine,
                        dashEngine = dashEngine,
                        downloadEngine = downloadEngine,
                        onProgressUpdate = onProgressUpdate,
                        refreshCallback = refreshCallback,
                        onChunksUpdate = { chunks, isResumable, isResumed ->
                            com.suzu.downloader.downloader.DownloadTelemetryTracker.recordChunks(
                                taskId = taskId,
                                chunkProgress = chunks,
                                isResumable = isResumable,
                                isResumed = isResumed,
                            )
                        },
                    )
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
                        val msg = localizedContext.getString(
                            R.string.error_cdn_link_expired,
                            e.statusCode,
                            e.message ?: "",
                        )
                        recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                        showToast(msg)
                        return Result.failure(workDataOf(KEY_ERROR to msg))
                    }
                } catch (e: com.suzu.downloader.downloader.NonRetryableDownloadException) {
                    tempFile.delete()
                    MultiThreadDownloadEngine.cleanupResumeMeta(tempFile)
                    com.suzu.downloader.downloader.HlsDownloadEngine.cleanupStaging(tempFile, applicationContext.cacheDir)
                    com.suzu.downloader.downloader.DashDownloadEngine.cleanupStaging(tempFile, applicationContext.cacheDir)
                    DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                    val msg = if (e.isUnexpectedHtml) {
                        localizedContext.getString(R.string.error_downloaded_html_page)
                    } else {
                        e.localizedMessage ?: "Download error"
                    }
                    recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                    showToast(localizedContext.getString(R.string.error_generic_prefix, msg))
                    return Result.failure(workDataOf(KEY_ERROR to msg))
                } catch (e: IOException) {
                    if (runAttemptCount >= 3) {
                        com.suzu.downloader.downloader.HlsDownloadEngine.cleanupStaging(tempFile, applicationContext.cacheDir)
                        com.suzu.downloader.downloader.DashDownloadEngine.cleanupStaging(tempFile, applicationContext.cacheDir)
                        val reason = e.message ?: localizedContext.getString(R.string.error_connection_lost)
                        val errorMsg = localizedContext.getString(R.string.error_download_retries_exhausted, reason)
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
                    val wasPaused = DownloadWorkManager.isPaused(id.toString())
                    DownloadWorkManager.unmarkPaused(id.toString())
                    if (!wasPaused) {
                        com.suzu.downloader.downloader.HlsDownloadEngine.cleanupStaging(tempFile, applicationContext.cacheDir)
                        com.suzu.downloader.downloader.DashDownloadEngine.cleanupStaging(tempFile, applicationContext.cacheDir)
                    }
                    DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                    QueueOrchestrator.dispatchNext(applicationContext)
                    throw e
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    tempFile.delete()
                    MultiThreadDownloadEngine.cleanupResumeMeta(tempFile)
                    com.suzu.downloader.downloader.HlsDownloadEngine.cleanupStaging(tempFile, applicationContext.cacheDir)
                    com.suzu.downloader.downloader.DashDownloadEngine.cleanupStaging(tempFile, applicationContext.cacheDir)
                    DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                    val msg = e.localizedMessage ?: "Download error"
                    recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                    showToast(localizedContext.getString(R.string.error_download_prefix, msg))
                    return Result.failure(workDataOf(KEY_ERROR to msg))
                }
            }

            // Validasi file unduhan tidak kosong, tidak korup, dan bukan halaman web HTML (kecuali target eksplisit HTML)
            val allowHtmlFile = DownloadPostProcessor.isExplicitHtmlTarget(currentDirectUrl, displayName)
            val validationError = DownloadPostProcessor.validateDownloadedFile(
                tempFile = tempFile,
                context = localizedContext,
                allowHtml = allowHtmlFile,
            )
            if (validationError != null) {
                tempFile.delete()
                MultiThreadDownloadEngine.cleanupResumeMeta(tempFile)
                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, validationError, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                showToast(localizedContext.getString(R.string.error_generic_prefix, validationError))
                return Result.failure(workDataOf(KEY_ERROR to validationError))
            }

            var fileToSave = tempFile
            var finalDisplayName = displayName

            // Pulihkan ekstensi asli jika nama masih berakhiran .bin atau tanpa ekstensi lewat magic bytes
            if (finalDisplayName.endsWith(".bin", ignoreCase = true) || !finalDisplayName.contains('.')) {
                val detectedMagicExt = DownloadPostProcessor.detectArchiveOrDocMagicExtension(tempFile)
                if (detectedMagicExt != null) {
                    val stem = if (finalDisplayName.contains('.')) {
                        finalDisplayName.substringBeforeLast('.')
                    } else {
                        finalDisplayName
                    }
                    finalDisplayName = "$stem.$detectedMagicExt"
                }
            }

            val lowerFinal = finalDisplayName.lowercase()
            val isArchiveOrDoc = com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(finalDisplayName) ||
                lowerFinal.endsWith(".bin") ||
                lowerFinal.endsWith(".pdf") ||
                lowerFinal.endsWith(".apk") ||
                lowerFinal.endsWith(".aab") ||
                lowerFinal.endsWith(".exe") ||
                lowerFinal.endsWith(".msi") ||
                lowerFinal.endsWith(".iso") ||
                lowerFinal.endsWith(".img") ||
                lowerFinal.endsWith(".dmg") ||
                lowerFinal.endsWith(".deb") ||
                lowerFinal.endsWith(".rpm") ||
                lowerFinal.endsWith(".torrent") ||
                DownloadPostProcessor.isExplicitHtmlTarget(currentDirectUrl, finalDisplayName)

            val detectedImageExt = if (!isAudioOnly && !isArchiveOrDoc) {
                detectImageMagicExtension(tempFile)
            } else {
                null
            }
            var finalIsVideo = mediaItem.isVideo && !isArchiveOrDoc && detectedImageExt == null
            if (detectedImageExt != null) {
                val strippedName = finalDisplayName.replace(
                    Regex("\\.(?:jpg|jpeg|png|webp|gif)\\.mp4$", RegexOption.IGNORE_CASE),
                    "",
                )
                val stem = if (strippedName.contains('.')) {
                    strippedName.substringBeforeLast('.')
                } else {
                    strippedName
                }
                finalDisplayName = "$stem.$detectedImageExt"
            } else if (!finalDisplayName.contains('.') || finalDisplayName.substringAfterLast('.').length > 5) {
                val defaultExt = if (finalIsVideo) "mp4" else if (isAudioOnly) "m4a" else "bin"
                finalDisplayName = "$finalDisplayName.$defaultExt"
            }

            if (isAudioOnly) {
                val processed = postProcessAudioOnlyFile(
                    fileToSave = fileToSave,
                    tempFile = tempFile,
                    displayName = displayName,
                    finalDisplayName = finalDisplayName,
                    finalIsVideo = finalIsVideo,
                    isArchiveOrDoc = isArchiveOrDoc,
                    taskId = taskId,
                    activeNotificationId = activeNotificationId,
                    localizedContext = localizedContext,
                    mediaStoreManager = mediaStoreManager,
                )
                fileToSave = processed.first
                finalDisplayName = processed.second
                finalIsVideo = processed.third
            }

            // Jika konten berupa Android Motion Photo (foto statis + klip gerak MP4 via `motion_video:`)
            val motionVideoUrl = com.suzu.downloader.downloader.MotionPhotoMuxer.unwrapMotionVideoUrl(mediaItem.audioUrl)
            if (!isAudioOnly && !finalIsVideo && !motionVideoUrl.isNullOrBlank()) {
                val motionClipTemp = mediaStoreManager.createStagingTempFile(
                    "motion_clip_${taskId}_${index}.mp4",
                    taskId,
                )
                val motionMuxedTemp = mediaStoreManager.createStagingTempFile(
                    "motion_muxed_${taskId}_${index}.jpg",
                    taskId,
                )
                try {
                    DownloadNotificationManager.showActiveNotification(
                        context = applicationContext,
                        notificationId = activeNotificationId,
                        title = finalDisplayName,
                        progress = 92,
                        isIndeterminate = true,
                        cancelWorkId = id.toString(),
                    )
                    downloadEngine.download(
                        url = motionVideoUrl,
                        destinationFile = motionClipTemp,
                        maxDirectThreads = 2,
                        headers = requestHeaders,
                        onProgress = { _, _, _ -> },
                    )
                    val muxedOk = com.suzu.downloader.downloader.MotionPhotoMuxer.muxIntoMotionPhoto(
                        imageFile = fileToSave,
                        videoFile = motionClipTemp,
                        outputFile = motionMuxedTemp,
                    )
                    if (muxedOk) {
                        if (fileToSave != motionMuxedTemp) fileToSave.delete()
                        fileToSave = motionMuxedTemp
                        val stem = finalDisplayName.substringBeforeLast('.')
                        finalDisplayName = if (stem.endsWith("_MP", ignoreCase = true)) {
                            "$stem.jpg"
                        } else {
                            "${stem}_MP.jpg"
                        }
                    } else {
                        motionMuxedTemp.delete()
                    }
                } catch (_: Exception) {
                    motionMuxedTemp.delete()
                } finally {
                    motionClipTemp.delete()
                    MultiThreadDownloadEngine.cleanupResumeMeta(motionClipTemp)
                }
            }

            // Jika konten berupa Video DASH/video-only yang memerlukan audio terpisah (seperti YouTube 1080p/720p)
            // Pastikan video belum memiliki track audio agar tidak redundan pada stream progressive.
            val hasSeparateDashAudio = !mediaItem.audioUrl.isNullOrBlank() &&
                com.suzu.downloader.downloader.MotionPhotoMuxer.unwrapMotionVideoUrl(mediaItem.audioUrl) == null
            val videoAlreadyHasAudio = if (!isAudioOnly && finalIsVideo && hasSeparateDashAudio) {
                com.suzu.downloader.downloader.AudioExtractor.getAudioTrackInfo(fileToSave).first != -1
            } else {
                false
            }
            if (!isAudioOnly && finalIsVideo && hasSeparateDashAudio && !videoAlreadyHasAudio) {
                val muxedFile = downloadAndMuxSeparateAudio(
                    audioUrlToMux = mediaItem.audioUrl!!,
                    videoFile = fileToSave,
                    displayName = displayName,
                    targetUrl = targetUrl,
                    effectiveTargetUrl = effectiveTargetUrl,
                    isAudioOnly = isAudioOnly,
                    platform = platform,
                    mediaItem = mediaItem,
                    activeMediaItem = activeMediaItem,
                    configuredThreads = configuredThreads,
                    requestHeaders = requestHeaders,
                    taskId = taskId,
                    isVault = isVault,
                    activeNotificationId = activeNotificationId,
                    localizedContext = localizedContext,
                    mediaStoreManager = mediaStoreManager,
                    downloadEngine = downloadEngine,
                    repository = repository,
                    onRefreshAudioUrl = { expiredAudioUrl ->
                        val (_, freshItem) = refreshExpiredUrl(expiredAudioUrl, activeMediaItem)
                        freshItem.audioUrl
                    },
                ) ?: return Result.failure(workDataOf(KEY_ERROR to localizedContext.getString(R.string.error_audio_mux_failed)))
                fileToSave = muxedFile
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

            val candidateUrl = targetUrl.ifBlank { directMediaUrl.orEmpty() }
            val validSourceUrl = if (candidateUrl.startsWith("http://", ignoreCase = true) || candidateUrl.startsWith("https://", ignoreCase = true)) {
                candidateUrl
            } else null

            try {
                // Auto-ekstrak arsip .zip jika di dalamnya terdapat video/audio
                val zipResult = DownloadFinalizer.tryFinalizeExtractedZip(
                    context = applicationContext,
                    zipFile = fileToSave,
                    displayName = finalDisplayName,
                    targetUrl = targetUrl,
                    validSourceUrl = validSourceUrl,
                    isAudioOnly = isAudioOnly,
                    isVault = isVault,
                    preferredQuality = preferredQuality,
                    headersJson = headersJson,
                    taskId = taskId,
                    mediaItem = mediaItem,
                    repository = repository,
                    mediaStoreManager = mediaStoreManager,
                )
                if (zipResult != null) {
                    lastSavedUri = zipResult.savedUri
                    lastDisplayName = zipResult.actualDisplayName
                    lastIsVideo = zipResult.isVideo
                    continue
                }

                val singleResult = DownloadFinalizer.finalizeSingleFile(
                    context = applicationContext,
                    fileToSave = fileToSave,
                    finalDisplayName = finalDisplayName,
                    finalIsVideo = finalIsVideo,
                    targetUrl = targetUrl,
                    validSourceUrl = validSourceUrl,
                    isAudioOnly = isAudioOnly,
                    isVault = isVault,
                    preferredQuality = preferredQuality,
                    headersJson = headersJson,
                    taskId = taskId,
                    mediaItem = mediaItem,
                    repository = repository,
                    mediaStoreManager = mediaStoreManager,
                )
                if (singleResult == null) {
                    DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                    val msg = localizedContext.getString(R.string.error_save_storage_failed)
                    recordFailure(repository, finalDisplayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, finalIsVideo, taskId = taskId, isVault = isVault)
                    showToast(msg)
                    return Result.failure(workDataOf(KEY_ERROR to msg))
                }

                lastSavedUri = singleResult.savedUri
                lastDisplayName = singleResult.actualDisplayName
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fileToSave.delete()
                MultiThreadDownloadEngine.cleanupResumeMeta(fileToSave)
                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: localizedContext.getString(R.string.error_save_storage_failed)
                recordFailure(repository, finalDisplayName, mediaItem.sourcePlatform, effectiveTargetUrl, msg, isAudioOnly, mediaItem.thumbnailUri, finalIsVideo, taskId = taskId, isVault = isVault)
                showToast(msg)
                return Result.failure(workDataOf(KEY_ERROR to msg))
            }
        }

        return notifyDownloadCompleted(
            activeNotificationId = activeNotificationId,
            isVault = isVault,
            lastDisplayName = lastDisplayName,
            lastIsVideo = lastIsVideo,
            lastSavedUri = lastSavedUri,
            mediaTitle = mediaItem.title,
            localizedContext = localizedContext,
        )
    }

    private data class ResolvedMediaResult(
        val mediaItem: com.suzu.downloader.data.model.MediaItem? = null,
        val mergedHeaders: Map<String, String>? = null,
        val effectiveExtractUrl: String = "",
        val failure: Result? = null,
    )

    private suspend fun resolveInitialMediaItem(
        targetUrl: String,
        effectiveTargetUrl: String,
        directMediaUrl: String?,
        customTitle: String?,
        isAudioOnly: Boolean,
        platform: SupportedPlatform,
        inputThumbnailUrl: String?,
        inputAudioUrl: String?,
        preferredQuality: String?,
        taskId: Long,
        isVault: Boolean,
        headersJson: String?,
        initialHeaders: Map<String, String>?,
        activeNotificationId: Int,
        localizedContext: Context,
        repository: DownloadRepository,
    ): ResolvedMediaResult {
        var requestHeaders = initialHeaders
        var effectiveExtractUrl = targetUrl
        if (directMediaUrl.isNullOrBlank() &&
            com.suzu.downloader.scraper.YouTubeScraper.isCollectionUrl(targetUrl)
        ) {
            val collectionResult = com.suzu.downloader.scraper.YouTubeScraper().expandCollection(targetUrl)
            if (collectionResult.isFailure) {
                val errorMsg = collectionResult.exceptionOrNull()?.message
                    ?: localizedContext.getString(R.string.error_extract_media_failed)
                showToast(errorMsg)
                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                val fallbackTitle = targetUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() } ?: "YouTube"
                recordFailure(repository, fallbackTitle, platform.displayName, effectiveTargetUrl, errorMsg, isAudioOnly, taskId = taskId, isVault = isVault)
                return ResolvedMediaResult(failure = Result.failure(workDataOf(KEY_ERROR to errorMsg)))
            }

            val entries = collectionResult.getOrThrow().entries
            effectiveExtractUrl = entries.first().url
            val nowTs = System.currentTimeMillis()
            for (i in 1 until entries.size) {
                val entry = entries[i]
                val childEntity = DownloadHistoryEntity(
                    fileName = entry.title,
                    platform = platform.displayName,
                    thumbnailUri = entry.thumbnailUrl,
                    mediaUri = "",
                    isVideo = !isAudioOnly,
                    timestamp = nowTs + i,
                    status = "QUEUED",
                    sourceUrl = entry.url,
                    isAudioOnly = isAudioOnly,
                    directMediaUrl = null,
                    customTitle = null,
                    parentTaskId = if (taskId > 0L) taskId else null,
                    preferredQuality = preferredQuality,
                    isVault = isVault,
                    headersJson = headersJson,
                )
                repository.insert(childEntity)
            }
            if (entries.size > 1) {
                QueueOrchestrator.dispatchNext(applicationContext)
            }
        }

        val existingTask = if (taskId > 0L) repository.getById(taskId) else null
        val rawMediaItem = if (!directMediaUrl.isNullOrBlank()) {
            val title = customTitle?.takeIf { it.isNotBlank() }
                ?: (targetUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }
                ?: "Suzu_Download_${System.currentTimeMillis()}.${if (isAudioOnly) "m4a" else "mp4"}")
            val lowerTitle = title.lowercase()
            val isNonMediaArchiveOrDoc = com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(title) ||
                lowerTitle.endsWith(".bin") ||
                lowerTitle.endsWith(".pdf") ||
                lowerTitle.endsWith(".apk") ||
                lowerTitle.endsWith(".aab") ||
                lowerTitle.endsWith(".exe") ||
                lowerTitle.endsWith(".msi") ||
                lowerTitle.endsWith(".iso") ||
                lowerTitle.endsWith(".img") ||
                lowerTitle.endsWith(".dmg") ||
                lowerTitle.endsWith(".deb") ||
                lowerTitle.endsWith(".rpm") ||
                lowerTitle.endsWith(".torrent") ||
                DownloadPostProcessor.isExplicitHtmlTarget(directMediaUrl, title)
            val isExplicitImage = isImageNameOrUrl(title) || isImageNameOrUrl(directMediaUrl)
            val resolvedIsVideo = when {
                isAudioOnly || isNonMediaArchiveOrDoc || isExplicitImage -> false
                existingTask != null -> existingTask.isVideo
                else -> true
            }
            com.suzu.downloader.data.model.MediaItem(
                title = title,
                downloadUrls = listOf(directMediaUrl),
                isVideo = resolvedIsVideo,
                sourcePlatform = platform.displayName,
                thumbnailUri = inputThumbnailUrl,
                audioUrl = inputAudioUrl,
                sourceUrl = targetUrl.ifBlank { directMediaUrl.orEmpty() },
            )
        } else {
            val scraper = ScraperFactory.getScraper(platform)
            val extractionResult = scraper.extract(effectiveExtractUrl)

            if (extractionResult.isFailure) {
                val exception = extractionResult.exceptionOrNull()
                val errorMsg = exception?.message ?: localizedContext.getString(R.string.error_extract_media_failed)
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
                return ResolvedMediaResult(failure = Result.failure(workDataOf(KEY_ERROR to errorMsg)))
            }

            extractionResult.getOrThrow()
        }
        if (rawMediaItem.customHeaders.isNotEmpty()) {
            requestHeaders = buildMap {
                putAll(rawMediaItem.customHeaders)
                requestHeaders?.let { putAll(it) }
            }
        }
        if (rawMediaItem.downloadUrls.isEmpty()) {
            showToast(localizedContext.getString(R.string.error_invalid_url))
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            val emptyMediaMsg = localizedContext.getString(R.string.error_empty_media_urls)
            recordFailure(repository, rawMediaItem.title.ifBlank { "Download" }, platform.displayName, effectiveTargetUrl, emptyMediaMsg, isAudioOnly, rawMediaItem.thumbnailUri, rawMediaItem.isVideo, taskId = taskId, isVault = isVault)
            return ResolvedMediaResult(failure = Result.failure(workDataOf(KEY_ERROR to emptyMediaMsg)))
        }

        val qualityAdjustedMediaItem = DownloadPostProcessor.applyPreferredQuality(
            rawMediaItem = rawMediaItem,
            preferredQuality = preferredQuality,
            customTitle = customTitle,
            isAudioOnly = isAudioOnly,
        )

        val processedMediaItem = DownloadPostProcessor.applyAudioOnlyOverride(
            mediaItem = qualityAdjustedMediaItem,
            isAudioOnly = isAudioOnly,
        )

        val (livePhotoAdjustedMediaItem, liveCompanionAudioUrls) = if (directMediaUrl.isNullOrBlank() && !isAudioOnly) {
            val liveMode = UserPreferencesRepository.getLivePhotoDownloadModeSync(applicationContext)
            DownloadPostProcessor.applyLivePhotoDownloadMode(
                mediaItem = processedMediaItem,
                mode = liveMode,
            )
        } else {
            processedMediaItem to emptyList()
        }

        val namingTemplate = UserPreferencesRepository.getFileNameTemplateSync(applicationContext)
        val templateFormattedMediaItem = DownloadPostProcessor.applyNamingTemplate(
            mediaItem = livePhotoAdjustedMediaItem,
            customTitle = customTitle,
            isAudioOnly = isAudioOnly,
            platformDisplayName = platform.displayName,
            preferredQuality = preferredQuality,
            namingTemplate = namingTemplate,
        )

        val mediaItem = if (templateFormattedMediaItem.downloadUrls.size > 1 && directMediaUrl.isNullOrBlank()) {
            val rawBaseTitle = templateFormattedMediaItem.title.substringBeforeLast('.')
            val isMotionBatch = rawBaseTitle.endsWith("_MP", ignoreCase = true) ||
                liveCompanionAudioUrls.any { com.suzu.downloader.downloader.MotionPhotoMuxer.unwrapMotionVideoUrl(it) != null }
            val baseTitle = rawBaseTitle.removeSuffix("_MP")
            val ext = templateFormattedMediaItem.title.substringAfterLast('.', if (templateFormattedMediaItem.isVideo) "mp4" else "jpg")
            val effectiveHeadersJson = if (!headersJson.isNullOrBlank()) {
                headersJson
            } else if (!requestHeaders.isNullOrEmpty()) {
                org.json.JSONObject(requestHeaders).toString()
            } else {
                null
            }

            for (i in 1 until templateFormattedMediaItem.downloadUrls.size) {
                val slideUrl = templateFormattedMediaItem.downloadUrls[i]
                val slideTitle = if (isMotionBatch) "${baseTitle}_${i + 1}_MP.$ext" else "${baseTitle}_${i + 1}.$ext"
                val slideCompanionAudio = liveCompanionAudioUrls.getOrNull(i)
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
                    audioUrl = slideCompanionAudio,
                    customTitle = slideTitle,
                    parentTaskId = if (taskId > 0L) taskId else null,
                    preferredQuality = preferredQuality,
                    isVault = isVault,
                    headersJson = effectiveHeadersJson,
                )
                repository.insert(childEntity)
            }
            QueueOrchestrator.dispatchNext(applicationContext)

            val firstTitle = if (isMotionBatch) "${baseTitle}_1_MP.$ext" else "${baseTitle}_1.$ext"
            templateFormattedMediaItem.copy(
                title = firstTitle,
                downloadUrls = listOf(templateFormattedMediaItem.downloadUrls.first()),
                audioUrl = liveCompanionAudioUrls.firstOrNull() ?: templateFormattedMediaItem.audioUrl,
            )
        } else {
            templateFormattedMediaItem
        }

        return ResolvedMediaResult(
            mediaItem = mediaItem,
            mergedHeaders = requestHeaders,
            effectiveExtractUrl = effectiveExtractUrl,
        )
    }

    private suspend fun notifyDownloadCompleted(
        activeNotificationId: Int,
        isVault: Boolean,
        lastDisplayName: String,
        lastIsVideo: Boolean,
        lastSavedUri: String?,
        mediaTitle: String,
        localizedContext: Context,
    ): Result {
        DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
        QueueOrchestrator.dispatchNext(applicationContext)

        val targetFolder = if (isVault) {
            "Internal/Vault"
        } else {
            MediaStoreManager.resolveRelativeSubDir(lastDisplayName, lastIsVideo)
        }

        val completedNotificationId = DownloadNotificationManager.getNewCompletedNotificationId()
        if (isVault) {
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
                KEY_TITLE to mediaTitle,
                KEY_MEDIA_URI to (lastSavedUri ?: ""),
            )
        )
    }

    private suspend fun runSingleEngineDownload(
        isHls: Boolean,
        isDash: Boolean,
        currentDirectUrl: String,
        tempFile: File,
        isAudioOnly: Boolean,
        platform: SupportedPlatform,
        configuredThreads: Int,
        requestHeaders: Map<String, String>?,
        allowHtmlTarget: Boolean,
        hlsEngine: com.suzu.downloader.downloader.HlsDownloadEngine,
        dashEngine: com.suzu.downloader.downloader.DashDownloadEngine,
        downloadEngine: MultiThreadDownloadEngine,
        onProgressUpdate: (Long, Long, Long) -> Unit,
        refreshCallback: suspend (String) -> String?,
        onChunksUpdate: ((chunkProgress: List<Float>, isResumable: Boolean, isResumed: Boolean) -> Unit)? = null,
    ) {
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
                    allowHtml = allowHtmlTarget,
                    onChunksUpdate = onChunksUpdate,
                )
            } finally {
                boundNetworks?.cleanup?.invoke()
            }
        }
    }

    private suspend fun postProcessAudioOnlyFile(
        fileToSave: File,
        tempFile: File,
        displayName: String,
        finalDisplayName: String,
        finalIsVideo: Boolean,
        isArchiveOrDoc: Boolean,
        taskId: Long,
        activeNotificationId: Int,
        localizedContext: Context,
        mediaStoreManager: MediaStoreManager,
    ): Triple<File, String, Boolean> {
        var currentFile = fileToSave
        var currentName = finalDisplayName
        var currentIsVideo = finalIsVideo

        if (currentIsVideo) {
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
                currentFile = tempAudioFile
                currentName = audioName
                currentIsVideo = false
            } else {
                tempAudioFile.delete()
            }
        } else if (!isArchiveOrDoc) {
            val detectedAudioExt = DownloadPostProcessor.detectAudioMagicExtension(currentFile)
            if (detectedAudioExt == "webm") {
                var convertedSuccess = false
                val requestedOggExt = DownloadPostProcessor.resolveRequestedOggOpusExtension(currentName)
                if (requestedOggExt != null) {
                    val oggName = DownloadPostProcessor.replaceFileExtension(currentName, requestedOggExt)
                    val tempOggFile = mediaStoreManager.createStagingTempFile(oggName, taskId)
                    val remuxRes = com.suzu.downloader.downloader.AudioExtractor.extractAudio(currentFile, tempOggFile)
                    if (remuxRes.isSuccess &&
                        tempOggFile.exists() &&
                        tempOggFile.length() > 0L &&
                        DownloadPostProcessor.detectAudioMagicExtension(tempOggFile) == "ogg"
                    ) {
                        currentFile.delete()
                        MultiThreadDownloadEngine.cleanupResumeMeta(currentFile)
                        currentFile = tempOggFile
                        currentName = oggName
                        convertedSuccess = true
                    } else {
                        tempOggFile.delete()
                        MultiThreadDownloadEngine.cleanupResumeMeta(tempOggFile)
                    }
                }

                if (!convertedSuccess) {
                    val m4aName = DownloadPostProcessor.replaceFileExtension(currentName, "m4a")
                    val tempM4aFile = mediaStoreManager.createStagingTempFile(m4aName, taskId)
                    val extractRes = com.suzu.downloader.downloader.AudioExtractor.extractAudio(currentFile, tempM4aFile)
                    if (extractRes.isSuccess && tempM4aFile.exists() && tempM4aFile.length() > 0L) {
                        currentFile.delete()
                        MultiThreadDownloadEngine.cleanupResumeMeta(currentFile)
                        currentFile = tempM4aFile
                        currentName = m4aName
                    } else {
                        tempM4aFile.delete()
                        MultiThreadDownloadEngine.cleanupResumeMeta(tempM4aFile)
                    }
                }
            } else if (detectedAudioExt != null) {
                val currentExt = currentName.substringAfterLast('.', "").lowercase()
                if (currentExt != detectedAudioExt) {
                    currentName = DownloadPostProcessor.replaceFileExtension(currentName, detectedAudioExt)
                }
            }
        }
        return Triple(currentFile, currentName, currentIsVideo)
    }

    private suspend fun downloadAndMuxSeparateAudio(
        audioUrlToMux: String,
        videoFile: File,
        displayName: String,
        targetUrl: String,
        effectiveTargetUrl: String,
        isAudioOnly: Boolean,
        platform: SupportedPlatform,
        mediaItem: com.suzu.downloader.data.model.MediaItem,
        activeMediaItem: com.suzu.downloader.data.model.MediaItem,
        configuredThreads: Int,
        requestHeaders: Map<String, String>?,
        taskId: Long,
        isVault: Boolean,
        activeNotificationId: Int,
        localizedContext: Context,
        mediaStoreManager: MediaStoreManager,
        downloadEngine: MultiThreadDownloadEngine,
        repository: DownloadRepository,
        onRefreshAudioUrl: suspend (String) -> String?,
    ): File? {
        val audioBaseName = (displayName.substringBeforeLast('.').ifBlank { "suzu_audio" }) + "_audio.m4a"
        val tempAudioFile = mediaStoreManager.createStagingTempFile(audioBaseName, taskId)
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
                onRefreshUrl = onRefreshAudioUrl,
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
                    sourceVideo = videoFile,
                    sourceAudio = tempAudioFile,
                    outputFile = tempMuxedFile,
                )
                if (muxResult.isSuccess && tempMuxedFile.exists() && tempMuxedFile.length() > 0) {
                    videoFile.delete()
                    tempAudioFile.delete()
                    MultiThreadDownloadEngine.cleanupResumeMeta(videoFile)
                    MultiThreadDownloadEngine.cleanupResumeMeta(tempAudioFile)
                    return tempMuxedFile
                }
                tempAudioFile.delete()
                tempMuxedFile.delete()
                videoFile.delete()
                MultiThreadDownloadEngine.cleanupResumeMeta(videoFile)
                MultiThreadDownloadEngine.cleanupResumeMeta(tempAudioFile)
                DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
                val muxErrMsg = localizedContext.getString(R.string.error_audio_mux_failed)
                recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, muxErrMsg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
                showToast(muxErrMsg)
                return null
            }
            tempAudioFile.delete()
            videoFile.delete()
            MultiThreadDownloadEngine.cleanupResumeMeta(videoFile)
            MultiThreadDownloadEngine.cleanupResumeMeta(tempAudioFile)
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            val muxErrMsg = localizedContext.getString(R.string.error_audio_mux_failed)
            recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, muxErrMsg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
            showToast(muxErrMsg)
            return null
        } catch (e: CancellationException) {
            val wasPaused = DownloadWorkManager.isPaused(id.toString())
            DownloadWorkManager.unmarkPaused(id.toString())
            if (!wasPaused) {
                tempAudioFile.delete()
                MultiThreadDownloadEngine.cleanupResumeMeta(tempAudioFile)
            }
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            QueueOrchestrator.dispatchNext(applicationContext)
            throw e
        } catch (_: Exception) {
            tempAudioFile.delete()
            videoFile.delete()
            MultiThreadDownloadEngine.cleanupResumeMeta(videoFile)
            MultiThreadDownloadEngine.cleanupResumeMeta(tempAudioFile)
            DownloadNotificationManager.cancelNotification(applicationContext, activeNotificationId)
            val muxErrMsg = localizedContext.getString(R.string.error_audio_mux_failed)
            recordFailure(repository, displayName, mediaItem.sourcePlatform, effectiveTargetUrl, muxErrMsg, isAudioOnly, mediaItem.thumbnailUri, mediaItem.isVideo, taskId = taskId, isVault = isVault)
            showToast(muxErrMsg)
            return null
        }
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

    private fun isImageNameOrUrl(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val clean = value.substringBefore('?').substringBefore('#').lowercase()
        return clean.endsWith(".jpg") ||
            clean.endsWith(".jpeg") ||
            clean.endsWith(".png") ||
            clean.endsWith(".webp") ||
            clean.endsWith(".gif")
    }

    private fun detectImageMagicExtension(file: File): String? {
        if (!file.exists() || file.length() < 12L) return null
        return try {
            val header = ByteArray(12)
            val read = file.inputStream().use { it.read(header) }
            if (read < 12) return null
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            val b2 = header[2].toInt() and 0xFF
            val b3 = header[3].toInt() and 0xFF
            when {
                b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF -> "jpg"
                b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47 -> "png"
                b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38 -> "gif"
                b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
                    (header[8].toInt() and 0xFF) == 0x57 &&
                    (header[9].toInt() and 0xFF) == 0x45 &&
                    (header[10].toInt() and 0xFF) == 0x42 &&
                    (header[11].toInt() and 0xFF) == 0x50 -> "webp"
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
