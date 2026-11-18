package com.suzu.downloader.data.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

class MediaStoreManager(private val context: Context) {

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
        val mimeType = customMimeType ?: if (isVideo) "video/mp4" else "image/jpeg"

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
        } else {
            if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
        }

        val relativeSubDir = if (isVideo) "Movies/SuzuDownloader" else "Pictures/SuzuDownloader"

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeSubDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                val legacyPublicDir = if (isVideo) {
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                } else {
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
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
        } catch (e: Exception) {
            // Bersihkan entri MediaStore jika terjadi kesalahan di tengah penulisan
            resolver.delete(insertedUri, null, null)
            return null
        }
    }
}
