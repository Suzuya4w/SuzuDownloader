package com.suzu.downloader.data.media

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.suzu.downloader.data.local.PersistentHistoryIndex
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException

sealed interface DeleteResult {
    object Success : DeleteResult
    data class RequiresPermission(val intentSender: IntentSender) : DeleteResult
    data class Failed(val message: String? = null) : DeleteResult
}

sealed interface BulkDeleteResult {
    data class Completed(val deletedIds: List<Long>) : BulkDeleteResult
    data class RequiresPermission(
        val intentSender: IntentSender,
        val idsNeedingPermission: List<Long>,
        val directlyDeletedIds: List<Long>,
    ) : BulkDeleteResult
}

class MediaStoreManager(private val context: Context) {

    companion object {
        const val COLUMN_DESCRIPTION = "description"

        fun resolveRelativeSubDir(
            displayName: String,
            isVideo: Boolean,
            platform: String? = null,
            groupByPlatform: Boolean = false,
        ): String {
            val lower = displayName.lowercase()
            val isAudio = lower.endsWith(".m4a") ||
                    lower.endsWith(".mp3") ||
                    lower.endsWith(".aac") ||
                    lower.endsWith(".wav") ||
                    lower.endsWith(".ogg")
            val isImage = lower.endsWith(".jpg") ||
                    lower.endsWith(".jpeg") ||
                    lower.endsWith(".png") ||
                    lower.endsWith(".webp") ||
                    lower.endsWith(".gif")
            val isArchiveOrDoc = lower.endsWith(".rar") ||
                    lower.endsWith(".zip") ||
                    lower.endsWith(".7z") ||
                    lower.endsWith(".tar") ||
                    lower.endsWith(".gz") ||
                    lower.endsWith(".pdf") ||
                    lower.endsWith(".apk") ||
                    lower.endsWith(".exe") ||
                    lower.endsWith(".iso") ||
                    lower.endsWith(".bin")
            val baseDir = when {
                isAudio -> "Music/SuzuDownloader"
                isArchiveOrDoc -> "Download/SuzuDownloader"
                isVideo -> "Movies/SuzuDownloader"
                isImage -> "Pictures/SuzuDownloader"
                else -> "Download/SuzuDownloader"
            }
            return if (groupByPlatform && !platform.isNullOrBlank()) {
                val sanitized = platform.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
                if (sanitized.isNotBlank()) "$baseDir/$sanitized" else baseDir
            } else {
                baseDir
            }
        }
    }

    /**
     * Memeriksa apakah file fisik media masih eksis di memori perangkat
     * (baik via URI MediaStore, SAF, maupun file langsung di direktori publik).
     */
    fun checkMediaExists(mediaUriString: String?, fileName: String? = null): Boolean {
        return findMediaStoreUri(mediaUriString, fileName) != null
    }

    /**
     * Memindai folder publik SuzuDownloader (Movies, Pictures, Download) untuk memulihkan
     * catatan unduhan lama secara otomatis jika aplikasi pernah di-uninstall lalu di-install kembali.
     */
    fun scanAndRestoreExistingDownloads(): List<DownloadHistoryEntity> {
        val restoredList = mutableListOf<DownloadHistoryEntity>()
        val seenFileNames = mutableSetOf<String>()

        val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)
        val safHistoryMap = if (!customFolderUri.isNullOrBlank()) {
            readSafHistoryIndex(customFolderUri)
        } else emptyMap()

        // 1. Scan folder Video via MediaStore
        scanCollection(
            contentUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            isVideo = true,
            folderName = "Movies/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
            safHistoryMap = safHistoryMap,
        )

        // 2. Scan folder Gambar via MediaStore
        scanCollection(
            contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            folderName = "Pictures/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
            safHistoryMap = safHistoryMap,
        )

        // 3. Scan folder Audio via MediaStore
        scanCollection(
            contentUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            folderName = "Music/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
            safHistoryMap = safHistoryMap,
        )

