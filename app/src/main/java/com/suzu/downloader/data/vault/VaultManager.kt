package com.suzu.downloader.data.vault

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.DownloadHistoryItem
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object VaultManager {
    private const val VAULT_DIR = "vault"
    private const val THUMBS_DIR = ".thumbs"

    /**
     * Mengembalikan direktori penyimpanan internal brankas rahasia.
     * Dilindungi UID Linux aplikasi dan dilengkapi file .nomedia agar
     * tidak pernah dipindai oleh MediaStore atau galeri publik Android.
     */
    fun getVaultDir(context: Context): File {
        val dir = File(context.filesDir, VAULT_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val noMedia = File(dir, ".nomedia")
        if (!noMedia.exists()) {
            try {
                noMedia.createNewFile()
            } catch (_: Exception) {}
        }
        return dir
    }

    /**
     * Mengembalikan direktori thumbnail khusus brankas.
     * Mencegah thumbnail bocor ke cache publik sistem.
     */
    fun getVaultThumbsDir(context: Context): File {
        val dir = File(getVaultDir(context), THUMBS_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val noMedia = File(dir, ".nomedia")
        if (!noMedia.exists()) {
            try {
                noMedia.createNewFile()
            } catch (_: Exception) {}
        }
        return dir
    }

    /**
     * Memindahkan berkas sementara (staging file) ke direktori internal brankas.
     */
    fun saveToVault(context: Context, sourceFile: File, desiredName: String): File {
        val vaultDir = getVaultDir(context)
        var targetFile = File(vaultDir, desiredName)

        if (targetFile.exists()) {
            val nameWithoutExt = desiredName.substringBeforeLast('.')
            val ext = desiredName.substringAfterLast('.', "")
            val extWithDot = if (ext.isNotEmpty()) ".$ext" else ""
            var count = 1
            while (targetFile.exists()) {
                targetFile = File(vaultDir, "$nameWithoutExt ($count)$extWithDot")
                count++
            }
        }

        // Coba renameTo (instan jika mount sama) atau salin stream jika beda mount
        val renamed = sourceFile.renameTo(targetFile)
        if (!renamed) {
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            sourceFile.delete()
        }
        return targetFile
    }

    /**
     * Menyediakan Uri aman berbasis FileProvider untuk berkas brankas
     * saat dibuka di MediaViewer atau dishare keluar (mencegah FileUriExposedException).
     */
    fun getFileProviderUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /**
     * Ekspor berkas dari brankas internal kembali ke MediaStore publik perangkat.
     */
    fun exportToGallery(
        context: Context,
        item: DownloadHistoryItem,
        mediaStoreManager: MediaStoreManager,
    ): Uri? {
        val vaultFile = resolveVaultFile(context, item) ?: return null
        if (!vaultFile.exists()) return null

        val publicUri = mediaStoreManager.saveDownloadedMedia(
            tempFile = vaultFile,
            displayName = item.fileName,
            isVideo = item.isVideo,
            platform = item.platform.displayName,
        )

        if (publicUri != null) {
            // Hapus file fisik internal dari brankas setelah berhasil diekspor
            vaultFile.delete()
            deleteVaultThumbnail(context, item.fileName)
        }
        return publicUri
    }

    /**
     * Memindahkan berkas dari galeri publik ke brankas rahasia aplikasi.
     */
    fun moveToVault(
        context: Context,
        item: DownloadHistoryItem,
        mediaStoreManager: MediaStoreManager,
    ): File? {
        val uriStr = item.mediaUri ?: return null
        val uri = Uri.parse(uriStr)

        val vaultDir = getVaultDir(context)
        var targetFile = File(vaultDir, item.fileName)
        if (targetFile.exists()) {
            val nameWithoutExt = item.fileName.substringBeforeLast('.')
            val ext = item.fileName.substringAfterLast('.', "")
            val extWithDot = if (ext.isNotEmpty()) ".$ext" else ""
            var count = 1
            while (targetFile.exists()) {
                targetFile = File(vaultDir, "$nameWithoutExt ($count)$extWithDot")
                count++
            }
        }

        try {
            val inputStream = if (uri.scheme.equals("file", ignoreCase = true)) {
                FileInputStream(File(uri.path.orEmpty()))
            } else {
                context.contentResolver.openInputStream(uri)
            } ?: return null

            inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }

            // Hapus berkas publik dari MediaStore perangkat
            mediaStoreManager.deletePhysicalMedia(item.mediaUri, item.fileName)
            return targetFile
        } catch (_: Exception) {
            targetFile.delete()
            return null
        }
    }

    /**
     * Menghapus berkas fisik brankas secara permanen.
     */
    fun deleteVaultFile(context: Context, item: DownloadHistoryItem): Boolean {
        val file = resolveVaultFile(context, item) ?: return false
        val deleted = if (file.exists()) file.delete() else true
        deleteVaultThumbnail(context, item.fileName)
        return deleted
    }

    fun resolveVaultFile(context: Context, item: DownloadHistoryItem): File? {
        val uriStr = item.mediaUri
        if (!uriStr.isNullOrBlank()) {
            val uri = Uri.parse(uriStr)
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val f = File(uri.path.orEmpty())
                if (f.exists()) return f
            }
        }
        val fallback = File(getVaultDir(context), item.fileName)
        return if (fallback.exists()) fallback else null
    }

    private fun deleteVaultThumbnail(context: Context, fileName: String) {
        try {
            val thumbName = "${fileName.substringBeforeLast('.')}_thumb.jpg"
            val thumbFile = File(getVaultThumbsDir(context), thumbName)
            if (thumbFile.exists()) thumbFile.delete()
        } catch (_: Exception) {}
    }
}
