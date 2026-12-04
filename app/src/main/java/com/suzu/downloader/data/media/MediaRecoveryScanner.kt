package com.suzu.downloader.data.media

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.suzu.downloader.data.local.PersistentHistoryIndex
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import java.io.File

/**
 * Memindai direktori MediaStore publik, direktori langsung legacy, dan folder SAF kustom
 * untuk memulihkan catatan unduhan saat database kosong atau pasca instalasi ulang.
 */
object MediaRecoveryScanner {

    private const val TAG = "MediaRecoveryScanner"

    fun scanAndRestoreExistingDownloads(context: Context): List<DownloadHistoryEntity> {
        PersistentHistoryIndex.init(context)
        val restoredList = mutableListOf<DownloadHistoryEntity>()
        val seenFileNames = mutableSetOf<String>()

        val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)
        val safHistoryMap = if (!customFolderUri.isNullOrBlank()) {
            SafHistoryHelper.readSafHistoryIndex(context, customFolderUri)
        } else emptyMap()

        scanCollection(
            context = context,
            contentUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            isVideo = true,
            folderName = "Movies/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
            safHistoryMap = safHistoryMap,
        )

        scanCollection(
            context = context,
            contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            folderName = "Pictures/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
            safHistoryMap = safHistoryMap,
        )

        scanCollection(
            context = context,
            contentUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            folderName = "Music/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
            safHistoryMap = safHistoryMap,
            includeDescription = false,
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            scanCollection(
                context = context,
                contentUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                isVideo = false,
                folderName = "Download/SuzuDownloader",
                into = restoredList,
                seenFileNames = seenFileNames,
                safHistoryMap = safHistoryMap,
                includeDescription = false,
            )
        }

        scanDirectDirectories(
            context = context,
            into = restoredList,
            seenFileNames = seenFileNames,
            safHistoryMap = safHistoryMap,
        )

        if (!customFolderUri.isNullOrBlank()) {
            scanCustomFolderSaf(context, customFolderUri, restoredList, seenFileNames, safHistoryMap)
        }

