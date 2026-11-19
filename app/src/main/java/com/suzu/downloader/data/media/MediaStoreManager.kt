package com.suzu.downloader.data.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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
     * atau telah dihapus manual oleh pengguna (misal lewat Google Foto / File Manager).
     */
    fun checkMediaExists(mediaUriString: String?): Boolean {
        if (mediaUriString.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(mediaUriString)
            if (uri.scheme.equals("file", ignoreCase = true)) {
                File(uri.path.orEmpty()).exists()
            } else {
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { cursor ->
                    cursor.moveToFirst()
                } ?: false
            }
        } catch (_: Exception) {
            false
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
