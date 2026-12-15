package com.suzu.downloader.data.media

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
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

sealed interface RenameResult {
    data class Success(val newFileName: String, val newMediaUri: String) : RenameResult
    data class RequiresPermission(val intentSender: IntentSender) : RenameResult
    data class Failed(val message: String? = null) : RenameResult
}

class MediaStoreManager(private val context: Context) {

    init {
        PersistentHistoryIndex.init(context)
    }

    companion object {
        const val COLUMN_DESCRIPTION = "description"

        fun supportsDescriptionColumn(
            isAudio: Boolean,
            isArchiveOrDoc: Boolean,
            isVideo: Boolean,
            isImage: Boolean,
        ): Boolean {
            // Hanya MediaStore.Video dan MediaStore.Images yang memiliki kolom "description";
            // MediaStore.Audio dan MediaStore.Downloads akan melempar IllegalArgumentException jika diisi.
            return !isAudio && !isArchiveOrDoc && (isVideo || isImage)
        }

        /**
         * Membersihkan nama file baru dari karakter ilegal dan mempertahankan ekstensi asli
         * agar format media tidak rusak saat pengguna me-rename berkas.
         */
        fun sanitizeRenamedFileName(rawInput: String, currentFileName: String): String? {
            val cleaned = rawInput
                .replace(Regex("[\\\\/:*?\"<>|\\u0000\\r\\n]"), "_")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trim('.')
            if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return null

            val dotIdx = currentFileName.lastIndexOf('.')
            val originalExt = if (dotIdx > 0 && dotIdx < currentFileName.lastIndex) {
                currentFileName.substring(dotIdx) // termasuk titik, mis. ".mp4"
            } else {
                ""
            }
            if (originalExt.isEmpty()) return cleaned

            val base = if (cleaned.endsWith(originalExt, ignoreCase = true)) {
                cleaned.dropLast(originalExt.length).trim().trim('.')
            } else {
                cleaned
            }
            if (base.isEmpty()) return null
            return "$base$originalExt"
        }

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
                    lower.endsWith(".ogg") ||
                    lower.endsWith(".opus") ||
                    lower.endsWith(".flac")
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
                    lower.endsWith(".bin") ||
                    lower.endsWith(".html") ||
                    lower.endsWith(".htm") ||
                    lower.endsWith(".xhtml")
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
     * Membaca DISPLAY_NAME aktual dari URI (MediaStore, SAF, atau file://) untuk mendeteksi
     * jika file telah di-rename secara eksternal melalui Galeri atau File Manager.
     */
    fun queryDisplayName(uri: Uri): String? {
        return try {
            when {
                uri.scheme.equals("file", ignoreCase = true) -> {
                    File(uri.path.orEmpty()).name.takeIf { it.isNotBlank() }
                }
                DocumentsContract.isDocumentUri(context, uri) -> {
                    context.contentResolver.query(
                        uri,
                        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            cursor.getString(0)?.takeIf { it.isNotBlank() }
                        } else null
                    }
                }
                else -> {
                    context.contentResolver.query(
                        uri,
                        arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            cursor.getString(0)?.takeIf { it.isNotBlank() }
                        } else null
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mengubah nama file fisik di penyimpanan perangkat (MediaStore, SAF, atau file langsung).
     * Pada Android 10/11+, jika file dimiliki UID instalasi sebelumnya, mengembalikan
     * RenameResult.RequiresPermission agar Activity meminta izin tulis sistem via MediaStore.
     */
    fun renamePhysicalMedia(
        mediaUriString: String?,
        currentFileName: String,
        newFullFileName: String,
    ): RenameResult {
        val uri = findMediaStoreUri(mediaUriString, currentFileName)
            ?: return RenameResult.Failed(AppStrings.get(R.string.err_storage_file_not_found, "File not found in storage"))

        // 1. Dokumen SAF
        if (DocumentsContract.isDocumentUri(context, uri)) {
            return try {
                val renamedUri = DocumentsContract.renameDocument(
                    context.contentResolver,
                    uri,
                    newFullFileName,
                ) ?: return RenameResult.Failed(AppStrings.get(R.string.err_storage_rename_saf_failed, "Failed to rename SAF document"))
                val actualName = queryDisplayName(renamedUri) ?: newFullFileName
                RenameResult.Success(actualName, renamedUri.toString())
            } catch (e: Exception) {
                RenameResult.Failed(e.message)
            }
        }

        // 2. URI MediaStore (content://)
        if (uri.authority == MediaStore.AUTHORITY || uri.scheme.equals("content", ignoreCase = true)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, newFullFileName)
                    }
                    val rows = context.contentResolver.update(uri, values, null, null)
                    if (rows > 0) {
                        val actualName = queryDisplayName(uri) ?: newFullFileName
                        return RenameResult.Success(actualName, uri.toString())
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val pendingIntent = MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
                        return RenameResult.RequiresPermission(pendingIntent.intentSender)
                    }
                } catch (e: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        return try {
                            val pendingIntent = MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
                            RenameResult.RequiresPermission(pendingIntent.intentSender)
                        } catch (ex: Exception) {
                            RenameResult.Failed(ex.message)
                        }
                    } else if (e is RecoverableSecurityException) {
                        return RenameResult.RequiresPermission(e.userAction.actionIntent.intentSender)
                    }
                    return RenameResult.Failed(e.message)
                } catch (e: Exception) {
                    return RenameResult.Failed(e.message)
                }
            } else {
                // Android 8-9 (Legacy): rename file fisik di jalur DATA lalu update MediaStore
                try {
                    var oldPath: String? = null
                    context.contentResolver.query(
                        uri,
                        arrayOf(MediaStore.MediaColumns.DATA),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            oldPath = cursor.getString(0)
                        }
                    }
                    if (!oldPath.isNullOrBlank()) {
                        val oldFile = File(oldPath!!)
                        if (oldFile.exists() && oldFile.parentFile != null) {
                            val targetFile = File(oldFile.parentFile, newFullFileName)
                            if (targetFile.exists() && targetFile.canonicalPath != oldFile.canonicalPath) {
                                return RenameResult.Failed("Nama file sudah digunakan")
                            }
                            if (oldFile.renameTo(targetFile)) {
                                val values = ContentValues().apply {
                                    put(MediaStore.MediaColumns.DISPLAY_NAME, targetFile.name)
                                    put(MediaStore.MediaColumns.DATA, targetFile.absolutePath)
                                }
                                try {
                                    context.contentResolver.update(uri, values, null, null)
                                } catch (_: Exception) {}
                                MediaScannerConnection.scanFile(
                                    context,
                                    arrayOf(oldFile.absolutePath, targetFile.absolutePath),
                                    null,
                                    null,
                                )
                                return RenameResult.Success(targetFile.name, uri.toString())
                            }
                        }
                    }
                } catch (e: Exception) {
                    return RenameResult.Failed(e.message)
                }
            }
        }

