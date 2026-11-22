package com.suzu.downloader.data.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.downloader.DownloadFormatUtils
import java.io.File
import java.io.FileInputStream
import java.io.IOException

class MediaStoreManager(private val context: Context) {

    companion object {
        fun resolveRelativeSubDir(displayName: String, isVideo: Boolean): String {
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
            return when {
                isAudio -> "Music/SuzuDownloader"
                isVideo -> "Movies/SuzuDownloader"
                isImage -> "Pictures/SuzuDownloader"
                else -> "Download/SuzuDownloader"
            }
        }
    }

    /**
     * Memeriksa apakah file fisik media masih eksis di memori perangkat
     * atau telah dihapus manual oleh pengguna (misal lewat Google Foto / File Manager / ZArchiver).
     */
    fun checkMediaExists(mediaUriString: String?): Boolean {
        if (mediaUriString.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(mediaUriString)
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val file = File(uri.path.orEmpty())
                file.exists() && file.length() > 0L
            } else {
                val existsInDb = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { cursor ->
                    cursor.moveToFirst()
                } ?: false
                if (!existsInDb) return false

                // Verifikasi keberadaan file fisik riil jika dihapus via aplikasi pihak ketiga (ZArchiver, dll)
                // Membuka InputStream akan melempar FileNotFoundException jika file fisik telah dihapus dari filesystem.
                try {
                    context.contentResolver.openInputStream(uri)?.use { true } ?: false
                } catch (_: Exception) {
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Memindai folder publik SuzuDownloader (Movies, Pictures, Download) untuk memulihkan
     * catatan unduhan lama secara otomatis jika aplikasi pernah di-uninstall lalu di-install kembali.
     */
    fun scanAndRestoreExistingDownloads(): List<DownloadHistoryEntity> {
        val restoredList = mutableListOf<DownloadHistoryEntity>()
        val seenFileNames = mutableSetOf<String>()

        // 1. Scan folder Video via MediaStore
        scanCollection(
            contentUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            isVideo = true,
            folderName = "Movies/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
        )

        // 2. Scan folder Gambar via MediaStore
        scanCollection(
            contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            folderName = "Pictures/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
        )

        // 3. Scan folder Audio via MediaStore
        scanCollection(
            contentUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            folderName = "Music/SuzuDownloader",
            into = restoredList,
            seenFileNames = seenFileNames,
        )

        // 4. Scan folder Download via MediaStore (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            scanCollection(
                contentUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                isVideo = false,
                folderName = "Download/SuzuDownloader",
                into = restoredList,
                seenFileNames = seenFileNames,
            )
        }

        // 5. Fallback Direct Filesystem Scan (folder fisik Movies, Pictures, Music, Download)
        scanDirectDirectories(into = restoredList, seenFileNames = seenFileNames)

        return restoredList
    }

    private fun scanCollection(
        contentUri: Uri,
        isVideo: Boolean,
        folderName: String,
        into: MutableList<DownloadHistoryEntity>,
        seenFileNames: MutableSet<String>,
    ) {
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.DATE_ADDED,
            )
        } else {
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.DATE_ADDED,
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

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: continue
                    val normalizedKey = displayName.lowercase().trim()
                    if (!seenFileNames.add(normalizedKey)) continue

                    val dateAdded = if (dateCol != -1) cursor.getLong(dateCol) * 1000L else System.currentTimeMillis()
                    val itemUri = ContentUris.withAppendedId(contentUri, mediaId)
                    val platform = resolvePlatformFromFileName(displayName)

                    val entity = DownloadHistoryEntity(
                        fileName = displayName,
                        platform = platform,
                        thumbnailUri = itemUri.toString(),
                        mediaUri = itemUri.toString(),
                        isVideo = isVideo,
                        timestamp = dateAdded,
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
            else -> "Direct"
        }
    }

