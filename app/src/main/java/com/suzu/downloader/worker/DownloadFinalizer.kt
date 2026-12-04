package com.suzu.downloader.worker

import android.content.Context
import android.net.Uri
import com.suzu.downloader.data.local.PersistentHistoryIndex
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.DownloadRepository
import com.suzu.downloader.data.vault.VaultManager
import com.suzu.downloader.downloader.MultiThreadDownloadEngine
import com.suzu.downloader.util.ZipExtractorHelper
import java.io.File

/**
 * Mengelola finalisasi berkas hasil unduhan: ekstraksi arsip ZIP otomatis, penyimpanan ke Vault
 * atau MediaStore/SAF publik, serta pencatatan ke Room Database dan PersistentHistoryIndex.
 */
object DownloadFinalizer {

    data class FinalizeResult(
        val savedUri: String,
        val actualDisplayName: String,
        val isVideo: Boolean,
    )

    suspend fun tryFinalizeExtractedZip(
        context: Context,
        zipFile: File,
        displayName: String,
        targetUrl: String,
        validSourceUrl: String?,
        isAudioOnly: Boolean,
        isVault: Boolean,
        preferredQuality: String?,
        headersJson: String?,
        taskId: Long,
        mediaItem: MediaItem,
        repository: DownloadRepository,
        mediaStoreManager: MediaStoreManager,
    ): FinalizeResult? {
        if (!displayName.endsWith(".zip", ignoreCase = true) || isAudioOnly) return null

        val extractDir = File(context.cacheDir, "zip_extract_${System.currentTimeMillis()}")
        val extractedMedia = try {
            ZipExtractorHelper.extractMediaFromZip(zipFile, extractDir)
        } catch (_: Exception) {
            emptyList()
        }

        if (extractedMedia.isEmpty()) {
            extractDir.deleteRecursively()
            return null
        }

        var firstSavedUri: Uri? = null
        var firstDisplayName: String? = null
        var firstIsVideo = true
        val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)

        extractedMedia.forEachIndexed { idx, entry ->
            val epSavedUri: Uri?
            val epActualName: String
            val epSize = entry.file.length()

            if (isVault) {
                val vaultFile = VaultManager.saveToVault(
                    context = context,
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
                    preferredQuality = preferredQuality,
                    isVault = isVault,
                    headersJson = headersJson,
                )
                repository.insert(entity)
            } else {
                entry.file.delete()
            }
        }

        zipFile.delete()
        MultiThreadDownloadEngine.cleanupResumeMeta(zipFile)
        extractDir.deleteRecursively()

        val saved = firstSavedUri ?: return null
        val savedName = firstDisplayName ?: return null
        repository.deletePausedOrFailed(displayName, targetUrl)
        UserPreferencesRepository.setHistoryExplicitlyClearedSync(context, false)
        return FinalizeResult(
            savedUri = saved.toString(),
            actualDisplayName = savedName,
            isVideo = firstIsVideo,
        )
    }

    suspend fun finalizeSingleFile(
        context: Context,
        fileToSave: File,
        finalDisplayName: String,
        finalIsVideo: Boolean,
        targetUrl: String,
        validSourceUrl: String?,
        isAudioOnly: Boolean,
        isVault: Boolean,
        preferredQuality: String?,
        headersJson: String?,
        taskId: Long,
        mediaItem: MediaItem,
        repository: DownloadRepository,
        mediaStoreManager: MediaStoreManager,
    ): FinalizeResult? {
        val savedMediaUri: Uri?
        val actualDisplayName: String

        if (isVault) {
            val vaultFile = VaultManager.saveToVault(
                context = context,
                sourceFile = fileToSave,
                desiredName = finalDisplayName,
            )
            savedMediaUri = Uri.fromFile(vaultFile)
            actualDisplayName = vaultFile.name
        } else {
            val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)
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
            return null
        }

        val lastSavedUri = savedMediaUri.toString()
        repository.deletePausedOrFailed(actualDisplayName, targetUrl)
        repository.deletePausedOrFailed(finalDisplayName, targetUrl)

        val fileSizeBytes = if (isVault) {
            File(savedMediaUri.path.orEmpty()).length()
        } else {
            fileToSave.length()
        }
        val resolvedThumbnailUri = when {
            finalIsVideo || !isAudioOnly -> lastSavedUri
            else -> mediaItem.thumbnailUri
        }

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
            PersistentHistoryIndex.recordDownload(
                fileName = actualDisplayName,
                sourceUrl = validSourceUrl,
                platform = mediaItem.sourcePlatform,
                context = context,
                thumbnailUrl = resolvedThumbnailUri,
            )
            val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)
            if (!customFolderUri.isNullOrBlank()) {
                mediaStoreManager.recordSafDownloadHistory(
                    treeUriString = customFolderUri,
                    fileName = actualDisplayName,
                    sourceUrl = validSourceUrl,
                    platform = mediaItem.sourcePlatform,
                )
            }
        }
        UserPreferencesRepository.setHistoryExplicitlyClearedSync(context, false)

        return FinalizeResult(
            savedUri = lastSavedUri,
            actualDisplayName = actualDisplayName,
            isVideo = finalIsVideo,
        )
    }
}
