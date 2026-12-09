package com.suzu.downloader.data.repository

import android.content.Context
import android.util.Log
import com.suzu.downloader.sniffer.SniffedMediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter

/**
 * Repository persisten untuk mengelola antrian tonton (Watch Playlist) dari media yang dideteksi sniffer.
 * Menyimpan antrian ke stream_watch_queue.json di filesDir agar tidak hilang ketika in-app WebView ditutup.
 * Memungkinkan pemutaran multi-episode secara berurutan dengan auto-next di MediaViewerActivity.
 */
object StreamPlaylistRepository {

    private const val TAG = "StreamPlaylistRepo"
    private const val QUEUE_FILE_NAME = "stream_watch_queue.json"

    private var appContext: Context? = null
    private val _playlist = MutableStateFlow<List<SniffedMediaItem>>(emptyList())
    val playlist: StateFlow<List<SniffedMediaItem>> = _playlist.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            loadPersistedPlaylist()
        }
    }

    @Synchronized
    fun reloadFromDisk(context: Context? = null) {
        if (context != null) {
            appContext = context.applicationContext
        }
        loadPersistedPlaylist()
    }

    private fun getQueueFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, QUEUE_FILE_NAME)
    }

    @Synchronized
    private fun loadPersistedPlaylist() {
        val file = getQueueFile() ?: return
        if (!file.exists() || file.length() <= 0L) return
        try {
            val content = file.readText(Charsets.UTF_8)
            val jsonArray = JSONArray(content)
            val restored = mutableListOf<SniffedMediaItem>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.optJSONObject(i) ?: continue
                val url = obj.optString("url")
                if (url.isNullOrBlank()) continue

                val headersMap = mutableMapOf<String, String>()
                val hJsonStr = obj.optString("headersJson")
                if (!hJsonStr.isNullOrBlank() && hJsonStr != "{}") {
                    try {
                        val hObj = JSONObject(hJsonStr)
                        val keys = hObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            headersMap[k] = hObj.optString(k)
                        }
                    } catch (_: Exception) {
                    }
                }

                restored.add(
                    SniffedMediaItem(
                        id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                        url = url,
                        mimeType = obj.optString("mimeType").takeIf { it.isNotBlank() },
                        title = obj.optString("title", "Video Stream"),
                        pageUrl = obj.optString("pageUrl"),
                        headers = headersMap,
                        isHls = obj.optBoolean("isHls", false),
                        isDash = obj.optBoolean("isDash", false),
                        isVideo = obj.optBoolean("isVideo", true),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                        sizeBytes = if (obj.has("sizeBytes")) obj.optLong("sizeBytes") else null,
                        quality = obj.optString("quality").takeIf { it.isNotBlank() },
                        durationMs = if (obj.has("durationMs")) obj.optLong("durationMs") else null,
                        thumbnailUri = obj.optString("thumbnailUri").takeIf { it.isNotBlank() },
                        selectedVariantUrl = obj.optString("selectedVariantUrl").takeIf { it.isNotBlank() },
                        customGroup = obj.optString("customGroup").takeIf { it.isNotBlank() },
                    )
                )
            }
            _playlist.value = restored
        } catch (e: Exception) {
            Log.w(TAG, "Gagal membaca antrian persisten: ${e.message}")
        }
    }

    @Synchronized
    private fun savePersistedPlaylist() {
        val file = getQueueFile() ?: return
        try {
            val jsonArray = JSONArray()
            _playlist.value.forEach { item ->
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("url", item.url)
                    put("mimeType", item.mimeType ?: "")
                    put("title", item.title)
                    put("pageUrl", item.pageUrl)
                    put("headersJson", item.headersJson)
                    put("isHls", item.isHls)
                    put("isDash", item.isDash)
                    put("isVideo", item.isVideo)
                    put("timestamp", item.timestamp)
                    item.sizeBytes?.let { put("sizeBytes", it) }
                    item.quality?.let { put("quality", it) }
                    item.durationMs?.let { put("durationMs", it) }
                    item.thumbnailUri?.let { put("thumbnailUri", it) }
                    item.selectedVariantUrl?.let { put("selectedVariantUrl", it) }
                    item.customGroup?.takeIf { it.isNotBlank() }?.let { put("customGroup", it) }
                }
                jsonArray.put(obj)
            }

            val tmpFile = File(file.parentFile, "$QUEUE_FILE_NAME.tmp")
            FileOutputStream(tmpFile).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(jsonArray.toString(2))
                    writer.flush()
                }
            }
            if (tmpFile.exists()) {
                if (file.exists()) file.delete()
                tmpFile.renameTo(file)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menyimpan antrian persisten: ${e.message}")
        }
    }

    @Synchronized
    fun addItem(item: SniffedMediaItem): Boolean {
        val current = _playlist.value
        if (current.any { it.url == item.url || it.id == item.id }) {
            return false
        }
        _playlist.value = current + item.copy(isResolvingMetadata = false)
        savePersistedPlaylist()
        return true
    }

    @Synchronized
    fun updateItem(updated: SniffedMediaItem): Boolean {
        val current = _playlist.value
        val index = current.indexOfFirst { it.id == updated.id || it.url == updated.url }
        if (index < 0) return false
        val existing = current[index]
        val merged = existing.copy(
            mimeType = updated.mimeType ?: existing.mimeType,
            title = if (updated.title.isNotBlank()) updated.title else existing.title,
            headers = if (updated.headers.isNotEmpty()) updated.headers else existing.headers,
            isHls = updated.isHls,
            isDash = updated.isDash,
            isVideo = updated.isVideo,
            sizeBytes = updated.sizeBytes?.takeIf { it > 0L } ?: existing.sizeBytes,
            quality = updated.quality?.takeIf { it.isNotBlank() } ?: existing.quality,
            durationMs = updated.durationMs?.takeIf { it > 0L } ?: existing.durationMs,
            thumbnailUri = updated.thumbnailUri?.takeIf { it.isNotBlank() } ?: existing.thumbnailUri,
            hlsVariants = updated.hlsVariants.ifEmpty { existing.hlsVariants },
            selectedVariantUrl = updated.selectedVariantUrl ?: existing.selectedVariantUrl,
            customGroup = updated.customGroup?.trim()?.takeIf { it.isNotBlank() } ?: existing.customGroup,
            isResolvingMetadata = false,
        )
        if (merged == existing) return false
        val mutable = current.toMutableList()
        mutable[index] = merged
        _playlist.value = mutable
        savePersistedPlaylist()
        return true
    }

    @Synchronized
    fun addItems(items: List<SniffedMediaItem>): Int {
        val current = _playlist.value
        val existingUrls = current.map { it.effectiveMediaUrl }.toSet() + current.map { it.url }.toSet()
        val toAdd = items.map { it.copy(isResolvingMetadata = false) }
            .filter { it.effectiveMediaUrl !in existingUrls && it.url !in existingUrls }
            .distinctBy { it.effectiveMediaUrl }
        if (toAdd.isNotEmpty()) {
            _playlist.value = current + toAdd
            savePersistedPlaylist()
        }
        return toAdd.size
    }

    @Synchronized
    fun removeItem(itemId: String) {
        val current = _playlist.value
        val filtered = current.filter { it.id != itemId }
        if (filtered.size != current.size) {
            _playlist.value = filtered
            savePersistedPlaylist()
        }
    }

    @Synchronized
    fun removeItems(itemIds: Set<String>): Int {
        if (itemIds.isEmpty()) return 0
        val current = _playlist.value
        val filtered = current.filterNot { it.id in itemIds }
        val removed = current.size - filtered.size
        if (removed > 0) {
            _playlist.value = filtered
            savePersistedPlaylist()
        }
        return removed
    }

    @Synchronized
    fun updateCustomGroups(updatesById: Map<String, String?>) {
        if (updatesById.isEmpty()) return
        val current = _playlist.value
        var changed = false
        val updated = current.map { item ->
            if (updatesById.containsKey(item.id)) {
                val nextGroup = updatesById[item.id]?.trim()?.takeIf { it.isNotBlank() }
                if (item.customGroup != nextGroup) {
                    changed = true
                    item.copy(customGroup = nextGroup)
                } else {
                    item
                }
            } else {
                item
            }
        }
        if (changed) {
            _playlist.value = updated
            savePersistedPlaylist()
        }
    }

    @Synchronized
    fun clearPlaylist() {
        _playlist.value = emptyList()
        savePersistedPlaylist()
        com.suzu.downloader.sniffer.LocalZipStreamServer.cancelAllRollingSessions()
    }

    fun getPlaylist(): List<SniffedMediaItem> = _playlist.value

    fun contains(url: String): Boolean = _playlist.value.any { it.url == url }

    fun size(): Int = _playlist.value.size

    @Synchronized
    fun setPlaylist(items: List<SniffedMediaItem>) {
        _playlist.value = items
        savePersistedPlaylist()
    }

    @Synchronized
    fun moveItem(fromIndex: Int, toIndex: Int): Boolean {
        val current = _playlist.value.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
            return false
        }
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        _playlist.value = current
        savePersistedPlaylist()
        return true
    }

    @Synchronized
    fun moveUp(index: Int): Boolean {
        if (index <= 0) return false
        return moveItem(index, index - 1)
    }

    @Synchronized
    fun moveDown(index: Int): Boolean {
        if (index < 0 || index >= _playlist.value.size - 1) return false
        return moveItem(index, index + 1)
    }
}
