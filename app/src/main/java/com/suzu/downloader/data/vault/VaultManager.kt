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
     * Membersihkan nama berkas agar hanya berupa satu segmen file (tanpa path traversal `../` atau separator).
     */
    fun sanitizeVaultFileName(rawName: String): String? {
        val normalized = rawName.replace('\\', '/').trim()
        if (normalized.isEmpty() || normalized.contains('\u0000') || normalized.contains("..")) {
            return null
        }
        val singleSegment = normalized.substringAfterLast('/').trim()
        if (singleSegment.isEmpty() || singleSegment == "." || singleSegment == "..") {
            return null
        }
        return singleSegment
    }

    /**
     * Menyelesaikan file anak di dalam [vaultDir] dan memverifikasi canonical path
     * agar tidak pernah keluar dari direktori brankas.
     */
    fun resolveSafeVaultChild(vaultDir: File, rawName: String): File? {
        val safeName = sanitizeVaultFileName(rawName) ?: return null
        return try {
            val vaultCanonical = vaultDir.canonicalPath
            val candidate = File(vaultDir, safeName)
            val candidateCanonical = candidate.canonicalPath
            if (candidateCanonical.startsWith("$vaultCanonical${File.separator}")) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Memindahkan berkas sementara (staging file) ke direktori internal brankas.
     */
    fun saveToVault(context: Context, sourceFile: File, desiredName: String): File {
        val vaultDir = getVaultDir(context)
        val safeName = sanitizeVaultFileName(desiredName) ?: "vault_${System.currentTimeMillis()}"
        var targetFile = resolveSafeVaultChild(vaultDir, safeName) ?: File(vaultDir, "vault_${System.currentTimeMillis()}")

        if (targetFile.exists()) {
            val nameWithoutExt = safeName.substringBeforeLast('.')
            val ext = safeName.substringAfterLast('.', "")
            val extWithDot = if (ext.isNotEmpty()) ".$ext" else ""
            var count = 1
            while (targetFile.exists()) {
                val candidateName = "$nameWithoutExt ($count)$extWithDot"
                targetFile = resolveSafeVaultChild(vaultDir, candidateName)
                    ?: File(vaultDir, "vault_${System.currentTimeMillis()}_$count$extWithDot")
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
        val safeName = sanitizeVaultFileName(item.fileName) ?: "vault_${System.currentTimeMillis()}"
        var targetFile = resolveSafeVaultChild(vaultDir, safeName) ?: return null
        if (targetFile.exists()) {
            val nameWithoutExt = safeName.substringBeforeLast('.')
            val ext = safeName.substringAfterLast('.', "")
            val extWithDot = if (ext.isNotEmpty()) ".$ext" else ""
            var count = 1
            while (targetFile.exists()) {
                val candidateName = "$nameWithoutExt ($count)$extWithDot"
                targetFile = resolveSafeVaultChild(vaultDir, candidateName) ?: return null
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
     * Menyalin berkas lokal (foto/media dari `content://` atau `file://`) ke brankas rahasia
     * tanpa menghapus berkas asli pengguna di galeri/penyimpanan publik.
     */
    fun copyUriToVault(
        context: Context,
        sourceUri: Uri,
        desiredName: String,
    ): File? {
        val vaultDir = getVaultDir(context)
        val safeName = sanitizeVaultFileName(desiredName) ?: "vault_${System.currentTimeMillis()}.jpg"
        var targetFile = resolveSafeVaultChild(vaultDir, safeName) ?: return null
        if (targetFile.exists()) {
            val nameWithoutExt = safeName.substringBeforeLast('.')
            val ext = safeName.substringAfterLast('.', "")
            val extWithDot = if (ext.isNotEmpty()) ".$ext" else ""
            var count = 1
            while (targetFile.exists()) {
                val candidateName = "$nameWithoutExt ($count)$extWithDot"
                targetFile = resolveSafeVaultChild(vaultDir, candidateName) ?: return null
                count++
            }
        }
        return try {
            val inputStream = if (sourceUri.scheme.equals("file", ignoreCase = true)) {
                FileInputStream(File(sourceUri.path.orEmpty()))
            } else {
                context.contentResolver.openInputStream(sourceUri)
            } ?: return null

            inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            if (targetFile.exists() && targetFile.length() > 0L) targetFile else {
                targetFile.delete()
                null
            }
        } catch (_: Exception) {
            targetFile.delete()
            null
        }
    }

    /**
     * Mengubah nama berkas fisik di dalam brankas rahasia (beserta thumbnail internalnya jika ada).
     * Mengembalikan File baru jika berhasil, atau null jika gagal / bentrok nama.
     */
    fun renameVaultFile(context: Context, item: DownloadHistoryItem, newFullFileName: String): File? {
        val sourceFile = resolveVaultFile(context, item) ?: return null
        if (!sourceFile.exists()) return null

        val vaultDir = getVaultDir(context)
        val targetFile = resolveSafeVaultChild(vaultDir, newFullFileName) ?: return null
        val srcCanonical = runCatching { sourceFile.canonicalPath }.getOrNull() ?: return null
        val dstCanonical = runCatching { targetFile.canonicalPath }.getOrNull() ?: return null
        if (srcCanonical == dstCanonical) return sourceFile
        if (targetFile.exists()) return null

        val renamed = sourceFile.renameTo(targetFile)
        if (!renamed) return null

        // Ikut pindahkan thumbnail internal brankas jika ada
        try {
            val oldSafe = sanitizeVaultFileName(item.fileName)
            val newSafe = sanitizeVaultFileName(targetFile.name)
            if (oldSafe != null && newSafe != null) {
                val thumbsDir = getVaultThumbsDir(context)
                val oldThumb = resolveSafeVaultChild(thumbsDir, "${oldSafe.substringBeforeLast('.')}_thumb.jpg")
                val newThumb = resolveSafeVaultChild(thumbsDir, "${newSafe.substringBeforeLast('.')}_thumb.jpg")
                if (oldThumb != null && newThumb != null && oldThumb.exists() && !newThumb.exists()) {
                    oldThumb.renameTo(newThumb)
                }
            }
        } catch (_: Exception) {}

        return targetFile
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
        val vaultDir = getVaultDir(context)
        val vaultCanonical = runCatching { vaultDir.canonicalPath }.getOrNull() ?: return null
        val uriStr = item.mediaUri
        if (!uriStr.isNullOrBlank()) {
            val uri = Uri.parse(uriStr)
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val f = File(uri.path.orEmpty())
                val fCanonical = runCatching { f.canonicalPath }.getOrNull()
                if (fCanonical != null && fCanonical.startsWith("$vaultCanonical${File.separator}") && f.exists()) {
                    return f
                }
            }
        }
        val fallback = resolveSafeVaultChild(vaultDir, item.fileName) ?: return null
        return if (fallback.exists()) fallback else null
    }

    private fun deleteVaultThumbnail(context: Context, fileName: String) {
        try {
            val safeName = sanitizeVaultFileName(fileName) ?: return
            val thumbName = "${safeName.substringBeforeLast('.')}_thumb.jpg"
            val thumbFile = resolveSafeVaultChild(getVaultThumbsDir(context), thumbName) ?: return
            if (thumbFile.exists()) thumbFile.delete()
        } catch (_: Exception) {}
    }
}