        // 3. File langsung (file://)
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return try {
                val oldFile = File(uri.path.orEmpty())
                if (!oldFile.exists() || oldFile.parentFile == null) {
                    return RenameResult.Failed(AppStrings.get(R.string.err_storage_file_not_found, "File not found in storage"))
                }
                val targetFile = File(oldFile.parentFile, newFullFileName)
                if (targetFile.exists() && targetFile.canonicalPath != oldFile.canonicalPath) {
                    return RenameResult.Failed("Nama file sudah digunakan")
                }
                if (oldFile.renameTo(targetFile)) {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(oldFile.absolutePath, targetFile.absolutePath),
                        null,
                        null,
                    )
                    RenameResult.Success(targetFile.name, Uri.fromFile(targetFile).toString())
                } else {
                    RenameResult.Failed(AppStrings.get(R.string.err_storage_rename_failed, "Failed to rename file"))
                }
            } catch (e: Exception) {
                RenameResult.Failed(e.message)
            }
        }

        return RenameResult.Failed(AppStrings.get(R.string.err_storage_rename_failed, "Failed to rename file"))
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
        return MediaRecoveryScanner.scanAndRestoreExistingDownloads(context)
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
        MediaRecoveryScanner.scanCustomFolderSaf(context, treeUriString, into, seenFileNames, safHistoryMap)
    }

    /**
     * Memperbarui suzu_history_auto.json di dalam folder SAF kustom tanpa menduplikasi file.
     */
    fun recordSafDownloadHistory(
        treeUriString: String,
        fileName: String,
        sourceUrl: String?,
        platform: String = "Direct",
    ) {
        SafHistoryHelper.recordSafDownloadHistory(context, treeUriString, fileName, sourceUrl, platform)
    }

    /**
     * Membaca suzu_history_auto.json dari folder SAF kustom untuk pemulihan riwayat link.
     */
    fun readSafHistoryIndex(treeUriString: String): Map<String, String> {
        return SafHistoryHelper.readSafHistoryIndex(context, treeUriString)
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
                    DeleteResult.Failed(AppStrings.get(R.string.err_storage_delete_saf_failed, "Failed to delete SAF document"))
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
            DeleteResult.Failed(AppStrings.get(R.string.err_storage_delete_failed, "File could not be deleted from storage"))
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
        return MediaStagingStorage.createStagingTempFile(context, fileName, taskId)
    }

    /**
     * Membersihkan file staging dan metadata checkpoint untuk file tertentu.
     */
    fun cleanupStagingFile(fileName: String, taskId: Long? = null) {
        MediaStagingStorage.cleanupStagingFile(context, fileName, taskId)
    }

    /**
     * Menghitung total ukuran berkas cache sementara / staging (dalam bytes).
     */
    fun getStagingCacheSizeBytes(): Long {
        return MediaStagingStorage.getStagingCacheSizeBytes(context)
    }

    /**
     * Membersihkan seluruh berkas sementara di folder staging.
     * Mengembalikan jumlah total bytes yang berhasil dibebaskan.
     */
    fun clearStagingCache(): Long {
        return MediaStagingStorage.clearStagingCache(context)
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
                lower.endsWith(".ogg") ||
                lower.endsWith(".opus") ||
                lower.endsWith(".flac")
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
                lower.endsWith(".bin") ||
                lower.endsWith(".html") ||
                lower.endsWith(".htm") ||
                lower.endsWith(".xhtml")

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
                lower.endsWith(".opus") -> "audio/opus"
                lower.endsWith(".flac") -> "audio/flac"
                else -> "audio/mp4"
            }
            StorageCategory.VIDEO -> "video/mp4"
            StorageCategory.IMAGE -> when {
                lower.endsWith(".png") -> "image/png"
                lower.endsWith(".webp") -> "image/webp"
                lower.endsWith(".gif") -> "image/gif"
                else -> "image/jpeg"
            }
            StorageCategory.DOWNLOAD -> when {
                lower.endsWith(".pdf") -> "application/pdf"
                lower.endsWith(".zip") -> "application/zip"
                lower.endsWith(".rar") -> "application/vnd.rar"
                lower.endsWith(".7z") -> "application/x-7z-compressed"
                lower.endsWith(".apk") -> "application/vnd.android.package-archive"
                lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".xhtml") -> "text/html"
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

        val supportsDescription = supportsDescriptionColumn(
            isAudio = isAudio,
            isArchiveOrDoc = isArchiveOrDoc,
            isVideo = isVideo,
            isImage = isImage,
        )

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (supportsDescription && !sourceUrl.isNullOrBlank()) {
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

        var insertedUri: Uri? = null
        try {
            insertedUri = try {
                resolver.insert(collection, values)
            } catch (e: IllegalArgumentException) {
                if (values.containsKey(COLUMN_DESCRIPTION)) {
                    values.remove(COLUMN_DESCRIPTION)
                    resolver.insert(collection, values)
                } else if (mimeType == "audio/opus") {
                    val fallbackName = if (displayName.contains('.')) {
                        "${displayName.substringBeforeLast('.')}.ogg"
                    } else {
                        "$displayName.ogg"
                    }
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME, fallbackName)
                    values.put(MediaStore.MediaColumns.MIME_TYPE, "audio/ogg")
                    resolver.insert(collection, values)
                } else {
                    throw e
                }
            } ?: return null

            resolver.openOutputStream(insertedUri)?.use { outputStream ->
                FileInputStream(tempFile).use { inputStream ->
                    inputStream.copyTo(outputStream)
                }
                outputStream.flush()
            } ?: throw IOException(AppStrings.get(R.string.err_storage_open_output_failed, "Failed to open OutputStream for URI: %s", insertedUri.toString()))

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
            // Bersihkan entri MediaStore jika terjadi kesalahan saat insert atau penulisan stream
            if (insertedUri != null) {
                try {
                    resolver.delete(insertedUri, null, null)
                } catch (_: Exception) {
                }
            }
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
            } ?: throw IOException(AppStrings.get(R.string.err_storage_open_output_failed, "Failed to open OutputStream for URI: %s", newDocUri.toString()))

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
