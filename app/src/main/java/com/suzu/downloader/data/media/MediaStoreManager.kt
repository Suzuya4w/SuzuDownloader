package com.suzu.downloader.data.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import java.io.File
import java.io.FileInputStream
import java.io.IOException

class MediaStoreManager(private val context: Context) {

    companion object {
        fun resolveRelativeSubDir(displayName: String, isVideo: Boolean): String {
            val lower = displayName.lowercase()
            val isImage = lower.endsWith(".jpg") ||
                    lower.endsWith(".jpeg") ||
                    lower.endsWith(".png") ||
                    lower.endsWith(".webp") ||
                    lower.endsWith(".gif")
            return when {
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
                File(uri.path.orEmpty()).exists()
            } else {
                val existsInDb = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { cursor ->
                    cursor.moveToFirst()
                } ?: false
                if (!existsInDb) return false

                // Verifikasi keberadaan file fisik riil jika dihapus via aplikasi pihak ketiga (ZArchiver, dll)
                try {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        afd.length > 0
                    } ?: false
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

        // 1. Scan folder Video (Movies/SuzuDownloader)
        scanCollection(
            contentUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            },
            isVideo = true,
            folderName = "Movies/SuzuDownloader",
            into = restoredList,
        )

        // 2. Scan folder Gambar (Pictures/SuzuDownloader)
        scanCollection(
            contentUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            },
            isVideo = false,
            folderName = "Pictures/SuzuDownloader",
            into = restoredList,
        )

        // 3. Scan folder Download (Download/SuzuDownloader) pada Android 10+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            scanCollection(
                contentUri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                isVideo = false,
                folderName = "Download/SuzuDownloader",
                into = restoredList,
            )
        }

        return restoredList
    }

    private fun scanCollection(
        contentUri: Uri,
        isVideo: Boolean,
        folderName: String,
        into: MutableList<DownloadHistoryEntity>,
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
                    val dateAdded = if (dateCol != -1) cursor.getLong(dateCol) * 1000L else System.currentTimeMillis()
                    val itemUri = ContentUris.withAppendedId(contentUri, mediaId)

                    val platform = when {
                        displayName.contains("_FB_", ignoreCase = true) || displayName.contains("Facebook", ignoreCase = true) -> "Facebook"
                        displayName.contains("_TikTok_", ignoreCase = true) -> "TikTok"
                        displayName.contains("_Instagram_", ignoreCase = true) || displayName.contains("_IG_", ignoreCase = true) -> "Instagram"
                        displayName.contains("_X_", ignoreCase = true) || displayName.contains("Twitter", ignoreCase = true) -> "X"
                        else -> "Direct"
                    }

                    val entity = DownloadHistoryEntity(
                        fileName = displayName,
                        platform = platform,
                        thumbnailUri = if (!isVideo) itemUri.toString() else null,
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

    /**
     * Menghapus file fisik media dari penyimpanan perangkat (MediaStore / publik).
     */
    fun deletePhysicalMedia(mediaUriString: String?): Boolean {
        if (mediaUriString.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(mediaUriString)
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val file = File(uri.path.orEmpty())
                if (file.exists()) file.delete() else true
            } else {
                val deletedRows = context.contentResolver.delete(uri, null, null)
                deletedRows > 0
            }
        } catch (_: Exception) {
            false
        }
    }

    private enum class StorageCategory {
        VIDEO,
        IMAGE,
        DOWNLOAD,
    }

    /**
     * Membuat file sementara di direktori privat aplikasi (App Cache)
     * untuk tempat penulisan segmen chunks via RandomAccessFile.
     * Lokasi ini terisolasi dan bebas dari batasan Scoped Storage Android 10+.
     */
    fun createStagingTempFile(fileName: String): File {
        val baseCacheDir = context.externalCacheDir ?: context.cacheDir
        val stagingDir = File(baseCacheDir, "staging").apply {
            if (!exists()) mkdirs()
        }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File.createTempFile("suzu_${safeName}_", ".tmp", stagingDir)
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
        val isImage = lower.endsWith(".jpg") ||
                lower.endsWith(".jpeg") ||
                lower.endsWith(".png") ||
                lower.endsWith(".webp") ||
                lower.endsWith(".gif")

        val category = when {
            isVideo -> StorageCategory.VIDEO
            isImage -> StorageCategory.IMAGE
            else -> StorageCategory.DOWNLOAD
        }

        val mimeType = customMimeType ?: when (category) {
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
                StorageCategory.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                StorageCategory.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                StorageCategory.DOWNLOAD -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
        } else {
            when (category) {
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
}