        // 4. Scan folder Download via MediaStore (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            scanCollection(
                contentUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                isVideo = false,
                folderName = "Download/SuzuDownloader",
                into = restoredList,
                seenFileNames = seenFileNames,
                safHistoryMap = safHistoryMap,
            )
        }

        // 5. Fallback Direct Filesystem Scan (folder fisik Movies, Pictures, Music, Download)
        scanDirectDirectories(into = restoredList, seenFileNames = seenFileNames, safHistoryMap = safHistoryMap)

        // 6. Scan Custom Folder SAF jika aktif
        if (!customFolderUri.isNullOrBlank()) {
            scanCustomFolderSaf(customFolderUri, restoredList, seenFileNames, safHistoryMap)
        }

        // Urutkan dari yang terbaru ke terlama agar pemulihan awal langsung menampilkan item terbaru di atas
        return restoredList.sortedByDescending { it.timestamp }
    }

    private fun scanCollection(
        contentUri: Uri,
        isVideo: Boolean,
        folderName: String,
        into: MutableList<DownloadHistoryEntity>,
        seenFileNames: MutableSet<String>,
        safHistoryMap: Map<String, String> = emptyMap(),
    ) {
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.SIZE,
                COLUMN_DESCRIPTION,
            )
        } else {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.SIZE,
                COLUMN_DESCRIPTION,
            )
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
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val descCol = cursor.getColumnIndex(COLUMN_DESCRIPTION)

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: continue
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
                        ?: PersistentHistoryIndex.lookupSourceUrl(displayName)

                    val entity = DownloadHistoryEntity(
                        fileName = displayName,
                        platform = platform,
                        thumbnailUri = itemUri.toString(),
                        mediaUri = itemUri.toString(),
                        isVideo = isVideo,
                        timestamp = dateAdded,
                        downloadedBytes = sizeBytes,
                        totalBytes = sizeBytes,
                        sourceUrl = sourceUrl,
                    )
                    into.add(entity)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun resolvePlatformFromFileName(fileName: String): String {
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

    private fun scanDirectDirectories(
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
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                            resolvedUri = ContentUris.withAppendedId(collection, id)
                        }
                    }
                } catch (_: Exception) {}

                val finalUri = resolvedUri ?: Uri.fromFile(file)
                val platform = resolvePlatformFromFileName(name)
                val sourceUrl = safHistoryMap[normalizedKey]
                    ?: DownloadFormatUtils.resolveUrlFromFileName(name)
                    ?: PersistentHistoryIndex.lookupSourceUrl(name)

                into.add(
                    DownloadHistoryEntity(
                        fileName = name,
                        platform = platform,
                        thumbnailUri = finalUri.toString(),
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

    /**
     * Memindai file yang tersimpan di dalam folder kustom SAF (Storage Access Framework) pengguna.
     */
    fun scanCustomFolderSaf(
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
                null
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
                            ?: PersistentHistoryIndex.lookupSourceUrl(displayName)

                        val entity = DownloadHistoryEntity(
                            fileName = displayName,
                            platform = resolvePlatformFromFileName(displayName),
                            thumbnailUri = itemUri.toString(),
                            mediaUri = itemUri.toString(),
                            isVideo = isVideo,
                            timestamp = lastModified,
                            downloadedBytes = size,
                            totalBytes = size,
                            sourceUrl = sourceUrl,
                        )
                        into.add(entity)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("MediaStoreManager", "Gagal memindai folder kustom SAF: ${e.message}")
        }
    }

    /**
     * Memperbarui suzu_history_auto.json di dalam folder SAF kustom tanpa menduplikasi file.
     * Mencari keberadaan berkas terlebih dahulu menggunakan DocumentsContract.buildChildDocumentsUriUsingTree,
     * jika ada ditimpa menggunakan mode "wt", jika belum ada baru dibuat.
     */
    fun recordSafDownloadHistory(
        treeUriString: String,
        fileName: String,
        sourceUrl: String?,
        platform: String = "Direct",
    ) {
        if (treeUriString.isBlank() || fileName.isBlank() || sourceUrl.isNullOrBlank()) return
        try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var existingFileUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameCol)
                        if (name.equals("suzu_history_auto.json", ignoreCase = true)) {
                            val childDocId = cursor.getString(idCol)
                            existingFileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                            break
                        }
                    }
                }
            }

            val rootJson = if (existingFileUri != null) {
                try {
                    resolver.openInputStream(existingFileUri!!)?.use { inputStream ->
                        val text = inputStream.bufferedReader(Charsets.UTF_8).readText()
                        if (text.isNotBlank()) JSONObject(text) else JSONObject()
                    } ?: JSONObject()
                } catch (_: Exception) {
                    JSONObject()
                }
            } else {
                JSONObject()
            }

            val normKey = fileName.lowercase().trim()
            val entry = JSONObject().apply {
                put("sourceUrl", sourceUrl)
                put("platform", platform)
                put("timestamp", System.currentTimeMillis())
            }
            rootJson.put(normKey, entry)

            val targetUri = existingFileUri ?: run {
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                DocumentsContract.createDocument(
                    resolver,
                    parentDocUri,
                    "application/json",
                    "suzu_history_auto.json"
                )
            } ?: return

            resolver.openOutputStream(targetUri, "wt")?.use { outputStream ->
                outputStream.writer(Charsets.UTF_8).use { writer ->
                    writer.write(rootJson.toString(2))
                    writer.flush()
                }
            }
        } catch (e: Exception) {
            Log.w("MediaStoreManager", "Gagal auto-mirroring riwayat ke SAF: ${e.message}")
        }
    }

    /**
     * Membaca suzu_history_auto.json dari folder SAF kustom untuk pemulihan riwayat link.
     */
    fun readSafHistoryIndex(treeUriString: String): Map<String, String> {
        if (treeUriString.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var targetUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameCol)
                        if (name.equals("suzu_history_auto.json", ignoreCase = true)) {
                            val childDocId = cursor.getString(idCol)
                            targetUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                            break
                        }
                    }
                }
            }

            if (targetUri != null) {
                resolver.openInputStream(targetUri!!)?.use { inputStream ->
                    val text = inputStream.bufferedReader(Charsets.UTF_8).readText()
                    if (text.isNotBlank()) {
                        val json = JSONObject(text)
                        val keys = json.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            val obj = json.optJSONObject(key)
                            val url = obj?.optString("sourceUrl") ?: json.optString(key)
                            if (!url.isNullOrBlank()) {
                                result[key.lowercase().trim()] = url
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("MediaStoreManager", "Gagal membaca indeks riwayat SAF: ${e.message}")
        }
        return result
    }

    /**
     * Mencari URI MediaStore yang sesuai untuk file tertentu berdasarkan URI atau DISPLAY_NAME.
     * Mampu menelusuri database MediaStore, dokumen SAF, maupun file langsung di direktori publik (termasuk subfolder).
     */
    fun findMediaStoreUri(mediaUriString: String?, fileName: String?): Uri? {
        val resolver = context.contentResolver

        // 1. Cek jika mediaUriString adalah URI valid
        if (!mediaUriString.isNullOrBlank()) {
            try {
                val uri = Uri.parse(mediaUriString)
                if (uri.scheme.equals("file", ignoreCase = true)) {
                    val file = File(uri.path.orEmpty())
                    if (file.exists() && file.length() > 0L) return uri
                } else if (DocumentsContract.isDocumentUri(context, uri)) {
                    val exists = try {
                        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use {
                            it.moveToFirst()
                        } ?: false
                    } catch (_: Exception) { false }
                    if (exists) return uri
                } else if (uri.authority == MediaStore.AUTHORITY || uri.scheme.equals("content", ignoreCase = true)) {
                    val exists = resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use {
                        it.moveToFirst()
                    } ?: false
                    if (exists) return uri
                }
            } catch (_: Exception) {}
        }

        // 2. Jika bukan URI valid atau file telah dipulihkan dari disk, cari di koleksi MediaStore berdasarkan DISPLAY_NAME
        val targetName = fileName ?: mediaUriString?.substringAfterLast('/')?.substringBefore('?')
        if (!targetName.isNullOrBlank()) {
            val collections = mutableListOf(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                collections.add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            }
            collections.add(MediaStore.Files.getContentUri("external"))

            // A. Pencarian exact match
            for (collection in collections) {
                try {
                    resolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID),
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                        arrayOf(targetName),
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                            return ContentUris.withAppendedId(collection, id)
                        }
                    }
                } catch (_: Exception) {}
            }

            // B. Pencarian prefix match (jika Android MediaStore menambahkan suffix " (1)" akibat bentrok nama)
            val baseName = targetName.substringBeforeLast('.')
            val ext = targetName.substringAfterLast('.', "")
            if (baseName.isNotBlank()) {
                for (collection in collections) {
                    try {
                        resolver.query(
                            collection,
                            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                            arrayOf("$baseName%"),
                            null
                        )?.use { cursor ->
                            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                            while (cursor.moveToNext()) {
                                val name = cursor.getString(nameCol)
                                if (name != null && (name.equals(targetName, ignoreCase = true) || (ext.isNotBlank() && name.endsWith(ext, ignoreCase = true)))) {
                                    val id = cursor.getLong(idCol)
                                    return ContentUris.withAppendedId(collection, id)
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }

            // C. Cek keberadaan file langsung di direktori publik perangkat (termasuk subfolder platform)
            val publicDirs = listOf(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SuzuDownloader"),
            )
            for (dir in publicDirs) {
                try {
                    if (!dir.exists()) continue
                    val directFile = File(dir, targetName)
                    if (directFile.exists() && directFile.length() > 0L) {
                        return Uri.fromFile(directFile)
                    }
                    val subDirs = dir.listFiles { f -> f.isDirectory }
                    if (subDirs != null) {
                        for (sub in subDirs) {
                            val subFile = File(sub, targetName)
                            if (subFile.exists() && subFile.length() > 0L) {
                                return Uri.fromFile(subFile)
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        return null
    }

    /**
     * Memeriksa keberadaan file langsung di direktori publik perangkat (termasuk subdirektori platform).
     */
    fun checkDirectFileExists(fileName: String): Boolean {
        val publicDirs = listOf(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SuzuDownloader"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SuzuDownloader"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "SuzuDownloader"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SuzuDownloader"),
        )
        for (dir in publicDirs) {
            try {
                if (!dir.exists()) continue
                val candidate = File(dir, fileName)
                if (candidate.exists() && candidate.length() > 0L) return true
                val subDirs = dir.listFiles { f -> f.isDirectory }
                if (subDirs != null) {
                    for (sub in subDirs) {
                        val subCandidate = File(sub, fileName)
                        if (subCandidate.exists() && subCandidate.length() > 0L) return true
                    }
                }
            } catch (_: Exception) {}
        }
        return false
    }

    /**
     * Menghapus file fisik media dari penyimpanan perangkat (MediaStore / publik / SAF).
     * Jika file tidak dimiliki langsung oleh app (misal pasca install ulang pada Android 11+),
     * mengembalikan DeleteResult.RequiresPermission agar Activity dapat meminta konfirmasi sistem.
     */
    fun deletePhysicalMedia(mediaUriString: String?, fileName: String? = null): DeleteResult {
        val targetName = fileName ?: mediaUriString?.substringAfterLast('/')?.substringBefore('?')
        val uri = findMediaStoreUri(mediaUriString, targetName)

        // 1. Jika merupakan dokumen SAF
        if (uri != null && DocumentsContract.isDocumentUri(context, uri)) {
            return try {
                if (DocumentsContract.deleteDocument(context.contentResolver, uri)) {
                    if (targetName != null) cleanupStagingFile(targetName)
                    DeleteResult.Success
                } else {
                    DeleteResult.Failed("Gagal menghapus dokumen SAF")
                }
            } catch (e: Exception) {
                DeleteResult.Failed(e.message)
            }
        }

        // 2. Jika merupakan URI MediaStore
        if (uri != null && (uri.authority == MediaStore.AUTHORITY || uri.scheme.equals("content", ignoreCase = true))) {
            try {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) {
                    if (targetName != null) cleanupStagingFile(targetName)
                    return DeleteResult.Success
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    // Pada Android 11+, jika rows == 0 dan file masih ada di storage, mintakan konfirmasi izin sistem
                    if (checkMediaExists(uri.toString()) || (targetName != null && checkDirectFileExists(targetName))) {
                        val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, listOf(uri))
                        return DeleteResult.RequiresPermission(pendingIntent.intentSender)
                    } else {
                        if (targetName != null) cleanupStagingFile(targetName)
                        return DeleteResult.Success
                    }
                }
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    return try {
                        val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, listOf(uri))
                        DeleteResult.RequiresPermission(pendingIntent.intentSender)
                    } catch (ex: Exception) {
                        DeleteResult.Failed(ex.message)
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
                    return DeleteResult.RequiresPermission(e.userAction.actionIntent.intentSender)
                }
            }
        }

        // 3. Coba hapus file fisik langsung (berkas file:// atau Android < 10)
        var anyDeleted = false
        if (!mediaUriString.isNullOrBlank() && mediaUriString.startsWith("file:", ignoreCase = true)) {
            try {
                val f = File(Uri.parse(mediaUriString).path.orEmpty())
                if (f.exists() && f.delete()) {
                    anyDeleted = true
                }
            } catch (_: Exception) {}
        }

        if (!targetName.isNullOrBlank()) {
            val publicDirs = listOf(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SuzuDownloader"),
            )
            for (dir in publicDirs) {
                try {
                    val candidate = File(dir, targetName)
                    if (candidate.exists() && candidate.delete()) {
                        anyDeleted = true
                    }
                } catch (_: Exception) {}
            }
            cleanupStagingFile(targetName)
        }

        // 4. Verifikasi akhir: jika file sudah tidak ada di penyimpanan, sukses
        val stillExists = checkMediaExists(mediaUriString) || (targetName != null && checkDirectFileExists(targetName))
        return if (anyDeleted || !stillExists) {
            DeleteResult.Success
        } else {
            DeleteResult.Failed("File tidak dapat dihapus dari penyimpanan")
        }
    }

    /**
     * Menghapus beberapa file fisik media secara massal.
     * Mengelompokkan URI yang memerlukan konfirmasi izin sistem pada Android 11+
     * sehingga hanya memunculkan 1 dialog konfirmasi sistem untuk semua item sekaligus.
     */
    fun deleteMultiplePhysicalMedia(items: List<DownloadHistoryItem>): BulkDeleteResult {
        val directlyDeletedIds = mutableListOf<Long>()
        val urisNeedingPermission = mutableListOf<Uri>()
        val idsNeedingPermission = mutableListOf<Long>()
        var api29IntentSender: IntentSender? = null

        for (item in items) {
            val targetName = item.fileName.ifBlank { item.mediaUri?.substringAfterLast('/')?.substringBefore('?').orEmpty() }
            val uri = findMediaStoreUri(item.mediaUri, targetName)

            // 1. SAF Document
            if (uri != null && DocumentsContract.isDocumentUri(context, uri)) {
                try {
                    if (DocumentsContract.deleteDocument(context.contentResolver, uri)) {
                        directlyDeletedIds.add(item.id)
                        cleanupStagingFile(targetName)
                        continue
                    }
                } catch (_: Exception) {}
            }

            // 2. MediaStore URI
            if (uri != null && (uri.authority == MediaStore.AUTHORITY || uri.scheme.equals("content", ignoreCase = true))) {
                try {
                    val rows = context.contentResolver.delete(uri, null, null)
                    if (rows > 0) {
                        directlyDeletedIds.add(item.id)
                        cleanupStagingFile(targetName)
                        continue
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        if (checkMediaExists(uri.toString()) || checkDirectFileExists(targetName)) {
                            urisNeedingPermission.add(uri)
                            idsNeedingPermission.add(item.id)
                            continue
                        } else {
                            directlyDeletedIds.add(item.id)
                            continue
                        }
                    }
                } catch (e: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        urisNeedingPermission.add(uri)
                        idsNeedingPermission.add(item.id)
                        continue
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
                        if (api29IntentSender == null) {
                            api29IntentSender = e.userAction.actionIntent.intentSender
                        }
                        idsNeedingPermission.add(item.id)
                        continue
                    }
                }
            }

            // 3. Direct file deletion fallback
            var directDeleted = false
            if (item.mediaUri?.startsWith("file:", ignoreCase = true) == true) {
                try {
                    val f = File(Uri.parse(item.mediaUri).path.orEmpty())
                    if (f.exists() && f.delete()) directDeleted = true
                } catch (_: Exception) {}
            }
            val publicDirs = listOf(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "SuzuDownloader"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SuzuDownloader"),
            )
            for (dir in publicDirs) {
                try {
                    val candidate = File(dir, targetName)
                    if (candidate.exists() && candidate.delete()) directDeleted = true
                } catch (_: Exception) {}
            }
            cleanupStagingFile(targetName)

            if (directDeleted || (!checkMediaExists(item.mediaUri) && !checkDirectFileExists(targetName))) {
                directlyDeletedIds.add(item.id)
            }
        }

        // Jika ada URI yang butuh izin sistem di Android 11+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && urisNeedingPermission.isNotEmpty()) {
            return try {
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, urisNeedingPermission)
                BulkDeleteResult.RequiresPermission(
                    intentSender = pendingIntent.intentSender,
                    idsNeedingPermission = idsNeedingPermission,
                    directlyDeletedIds = directlyDeletedIds,
                )
            } catch (_: Exception) {
                BulkDeleteResult.Completed(directlyDeletedIds)
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && api29IntentSender != null) {
            return BulkDeleteResult.RequiresPermission(
                intentSender = api29IntentSender,
                idsNeedingPermission = idsNeedingPermission,
                directlyDeletedIds = directlyDeletedIds,
            )
        } else {
            return BulkDeleteResult.Completed(directlyDeletedIds)
        }
    }

    private enum class StorageCategory {
        VIDEO,
        IMAGE,
        AUDIO,
        DOWNLOAD,
    }

    /**
     * Membuat atau mengambil file sementara di direktori privat aplikasi (App Cache)
     * untuk tempat penulisan segmen chunks via RandomAccessFile.
     * Menggunakan penamaan deterministik agar mendukung resume checkpoint (.suzu_meta).
     * Menerima taskId untuk mengisolasi file unduhan dan mencegah tabrakan file jika dua unduhan memiliki nama yang sama.
     */
    fun createStagingTempFile(fileName: String, taskId: Long? = null): File {
        val baseCacheDir = context.externalCacheDir ?: context.cacheDir
        val stagingDir = File(baseCacheDir, "staging").apply {
            if (!exists()) mkdirs()
        }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val prefix = if (taskId != null && taskId > 0L) "suzu_${taskId}_" else "suzu_"
        return File(stagingDir, "${prefix}${safeName}.tmp")
    }

    /**
     * Membersihkan file staging dan metadata checkpoint untuk file tertentu.
     */
    fun cleanupStagingFile(fileName: String, taskId: Long? = null) {
        try {
            val baseCacheDir = context.externalCacheDir ?: context.cacheDir
            val stagingDir = File(baseCacheDir, "staging")
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            if (taskId != null && taskId > 0L) {
                val target = File(stagingDir, "suzu_${taskId}_${safeName}.tmp")
                if (target.exists()) target.delete()
                val meta = File(stagingDir, "suzu_${taskId}_${safeName}.tmp.suzu_meta")
                if (meta.exists()) meta.delete()
            }
            val targetNoId = File(stagingDir, "suzu_${safeName}.tmp")
            if (targetNoId.exists()) targetNoId.delete()
            val metaNoId = File(stagingDir, "suzu_${safeName}.tmp.suzu_meta")
            if (metaNoId.exists()) metaNoId.delete()
        } catch (_: Exception) {}
    }

    /**
     * Menghitung total ukuran berkas cache sementara / staging (dalam bytes).
     */
    fun getStagingCacheSizeBytes(): Long {
        return try {
            val baseCacheDirs = listOfNotNull(context.externalCacheDir, context.cacheDir)
            var total = 0L
            for (dir in baseCacheDirs) {
                val stagingDir = File(dir, "staging")
                if (stagingDir.exists() && stagingDir.isDirectory) {
                    val files = stagingDir.listFiles() ?: emptyArray()
                    for (file in files) {
                        if (file.isFile) total += file.length()
                    }
                }
            }
            total
        } catch (_: Exception) {
            0L
        }
    }

    /**
     * Membersihkan seluruh berkas sementara di folder staging.
     * Mengembalikan jumlah total bytes yang berhasil dibebaskan.
     */
    fun clearStagingCache(): Long {
        return try {
            val baseCacheDirs = listOfNotNull(context.externalCacheDir, context.cacheDir)
            var bytesFreed = 0L
            for (dir in baseCacheDirs) {
                val stagingDir = File(dir, "staging")
                if (stagingDir.exists() && stagingDir.isDirectory) {
                    val files = stagingDir.listFiles() ?: emptyArray()
                    for (file in files) {
                        val len = file.length()
                        if (file.delete()) {
                            bytesFreed += len
                        }
                    }
                }
            }
            bytesFreed
        } catch (_: Exception) {
            0L
        }
    }

    /**
     * Memindahkan file yang sudah 100% lengkap dari Cache Staging ke MediaStore publik (Galeri/Downloads).
     * Mencegah file corrupt atau setengah unduh muncul di galeri pengguna.
     */
    fun saveToMediaStore(
        tempFile: File,
        displayName: String,
        isVideo: Boolean,
        customMimeType: String? = null,
        platform: String? = null,
        sourceUrl: String? = null,
    ): Uri? {
        if (!tempFile.exists() || tempFile.length() == 0L) {
            return null
        }

        val resolver = context.contentResolver
        val lower = displayName.lowercase()
        val isAudio = lower.endsWith(".m4a") ||
                lower.endsWith(".mp3") ||
                lower.endsWith(".aac") ||
                lower.endsWith(".wav") ||
                lower.endsWith(".ogg")
        val isImage = lower.endsWith(".jpg") ||
                lower.endsWith(".jpeg") ||
                lower.endsWith(".png") ||
                lower.endsWith(".webp") ||
                lower.endsWith(".gif")
        val isArchiveOrDoc = lower.endsWith(".rar") ||
                lower.endsWith(".zip") ||
                lower.endsWith(".7z") ||
                lower.endsWith(".tar") ||
                lower.endsWith(".gz") ||
                lower.endsWith(".pdf") ||
                lower.endsWith(".apk") ||
                lower.endsWith(".exe") ||
                lower.endsWith(".iso") ||
                lower.endsWith(".bin")

        val category = when {
            isAudio -> StorageCategory.AUDIO
            isArchiveOrDoc -> StorageCategory.DOWNLOAD
            isVideo -> StorageCategory.VIDEO
            isImage -> StorageCategory.IMAGE
            else -> StorageCategory.DOWNLOAD
        }

        val mimeType = customMimeType ?: when (category) {
            StorageCategory.AUDIO -> when {
                lower.endsWith(".mp3") -> "audio/mpeg"
                lower.endsWith(".wav") -> "audio/wav"
                lower.endsWith(".ogg") -> "audio/ogg"
                else -> "audio/mp4"
            }
            StorageCategory.VIDEO -> "video/mp4"
            StorageCategory.IMAGE -> "image/jpeg"
            StorageCategory.DOWNLOAD -> when {
                lower.endsWith(".pdf") -> "application/pdf"
                lower.endsWith(".zip") -> "application/zip"
                lower.endsWith(".rar") -> "application/vnd.rar"
                lower.endsWith(".7z") -> "application/x-7z-compressed"
                lower.endsWith(".apk") -> "application/vnd.android.package-archive"
                else -> "application/octet-stream"
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (category) {
                StorageCategory.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                StorageCategory.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                StorageCategory.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                StorageCategory.DOWNLOAD -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
        } else {
            when (category) {
                StorageCategory.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                StorageCategory.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                StorageCategory.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                StorageCategory.DOWNLOAD -> MediaStore.Files.getContentUri("external")
            }
        }

        val isGroupByPlatform = UserPreferencesRepository.isGroupByPlatformSync(context)
        val relativeSubDir = resolveRelativeSubDir(displayName, isVideo, platform, isGroupByPlatform)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (!sourceUrl.isNullOrBlank()) {
                put(COLUMN_DESCRIPTION, "suzu_url:$sourceUrl")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeSubDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                val legacyPublicDir = when (category) {
                    StorageCategory.AUDIO -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                    StorageCategory.VIDEO -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                    StorageCategory.IMAGE -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                    StorageCategory.DOWNLOAD -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                }
                val subDirName = if (isGroupByPlatform && !platform.isNullOrBlank()) {
                    val sanitized = platform.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
                    if (sanitized.isNotBlank()) "SuzuDownloader/$sanitized" else "SuzuDownloader"
                } else {
                    "SuzuDownloader"
                }
                val suzuDir = File(legacyPublicDir, subDirName).apply {
                    if (!exists()) mkdirs()
                }
                val targetFile = File(suzuDir, displayName)
                put(MediaStore.MediaColumns.DATA, targetFile.absolutePath)
            }
        }

        val insertedUri = resolver.insert(collection, values) ?: return null

        try {
            resolver.openOutputStream(insertedUri)?.use { outputStream ->
                FileInputStream(tempFile).use { inputStream ->
                    inputStream.copyTo(outputStream)
                }
                outputStream.flush()
            } ?: throw IOException("Gagal membuka OutputStream untuk URI: $insertedUri")

            // Tandai IS_PENDING = 0 pada Android 10+ agar file resmi dipublikasikan
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(insertedUri, finalizeValues, null, null)
            }

            // Hapus file sementara di cache setelah sukses dipindahkan
            tempFile.delete()

            return insertedUri
        } catch (_: Exception) {
            // Bersihkan entri MediaStore jika terjadi kesalahan di tengah penulisan
            resolver.delete(insertedUri, null, null)
            return null
        }
    }

    /**
     * Menyimpan file hasil unduhan langsung ke folder kustom yang dipilih pengguna via SAF.
     * Mengembalikan URI dokumen SAF (content://.../document/...) jika sukses.
     */
    fun saveToCustomFolderSaf(
        tempFile: File,
        displayName: String,
        treeUriString: String,
        customMimeType: String? = null,
    ): Uri? {
        if (!tempFile.exists() || tempFile.length() == 0L) return null
        val resolver = context.contentResolver
        return try {
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val mimeType = customMimeType ?: DownloadFormatUtils.resolveMimeType(displayName)

            val newDocUri = DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                mimeType,
                displayName,
            ) ?: return null

            resolver.openOutputStream(newDocUri)?.use { outStream ->
                FileInputStream(tempFile).use { inStream ->
                    inStream.copyTo(outStream)
                }
                outStream.flush()
            } ?: throw IOException("Gagal membuka OutputStream untuk dokumen SAF: $newDocUri")

            tempFile.delete()
            newDocUri
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Titik simpan utama yang cerdas: Jika pengguna menentukan folder kustom via SAF,
     * file akan disimpan langsung ke folder tersebut. Jika gagal (misal SD card dicabut)
     * atau jika tidak ada folder kustom, otomatis dialihkan ke MediaStore standar.
     */
    fun saveDownloadedMedia(
        tempFile: File,
        displayName: String,
        isVideo: Boolean,
        customFolderUri: String? = null,
        customMimeType: String? = null,
        platform: String? = null,
        sourceUrl: String? = null,
    ): Uri? {
        if (!customFolderUri.isNullOrBlank()) {
            val safUri = saveToCustomFolderSaf(
                tempFile = tempFile,
                displayName = displayName,
                treeUriString = customFolderUri,
                customMimeType = customMimeType,
            )
            if (safUri != null) {
                if (!sourceUrl.isNullOrBlank()) {
                    recordSafDownloadHistory(
                        treeUriString = customFolderUri,
                        fileName = displayName,
                        sourceUrl = sourceUrl,
                        platform = platform ?: "Direct",
                    )
                }
                return safUri
            }
        }
        return saveToMediaStore(
            tempFile = tempFile,
            displayName = displayName,
            isVideo = isVideo,
            customMimeType = customMimeType,
            platform = platform,
            sourceUrl = sourceUrl,
        )
    }

    /**
     * Mengambil nama tampilan riil (actual DISPLAY_NAME) yang ditentukan oleh MediaStore atau SAF
     * setelah penyimpanan berhasil. Berguna untuk mendeteksi apakah sistem menambahkan suffix " (1)"
     * akibat konflik nama file di penyimpanan, sehingga Room Database tetap 100% sinkron dengan disk.
     */
    fun queryActualDisplayName(uri: Uri): String? {
        return try {
            val resolver = context.contentResolver
            if (DocumentsContract.isDocumentUri(context, uri)) {
                resolver.query(
                    uri,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        if (idx != -1) cursor.getString(idx) else null
                    } else null
                }
            } else {
                resolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                        if (idx != -1) cursor.getString(idx) else null
                    } else null
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
