package com.suzu.downloader.data.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.suzu.downloader.R
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.BrowserBookmark
import com.suzu.downloader.data.repository.BrowserBookmarkRepository
import com.suzu.downloader.ui.util.AppStrings
import com.suzu.downloader.util.StoragePermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Pengelola Auto-Backup Snapshot, Ekspor & Impor Bookmark In-App Browser.
 *
 * Fitur:
 * - Auto-backup ter-debounce (800ms) ke `Download/SuzuDownloader/suzu_browser_bookmarks_auto.json`
 *   (+ folder SAF kustom jika aktif), dengan proteksi agar tidak pernah menimpa snapshot jika kosong.
 * - Ekspor ke **JSON** (format Suzu) atau **HTML Netscape Bookmark** (kompatibel Chrome/Brave/Firefox).
 * - Impor otomatis mengenali Suzu JSON, Full Backup v2 (`browserBookmarks`), JSON array mentah,
 *   HTML Netscape Bookmark, maupun daftar URL teks biasa (`.txt`).
 */
object BrowserBookmarkBackupManager {

    const val BACKUP_FORMAT_ID = "suzu_browser_bookmarks_backup"
    const val BACKUP_VERSION = 1
    const val AUTO_BACKUP_FILE_NAME = "suzu_browser_bookmarks_auto.json"
    private const val AUTO_BACKUP_RELATIVE_SUBDIR = "Download/SuzuDownloader"
    private const val TAG = "BrowserBookmarkBackup"

    private val autoBackupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val autoRestoreMutex = Mutex()
    @Volatile
    private var pendingAutoBackupJob: Job? = null
    @Volatile
    private var ownedAutoBackupMediaUri: Uri? = null

    data class AutoBackupSnapshot(
        val bookmarks: List<BrowserBookmark>,
        val exportedAtMs: Long,
        val locationLabel: String,
    )