        return restoredList.sortedByDescending { it.timestamp }
    }

    private fun scanCollection(
        context: Context,
        contentUri: Uri,
        isVideo: Boolean,
        folderName: String,
        into: MutableList<DownloadHistoryEntity>,
        seenFileNames: MutableSet<String>,
        safHistoryMap: Map<String, String> = emptyMap(),
        includeDescription: Boolean = true,
    ) {
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            listOfNotNull(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.SIZE,
                if (includeDescription) MediaStoreManager.COLUMN_DESCRIPTION else null,
            ).toTypedArray()
        } else {
            listOfNotNull(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.SIZE,
                if (includeDescription) MediaStoreManager.COLUMN_DESCRIPTION else null,
            ).toTypedArray()
        }

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.MediaColumns.DATA} LIKE ?"
        }
        val selectionArgs = arrayOf("%$folderName%")

        try {
            context.contentResolver.query(
                contentUri,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val descCol = if (includeDescription) cursor.getColumnIndex(MediaStoreManager.COLUMN_DESCRIPTION) else -1

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: continue
                    if (displayName.equals("suzu_history_index.json", ignoreCase = true) ||
                        displayName.startsWith("suzu_history_index (", ignoreCase = true)
                    ) continue
                    val normalizedKey = displayName.lowercase().trim()
                    if (!seenFileNames.add(normalizedKey)) continue

                    val dateAdded = if (dateCol != -1) cursor.getLong(dateCol) * 1000L else System.currentTimeMillis()
                    val sizeBytes = if (sizeCol != -1) cursor.getLong(sizeCol) else 0L
                    val itemUri = ContentUris.withAppendedId(contentUri, mediaId)
                    val platform = resolvePlatformFromFileName(displayName)

                    val description = if (descCol != -1) cursor.getString(descCol) else null
                    val mediaStoreUrl = if (!description.isNullOrBlank() && description.startsWith("suzu_url:")) {
                        description.removePrefix("suzu_url:").trim().takeIf { it.isNotBlank() }
                    } else null

                    val sourceUrl = mediaStoreUrl
                        ?: safHistoryMap[normalizedKey]
                        ?: DownloadFormatUtils.resolveUrlFromFileName(displayName)
                        ?: PersistentHistoryIndex.lookupSourceUrl(displayName, context)

                    val resolvedThumbnail = resolveRestoredThumbnailUri(
                        fileName = displayName,
                        sourceUrl = sourceUrl,
                        mediaUri = itemUri.toString(),
                        isVideo = isVideo,
                        isAudioOnly = contentUri == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI ||
                            displayName.lowercase().let {
                                it.endsWith(".opus") || it.endsWith(".ogg") || it.endsWith(".m4a") ||
                                    it.endsWith(".mp3") || it.endsWith(".aac") || it.endsWith(".flac")
                            },
                        context = context,
                    )

                    into.add(
                        DownloadHistoryEntity(
                            fileName = displayName,
                            platform = platform,
                            thumbnailUri = resolvedThumbnail,
                            mediaUri = itemUri.toString(),
                            isVideo = isVideo,
                            timestamp = dateAdded,
                            downloadedBytes = sizeBytes,
                            totalBytes = sizeBytes,
                            sourceUrl = sourceUrl,
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun scanDirectDirectories(
        context: Context,
        into: MutableList<DownloadHistoryEntity>,
        seenFileNames: MutableSet<String>,
        safHistoryMap: Map<String, String> = emptyMap(),
    ) {
        val targetDirs = listOf(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SuzuDownloader"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SuzuDownloader"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "SuzuDownloader"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SuzuDownloader"),
        )

        for (dir in targetDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val files = dir.listFiles() ?: continue
            for (file in files) {
                if (file.isDirectory || file.length() == 0L) continue
                val name = file.name
                if (name.equals(".suzu_history.json", ignoreCase = true) ||
                    name.startsWith("suzu_history_index", ignoreCase = true)
                ) continue
                val normalizedKey = name.lowercase().trim()
                if (!seenFileNames.add(normalizedKey)) continue

                val lower = name.lowercase()
                val isVideo = lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".mov")
                val isImage = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif")
                val isAudio = lower.endsWith(".m4a") || lower.endsWith(".mp3") || lower.endsWith(".aac") || lower.endsWith(".wav") || lower.endsWith(".ogg")

                val collection = when {
                    isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Files.getContentUri("external")
                }

                var resolvedUri: Uri? = null
                try {
                    context.contentResolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID),
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                        arrayOf(name),
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                            resolvedUri = ContentUris.withAppendedId(collection, id)
                        }
                    }
                } catch (_: Exception) {
                }

                val finalUri = resolvedUri ?: Uri.fromFile(file)
                val platform = resolvePlatformFromFileName(name)
                val sourceUrl = safHistoryMap[normalizedKey]
                    ?: DownloadFormatUtils.resolveUrlFromFileName(name)
                    ?: PersistentHistoryIndex.lookupSourceUrl(name, context)
                val resolvedThumbnail = resolveRestoredThumbnailUri(
                    fileName = name,
                    sourceUrl = sourceUrl,
                    mediaUri = finalUri.toString(),
                    isVideo = isVideo,
                    isAudioOnly = isAudio,
                    context = context,
                )

                into.add(
                    DownloadHistoryEntity(
                        fileName = name,
                        platform = platform,
                        thumbnailUri = resolvedThumbnail,
                        mediaUri = finalUri.toString(),
                        isVideo = isVideo,
                        timestamp = file.lastModified(),
                        downloadedBytes = file.length(),
                        totalBytes = file.length(),
                        sourceUrl = sourceUrl,
                    )
                )
            }
        }
    }

    fun scanCustomFolderSaf(
        context: Context,
        treeUriString: String,
        into: MutableList<DownloadHistoryEntity>,
        seenFileNames: MutableSet<String>,
        safHistoryMap: Map<String, String>,
    ) {
        if (treeUriString.isBlank()) return
        try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    DocumentsContract.Document.COLUMN_SIZE,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val dateCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        val displayName = cursor.getString(nameCol) ?: continue
                        if (displayName.equals("suzu_history_auto.json", ignoreCase = true)) continue
                        val normalizedKey = displayName.lowercase().trim()
                        if (!seenFileNames.add(normalizedKey)) continue

                        val childDocId = cursor.getString(idCol)
                        val itemUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                        val mimeType = if (mimeCol != -1) cursor.getString(mimeCol).orEmpty() else ""
                        val isVideo = mimeType.startsWith("video/") || displayName.endsWith(".mp4", ignoreCase = true) || displayName.endsWith(".mkv", ignoreCase = true)
                        val lastModified = if (dateCol != -1) cursor.getLong(dateCol) else System.currentTimeMillis()
                        val size = if (sizeCol != -1) cursor.getLong(sizeCol) else 0L

                        val sourceUrl = safHistoryMap[normalizedKey]
                            ?: DownloadFormatUtils.resolveUrlFromFileName(displayName)
                            ?: PersistentHistoryIndex.lookupSourceUrl(displayName, context)
                        val isAudio = mimeType.startsWith("audio/") || displayName.lowercase().let {
                            it.endsWith(".opus") || it.endsWith(".ogg") || it.endsWith(".m4a") ||
                                it.endsWith(".mp3") || it.endsWith(".aac") || it.endsWith(".flac")
                        }
                        val resolvedThumbnail = resolveRestoredThumbnailUri(
                            fileName = displayName,
                            sourceUrl = sourceUrl,
                            mediaUri = itemUri.toString(),
                            isVideo = isVideo,
                            isAudioOnly = isAudio,
                            context = context,
                        )

                        into.add(
                            DownloadHistoryEntity(
                                fileName = displayName,
                                platform = resolvePlatformFromFileName(displayName),
                                thumbnailUri = resolvedThumbnail,
                                mediaUri = itemUri.toString(),
                                isVideo = isVideo,
                                timestamp = lastModified,
                                downloadedBytes = size,
                                totalBytes = size,
                                sourceUrl = sourceUrl,
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memindai folder kustom SAF: ${e.message}")
        }
    }

    private fun resolveRestoredThumbnailUri(
        fileName: String,
        sourceUrl: String?,
        mediaUri: String,
        isVideo: Boolean,
        isAudioOnly: Boolean,
        context: Context,
    ): String? {
        val indexedThumb = PersistentHistoryIndex.lookupThumbnailUrl(fileName, context)
            ?.takeIf { it.isNotBlank() }
        if (indexedThumb != null) return indexedThumb

        val ytId = extractYouTubeVideoId(sourceUrl)
        if (ytId != null) {
            return "https://i.ytimg.com/vi/$ytId/hqdefault.jpg"
        }

        return if (isAudioOnly && !isVideo) null else mediaUri
    }

    private fun extractYouTubeVideoId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val patterns = listOf(
            Regex("""(?:v=|/shorts/|youtu\.be/)([A-Za-z0-9_-]{11})"""),
        )
        for (regex in patterns) {
            val match = regex.find(url)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    fun resolvePlatformFromFileName(fileName: String): String {
        return when {
            fileName.contains("_FB_", ignoreCase = true) || fileName.contains("Facebook", ignoreCase = true) -> "Facebook"
            fileName.contains("_TikTok_", ignoreCase = true) -> "TikTok"
            fileName.contains("_Instagram_", ignoreCase = true) || fileName.contains("_IG_", ignoreCase = true) -> "Instagram"
            fileName.contains("_X_", ignoreCase = true) || fileName.contains("Twitter", ignoreCase = true) -> "X"
            fileName.contains("_YT_", ignoreCase = true) || fileName.contains("YouTube", ignoreCase = true) -> "YouTube"
            fileName.contains("_Reddit_", ignoreCase = true) -> "Reddit"
            fileName.contains("_Pinterest_", ignoreCase = true) -> "Pinterest"
            else -> "Direct"
        }
    }
}
