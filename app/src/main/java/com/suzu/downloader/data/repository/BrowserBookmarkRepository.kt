package com.suzu.downloader.data.repository

import android.content.Context
import android.util.Log
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.UUID

data class BrowserBookmark(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Penyimpanan persisten untuk Bookmark situs favorit In-App Browser (tanpa riwayat browsing)
 * di `filesDir/browser_bookmarks.json`.
 */
object BrowserBookmarkRepository {

    private const val TAG = "BrowserBookmarkRepo"
    internal const val BOOKMARKS_FILE_NAME = "browser_bookmarks.json"
    private const val MAX_BOOKMARKS = 200

    private var appContext: Context? = null
    private val _bookmarks = MutableStateFlow<List<BrowserBookmark>>(emptyList())
    val bookmarks: StateFlow<List<BrowserBookmark>> = _bookmarks.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            loadFromDisk()
        }
    }

    @Synchronized
    fun reloadFromDisk(context: Context? = null) {
        if (context != null) {
            appContext = context.applicationContext
        }
        loadFromDisk()
    }

    private fun getFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, BOOKMARKS_FILE_NAME)
    }

    internal fun normalizeUrlKey(url: String): String {
        return url.trim().trimEnd('/').lowercase()
    }

    internal fun serializeBookmarks(list: List<BrowserBookmark>): String {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("createdAt", item.createdAt)
                }
            )
        }
        return arr.toString(2)
    }

    internal fun parseBookmarks(rawJson: String): List<BrowserBookmark> {
        if (rawJson.isBlank()) return emptyList()
        val arr = JSONArray(rawJson)
        val seenKeys = HashSet<String>()
        val result = mutableListOf<BrowserBookmark>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val url = obj.optString("url", "").trim()
            if (!isBookmarkableUrl(url)) continue
            val key = normalizeUrlKey(url)
            if (!seenKeys.add(key)) continue
            val title = obj.optString("title", "").trim().ifBlank { extractFallbackTitle(url) }
            result.add(
                BrowserBookmark(
                    id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() },
                    title = title,
                    url = url,
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                )
            )
            if (result.size >= MAX_BOOKMARKS) break
        }
        return result
    }

    fun isBookmarkableUrl(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }

    fun extractFallbackTitle(url: String): String {
        return try {
            val host = java.net.URI(url.trim()).host?.removePrefix("www.")
            if (!host.isNullOrBlank()) host else url.trim()
        } catch (_: Exception) {
            url.trim()
        }
    }

    fun isBookmarked(url: String?): Boolean {
        if (!isBookmarkableUrl(url)) return false
        val key = normalizeUrlKey(url!!)
        return _bookmarks.value.any { normalizeUrlKey(it.url) == key }
    }

    @Synchronized
    fun toggleBookmark(title: String?, url: String): Boolean {
        if (!isBookmarkableUrl(url)) return false
        val key = normalizeUrlKey(url)
        val current = _bookmarks.value
        val existing = current.firstOrNull { normalizeUrlKey(it.url) == key }
        return if (existing != null) {
            _bookmarks.value = current.filterNot { it.id == existing.id }
            if (_bookmarks.value.isEmpty()) {
                appContext?.let { UserPreferencesRepository.setBrowserBookmarksExplicitlyClearedSync(it, true) }
            }
            saveToDisk()
            false
        } else {
            val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() } ?: extractFallbackTitle(url)
            val newItem = BrowserBookmark(
                title = cleanTitle,
                url = url.trim(),
            )
            _bookmarks.value = (listOf(newItem) + current).take(MAX_BOOKMARKS)
            appContext?.let { UserPreferencesRepository.setBrowserBookmarksExplicitlyClearedSync(it, false) }
            saveToDisk()
            true
        }
    }

    @Synchronized
    fun removeBookmark(id: String) {
        val updated = _bookmarks.value.filterNot { it.id == id }
        if (updated.size != _bookmarks.value.size) {
            _bookmarks.value = updated
            if (updated.isEmpty()) {
                appContext?.let { UserPreferencesRepository.setBrowserBookmarksExplicitlyClearedSync(it, true) }
            }
            saveToDisk()
        }
    }

    @Synchronized
    fun renameBookmark(id: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isBlank()) return
        val updated = _bookmarks.value.map { item ->
            if (item.id == id) item.copy(title = clean) else item
        }
        _bookmarks.value = updated
        saveToDisk()
    }

    @Synchronized
    fun replaceAllForImport(imported: List<BrowserBookmark>, mergeExisting: Boolean = true): Int {
        val combined = if (mergeExisting) {
            val existingKeys = _bookmarks.value.map { normalizeUrlKey(it.url) }.toMutableSet()
            val added = imported.filter { isBookmarkableUrl(it.url) && existingKeys.add(normalizeUrlKey(it.url)) }
            (_bookmarks.value + added).take(MAX_BOOKMARKS)
        } else {
            imported.filter { isBookmarkableUrl(it.url) }.take(MAX_BOOKMARKS)
        }
        val delta = if (mergeExisting) (combined.size - _bookmarks.value.size).coerceAtLeast(0) else combined.size
        _bookmarks.value = combined
        if (combined.isNotEmpty()) {
            appContext?.let { UserPreferencesRepository.setBrowserBookmarksExplicitlyClearedSync(it, false) }
        }
        saveToDisk()
        return delta
    }

    @Synchronized
    fun clearAll() {
        _bookmarks.value = emptyList()
        appContext?.let { UserPreferencesRepository.setBrowserBookmarksExplicitlyClearedSync(it, true) }
        saveToDisk()
    }

    @Synchronized
    private fun loadFromDisk() {
        val file = getFile() ?: return
        if (!file.exists() || file.length() <= 0L) {
            _bookmarks.value = emptyList()
            return
        }
        try {
            val raw = file.readText(Charsets.UTF_8)
            _bookmarks.value = parseBookmarks(raw)
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat bookmark browser: ${e.message}")
        }
    }

    @Synchronized
    private fun saveToDisk() {
        val file = getFile() ?: return
        try {
            val tempFile = File(file.parentFile, "$BOOKMARKS_FILE_NAME.tmp")
            FileOutputStream(tempFile).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(serializeBookmarks(_bookmarks.value))
                    writer.flush()
                }
            }
            if (file.exists()) file.delete()
            if (!tempFile.renameTo(file)) {
                tempFile.copyTo(file, overwrite = true)
                tempFile.delete()
            }
            val ctx = appContext
            if (ctx != null && _bookmarks.value.isNotEmpty()) {
                com.suzu.downloader.data.backup.BrowserBookmarkBackupManager.scheduleAutoBackup(ctx)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menyimpan bookmark browser: ${e.message}")
        }
    }

    /** Khusus untuk unit test: mereset state in-memory tanpa menyentuh file disk. */
    @Synchronized
    internal fun resetForTest() {
        appContext = null
        _bookmarks.value = emptyList()
    }
}