    fun buildSuggestedFileName(extension: String = "json"): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "suzu_browser_bookmarks_${stamp}.${extension.trimStart('.')}"
    }

    fun buildBackupJson(
        bookmarks: List<BrowserBookmark>,
        exportedAt: Long = System.currentTimeMillis(),
    ): JSONObject {
        val arr = JSONArray()
        bookmarks.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("createdAt", item.createdAt)
                }
            )
        }
        return JSONObject().apply {
            put("format", BACKUP_FORMAT_ID)
            put("version", BACKUP_VERSION)
            put("exportedAt", exportedAt)
            put("bookmarks", arr)
        }
    }

    /**
     * Menghasilkan berkas standar Netscape Bookmark HTML (`<!DOCTYPE NETSCAPE-Bookmark-file-1>`)
     * yang dapat diimpor langsung oleh Chrome, Brave, Firefox, Edge, maupun Suzu Downloader.
     */
    fun buildHtmlBookmarks(bookmarks: List<BrowserBookmark>): String {
        val sb = StringBuilder()
        sb.appendLine("<!DOCTYPE NETSCAPE-Bookmark-file-1>")
        sb.appendLine("<!-- Exported by Suzu Downloader -->")
        sb.appendLine("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">")
        sb.appendLine("<TITLE>Suzu Downloader Bookmarks</TITLE>")
        sb.appendLine("<H1>Suzu Downloader Bookmarks</H1>")
        sb.appendLine("<DL><p>")
        for (item in bookmarks) {
            if (!BrowserBookmarkRepository.isBookmarkableUrl(item.url)) continue
            val addDateSec = (item.createdAt / 1000L).coerceAtLeast(0L)
            val safeHref = escapeHtmlAttr(item.url.trim())
            val safeTitle = escapeHtmlText(item.title.trim().ifBlank {
                BrowserBookmarkRepository.extractFallbackTitle(item.url)
            })
            sb.appendLine("    <DT><A HREF=\"$safeHref\" ADD_DATE=\"$addDateSec\">$safeTitle</A>")
        }
        sb.appendLine("</DL><p>")
        return sb.toString()
    }

    private fun escapeHtmlAttr(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun escapeHtmlText(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    /**
     * Mendeteksi otomatis dan mengurai konten impor dari:
     * 1. JSON Suzu Bookmark (`bookmarks`), Full Backup v2 (`browserBookmarks`), atau JSON array mentah.
     * 2. Netscape Bookmark HTML (`<a href="...">Title</a>`).
     * 3. Plain-text URL list (1 URL per baris atau `Judul | https://...`).
     */
    fun parseImportContent(rawContent: String): List<BrowserBookmark> {
        val trimmed = rawContent.removePrefix("\uFEFF").trim()
        if (trimmed.isBlank()) return emptyList()

        // 1. JSON object atau array
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val parsedJson = parseJsonBookmarks(trimmed)
            if (parsedJson.isNotEmpty()) return parsedJson
        }

        // 2. HTML Netscape Bookmarks
        if (trimmed.contains("<a ", ignoreCase = true) ||
            trimmed.contains("NETSCAPE-Bookmark-file", ignoreCase = true)
        ) {
            val parsedHtml = parseHtmlBookmarks(trimmed)
            if (parsedHtml.isNotEmpty()) return parsedHtml
        }

        // 3. Plain-text URL lines
        return parsePlainTextBookmarks(trimmed)
    }

    internal fun parseJsonBookmarks(rawJson: String): List<BrowserBookmark> {
        return try {
            val trimmed = rawJson.trim()
            val array: JSONArray = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("bookmarks")
                        ?: root.optJSONArray("browserBookmarks")
                        ?: return emptyList()
                }
                else -> return emptyList()
            }
            BrowserBookmarkRepository.parseBookmarks(array.toString())
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parseHtmlBookmarks(rawHtml: String): List<BrowserBookmark> {
        return try {
            val doc = Jsoup.parse(rawHtml)
            val seen = HashSet<String>()
            val result = mutableListOf<BrowserBookmark>()
            for (anchor in doc.select("a[href]")) {
                val url = anchor.attr("href").trim()
                if (!BrowserBookmarkRepository.isBookmarkableUrl(url)) continue
                val key = BrowserBookmarkRepository.normalizeUrlKey(url)
                if (!seen.add(key)) continue
                val title = anchor.text().trim().ifBlank {
                    BrowserBookmarkRepository.extractFallbackTitle(url)
                }
                val addDateSec = anchor.attr("add_date").trim().toLongOrNull()
                val createdAt = if (addDateSec != null && addDateSec > 0L) {
                    if (addDateSec < 10_000_000_000L) addDateSec * 1000L else addDateSec
                } else {
                    System.currentTimeMillis()
                }
                result.add(
                    BrowserBookmark(
                        id = UUID.randomUUID().toString(),
                        title = title,
                        url = url,
                        createdAt = createdAt,
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parsePlainTextBookmarks(rawText: String): List<BrowserBookmark> {
        val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
        val seen = HashSet<String>()
        val result = mutableListOf<BrowserBookmark>()
        for (line in rawText.lines()) {
            val cleanLine = line.trim()
            if (cleanLine.isBlank() || cleanLine.startsWith("#")) continue
            val match = urlRegex.find(cleanLine) ?: continue
            val url = match.value.trimEnd('.', ',', ';', ')')
            if (!BrowserBookmarkRepository.isBookmarkableUrl(url)) continue
            val key = BrowserBookmarkRepository.normalizeUrlKey(url)
            if (!seen.add(key)) continue
            val prefixTitle = cleanLine.substring(0, match.range.first)
                .trim()
                .trimEnd('|', '-', '–', '—', ':')
                .trim()
            val title = prefixTitle.ifBlank { BrowserBookmarkRepository.extractFallbackTitle(url) }
            result.add(
                BrowserBookmark(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    url = url,
                )
            )
        }
        return result
    }

    suspend fun exportToUri(
        context: Context,
        destinationUri: Uri,
        asHtml: Boolean,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            BrowserBookmarkRepository.init(context)
            val bookmarks = BrowserBookmarkRepository.bookmarks.value
            if (bookmarks.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException(
                        AppStrings.get(R.string.browser_bookmark_export_empty, "No bookmarks to export")
                    )
                )
            }
            val content = if (asHtml) {
                buildHtmlBookmarks(bookmarks)
            } else {
                buildBackupJson(bookmarks).toString(2)
            }
            context.contentResolver.openOutputStream(destinationUri, "wt")?.use { out ->
                OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                    writer.write(content)
                    writer.flush()
                }
            } ?: throw Exception(
                AppStrings.get(R.string.err_backup_open_output, "Failed to open OutputStream for %s", destinationUri.toString())
            )
            Result.success(bookmarks.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun readImportUri(
        context: Context,
        sourceUri: Uri,
    ): Result<List<BrowserBookmark>> = withContext(Dispatchers.IO) {
        try {
            val raw = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
            }.orEmpty()
            val parsed = parseImportContent(raw)
            if (parsed.isEmpty()) {
                Result.failure(
                    IllegalArgumentException(
                        AppStrings.get(R.string.browser_bookmark_import_empty, "No valid bookmarks found in this file.")
                    )
                )
            } else {
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun selectLatestAutoBackupCandidate(
        candidates: List<Pair<String, String>>,
    ): AutoBackupSnapshot? {
        var best: AutoBackupSnapshot? = null
        for ((location, raw) in candidates) {
            val trimmed = raw.removePrefix("\uFEFF").trim()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) continue
            try {
                val bookmarks = parseJsonBookmarks(trimmed)
                if (bookmarks.isEmpty()) continue
                val exportedAt = if (trimmed.startsWith("{")) {
                    JSONObject(trimmed).optLong("exportedAt", 0L)
                } else {
                    0L
                }
                if (best == null || exportedAt >= best.exportedAtMs) {
                    best = AutoBackupSnapshot(
                        bookmarks = bookmarks,
                        exportedAtMs = exportedAt,
                        locationLabel = location,
                    )
                }
            } catch (_: Exception) {
            }
        }
        return best
    }

    fun scheduleAutoBackup(context: Context) {
        val appContext = context.applicationContext ?: return
        if (!UserPreferencesRepository.isBrowserBookmarkAutoBackupEnabledSync(appContext)) return
        pendingAutoBackupJob?.cancel()
        pendingAutoBackupJob = autoBackupScope.launch {
            delay(400L)
            writeAutoBackupSnapshotNow(appContext)
        }
    }

    suspend fun writeAutoBackupSnapshotNow(context: Context): Result<AutoBackupSnapshot> = withContext(Dispatchers.IO) {
        try {
            val appContext = context.applicationContext
            BrowserBookmarkRepository.init(appContext)
            val bookmarks = BrowserBookmarkRepository.bookmarks.value
            if (bookmarks.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException(
                        AppStrings.get(R.string.browser_bookmark_export_empty, "No bookmarks to export")
                    )
                )
            }
            val exportedAt = System.currentTimeMillis()
            val jsonText = buildBackupJson(bookmarks, exportedAt).toString(2)

            var writtenLocation: String? = null
            val customSafTree = UserPreferencesRepository.getCustomDownloadFolderUriSync(appContext)
            if (!customSafTree.isNullOrBlank()) {
                if (writeAutoBackupToSaf(appContext, customSafTree, jsonText)) {
                    writtenLocation = "SAF/$AUTO_BACKUP_FILE_NAME"
                }
            }
            val publicWritten = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && StoragePermissionHelper.hasAllFilesAccess()) {
                writeAutoBackupToLegacyPublic(jsonText) || writeAutoBackupToMediaStoreDownloads(appContext, jsonText)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeAutoBackupToMediaStoreDownloads(appContext, jsonText)
            } else {
                writeAutoBackupToLegacyPublic(jsonText)
            }
            if (publicWritten && writtenLocation == null) {
                writtenLocation = "$AUTO_BACKUP_RELATIVE_SUBDIR/$AUTO_BACKUP_FILE_NAME"
            }

            val finalLocation = writtenLocation
                ?: return@withContext Result.failure(
                    Exception(AppStrings.get(R.string.browser_bookmark_auto_backup_failed, "Failed to write bookmark backup snapshot"))
                )

            UserPreferencesRepository.saveBrowserBookmarkAutoBackupTsSync(appContext, exportedAt)
            Result.success(
                AutoBackupSnapshot(
                    bookmarks = bookmarks,
                    exportedAtMs = exportedAt,
                    locationLabel = finalLocation,
                )
            )
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis auto-backup bookmark: ${e.message}")
            Result.failure(e)
        }
    }

    internal fun matchesAutoBackupFileName(fileName: String): Boolean {
        val clean = fileName.trim()
        return clean.startsWith("suzu_browser_bookmarks_auto", ignoreCase = true) &&
            clean.endsWith(".json", ignoreCase = true)
    }

    internal fun shouldAutoRestoreOnStartup(
        alreadyAttempted: Boolean,
        explicitlyCleared: Boolean,
        localBookmarksEmpty: Boolean,
        lastAutoBackupTs: Long,
    ): Boolean {
        if (alreadyAttempted) return false
        if (explicitlyCleared) return false
        if (!localBookmarksEmpty) return false
        if (lastAutoBackupTs > 0L) return false
        return true
    }

    /**
     * Memulihkan otomatis situs yang di-pin (bookmark browser) dari snapshot auto-backup
     * pada instalasi bersih ketika daftar bookmark masih kosong & belum pernah dihapus sengaja.
     * Aman dipanggil ulang setelah pengguna memberi izin storage / All Files Access / folder SAF.
     */
    suspend fun autoRestoreOnFreshInstallIfEnabled(context: Context): Int = withContext(Dispatchers.IO) {
        autoRestoreMutex.withLock {
            val appContext = context.applicationContext
            BrowserBookmarkRepository.init(appContext)
            val shouldRun = shouldAutoRestoreOnStartup(
                alreadyAttempted = UserPreferencesRepository.isBrowserBookmarkAutoRestoreDoneSync(appContext),
                explicitlyCleared = UserPreferencesRepository.isBrowserBookmarksExplicitlyClearedSync(appContext),
                localBookmarksEmpty = BrowserBookmarkRepository.bookmarks.value.isEmpty(),
                lastAutoBackupTs = UserPreferencesRepository.getBrowserBookmarkAutoBackupTsSync(appContext),
            )
            if (!shouldRun) return@withLock 0

            val snap = findLatestAutoBackupSnapshot(appContext) ?: return@withLock 0
            if (snap.bookmarks.isEmpty()) return@withLock 0

            val added = BrowserBookmarkRepository.replaceAllForImport(
                imported = snap.bookmarks,
                mergeExisting = true,
            )
            if (added > 0) {
                UserPreferencesRepository.markBrowserBookmarkAutoRestoreDoneSync(appContext, true)
                Log.i(TAG, "Auto-restore bookmark browser berhasil: $added situs")
            }
            added
        }
    }

    suspend fun findLatestAutoBackupSnapshot(context: Context): AutoBackupSnapshot? = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val candidates = mutableListOf<Pair<String, String>>()

        val customSafTree = UserPreferencesRepository.getCustomDownloadFolderUriSync(appContext)
        if (!customSafTree.isNullOrBlank()) {
            readAutoBackupFromSaf(appContext, customSafTree)?.let { raw ->
                candidates.add("SAF/$AUTO_BACKUP_FILE_NAME" to raw)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            readAutoBackupsFromMediaStoreDownloads(appContext).forEach { raw ->
                candidates.add("$AUTO_BACKUP_RELATIVE_SUBDIR/$AUTO_BACKUP_FILE_NAME" to raw)
            }
        }
        readAutoBackupsFromLegacyPublic().forEach { (fileName, raw) ->
            candidates.add("$AUTO_BACKUP_RELATIVE_SUBDIR/$fileName" to raw)
        }

        selectLatestAutoBackupCandidate(candidates)
    }

    private fun writeAutoBackupToSaf(context: Context, treeUriString: String, jsonText: String): Boolean {
        return try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var existingFileUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        if (cursor.getString(nameCol).equals(AUTO_BACKUP_FILE_NAME, ignoreCase = true)) {
                            existingFileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idCol))
                            break
                        }
                    }
                }
            }

            val targetUri = existingFileUri ?: run {
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                DocumentsContract.createDocument(resolver, parentDocUri, "application/json", AUTO_BACKUP_FILE_NAME)
            } ?: return false

            resolver.openOutputStream(targetUri, "wt")?.use { out ->
                OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                    writer.write(jsonText)
                    writer.flush()
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis auto-backup bookmark ke SAF: ${e.message}")
            false
        }
    }

    private fun readAutoBackupFromSaf(context: Context, treeUriString: String): String? {
        return try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var targetUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        if (cursor.getString(nameCol).equals(AUTO_BACKUP_FILE_NAME, ignoreCase = true)) {
                            targetUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idCol))
                            break
                        }
                    }
                }
            }

            targetUri?.let { uri ->
                resolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeAutoBackupToMediaStoreDownloads(context: Context, jsonText: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

            var targetUri = ownedAutoBackupMediaUri
            if (targetUri == null) {
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
                val args = arrayOf("%$AUTO_BACKUP_RELATIVE_SUBDIR%", "suzu_browser_bookmarks_auto%.json")
                resolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID),
                    selection,
                    args,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                        if (idCol != -1) {
                            targetUri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                        }
                    }
                }
            }

            if (targetUri != null) {
                try {
                    resolver.openOutputStream(targetUri!!, "wt")?.use { out ->
                        OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                            writer.write(jsonText)
                            writer.flush()
                        }
                    }
                    ownedAutoBackupMediaUri = targetUri
                    return true
                } catch (_: Exception) {
                    ownedAutoBackupMediaUri = null
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, AUTO_BACKUP_FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, AUTO_BACKUP_RELATIVE_SUBDIR)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val insertedUri = resolver.insert(collection, values) ?: return false
            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                        writer.write(jsonText)
                        writer.flush()
                    }
                }
                resolver.update(
                    insertedUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
                ownedAutoBackupMediaUri = insertedUri
                true
            } catch (_: Exception) {
                runCatching { resolver.delete(insertedUri, null, null) }
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis auto-backup bookmark ke MediaStore.Downloads: ${e.message}")
            false
        }
    }

    private fun readAutoBackupsFromMediaStoreDownloads(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val results = mutableListOf<String>()
        try {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$AUTO_BACKUP_RELATIVE_SUBDIR%", "suzu_browser_bookmarks_auto%.json")
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                selection,
                args,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                while (cursor.moveToNext()) {
                    if (idCol == -1) continue
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                    try {
                        resolver.openInputStream(uri)?.use { input ->
                            val text = input.bufferedReader(Charsets.UTF_8).readText()
                            if (text.isNotBlank()) {
                                results.add(text)
                                if (ownedAutoBackupMediaUri == null) {
                                    ownedAutoBackupMediaUri = uri
                                }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
        return results
    }

    @Suppress("DEPRECATION")
    private fun writeAutoBackupToLegacyPublic(jsonText: String): Boolean {
        return try {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, "SuzuDownloader")
            if (!targetDir.exists()) targetDir.mkdirs()
            val targetFile = File(targetDir, AUTO_BACKUP_FILE_NAME)
            val tmpFile = File(targetDir, "$AUTO_BACKUP_FILE_NAME.tmp")
            tmpFile.writeText(jsonText, Charsets.UTF_8)
            if (targetFile.exists()) targetFile.delete()
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun readAutoBackupsFromLegacyPublic(): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        try {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, "SuzuDownloader")
            if (!targetDir.exists() || !targetDir.isDirectory) return emptyList()
            val files = targetDir.listFiles() ?: arrayOf(File(targetDir, AUTO_BACKUP_FILE_NAME))
            for (file in files) {
                if (!file.isFile || !matchesAutoBackupFileName(file.name)) continue
                try {
                    if (file.canRead() && file.length() > 0L) {
                        val content = file.readText(Charsets.UTF_8)
                        if (content.isNotBlank()) {
                            results.add(file.name to content)
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        return results
    }
}