    private fun scanDirectDirectories(
        into: MutableList<DownloadHistoryEntity>,
        seenFileNames: MutableSet<String>,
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

                val collection = when {
                    isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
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
                    )
                )
            }
        }
    }

    /**
     * Menghapus file fisik media dari penyimpanan perangkat (MediaStore / publik / SAF).
     * Melakukan penghapusan komprehensif pada URI MediaStore, berkas fisik langsung di folder SuzuDownloader,
     * serta dokumen SAF jika menggunakan folder kustom.
     */
    fun deletePhysicalMedia(mediaUriString: String?, fileName: String? = null): Boolean {
        var anyDeleted = false

        // 1. Tangani via mediaUriString jika tersedia
        if (!mediaUriString.isNullOrBlank()) {
            try {
                val uri = Uri.parse(mediaUriString)
                when {
                    uri.scheme.equals("file", ignoreCase = true) -> {
                        val file = File(uri.path.orEmpty())
                        if (file.exists() && file.delete()) {
                            anyDeleted = true
                        }
                    }
                    DocumentsContract.isDocumentUri(context, uri) -> {
                        if (DocumentsContract.deleteDocument(context.contentResolver, uri)) {
                            anyDeleted = true
                        }
                    }
                    else -> {
                        // MediaStore URI: coba ambil path fisik riil dari DATA column
                        try {
                            context.contentResolver.query(
                                uri,
                                arrayOf(MediaStore.MediaColumns.DATA),
                                null,
                                null,
                                null
                            )?.use { cursor ->
                                if (cursor.moveToFirst()) {
                                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                                    if (idx != -1) {
                                        val rawPath = cursor.getString(idx)
                                        if (!rawPath.isNullOrBlank()) {
                                            val f = File(rawPath)
                                            if (f.exists() && f.delete()) {
                                                anyDeleted = true
                                            }
                                        }
                                    }
                                }
                            }
                        } catch (_: Exception) {}

                        // Hapus entri record dari ContentResolver
                        val rows = context.contentResolver.delete(uri, null, null)
                        if (rows > 0) {
                            anyDeleted = true
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // 2. Tangani via fileName (bersihkan file fisik di direktori publik SuzuDownloader)
        val targetName = fileName ?: mediaUriString?.substringAfterLast('/')?.substringBefore('?')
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

            // Hapus setiap entri yang tersisa di MediaStore berdasarkan DISPLAY_NAME
            val collections = mutableListOf(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                collections.add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            }
            collections.add(MediaStore.Files.getContentUri("external"))

            for (collection in collections) {
                try {
                    context.contentResolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID),
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                        arrayOf(targetName),
                        null
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        val ids = mutableListOf<Long>()
                        while (cursor.moveToNext()) {
                            ids.add(cursor.getLong(idCol))
                        }
                        for (id in ids) {
                            val rowUri = ContentUris.withAppendedId(collection, id)
                            if (context.contentResolver.delete(rowUri, null, null) > 0) {
                                anyDeleted = true
                            }
                        }
                    }
                } catch (_: Exception) {}
            }

            // Bersihkan staging cache jika ada
            cleanupStagingFile(targetName)
        }

        // Jika file sudah tidak eksis sama sekali, operasi berhasil
        val stillExists = checkMediaExists(mediaUriString)
        return anyDeleted || !stillExists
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
     */
    fun createStagingTempFile(fileName: String): File {
        val baseCacheDir = context.externalCacheDir ?: context.cacheDir
        val stagingDir = File(baseCacheDir, "staging").apply {
            if (!exists()) mkdirs()
        }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(stagingDir, "suzu_${safeName}.tmp")
    }

    /**
     * Membersihkan file staging dan metadata checkpoint untuk file tertentu.
     */
    fun cleanupStagingFile(fileName: String) {
        try {
            val baseCacheDir = context.externalCacheDir ?: context.cacheDir
            val stagingDir = File(baseCacheDir, "staging")
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val target = File(stagingDir, "suzu_${safeName}.tmp")
            if (target.exists()) target.delete()
            val meta = File(stagingDir, "suzu_${safeName}.tmp.suzu_meta")
            if (meta.exists()) meta.delete()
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

        val category = when {
            isAudio -> StorageCategory.AUDIO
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

        val relativeSubDir = resolveRelativeSubDir(displayName, isVideo)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)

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
                val suzuDir = File(legacyPublicDir, "SuzuDownloader").apply {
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
    ): Uri? {
        if (!customFolderUri.isNullOrBlank()) {
            val safUri = saveToCustomFolderSaf(
                tempFile = tempFile,
                displayName = displayName,
                treeUriString = customFolderUri,
                customMimeType = customMimeType,
            )
            if (safUri != null) return safUri
        }
        return saveToMediaStore(
            tempFile = tempFile,
            displayName = displayName,
            isVideo = isVideo,
            customMimeType = customMimeType,
        )
    }
}
