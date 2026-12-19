    package com.suzu.downloader.data.repository

import android.content.Context
import android.util.Log
import com.suzu.downloader.sniffer.HlsVariantOption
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
 * Cache persisten berumur pendek (TTL 12 jam, maks 30 item) untuk hasil Media Sniffer.
 * Melindungi hasil sniffer ketika In-App WebView tidak sengaja tertutup sambil menjaga
 * agar link bertoken lama otomatis kedaluwarsa.
 */
object SnifferCacheRepository {

    private const val TAG = "SnifferCacheRepo"
    private const val CACHE_FILE_NAME = "sniffer_recent_cache.json"
    const val CACHE_TTL_MS = 12L * 60L * 60L * 1000L
    const val MAX_CACHED_ITEMS = 30

    @Volatile
    private var appContext: Context? = null
    private val _cachedItems = MutableStateFlow<List<SniffedMediaItem>>(emptyList())
    val cachedItems: StateFlow<List<SniffedMediaItem>> = _cachedItems.asStateFlow()
    private val ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "SnifferCacheIO").apply { isDaemon = true }
    }
    private val savePending = java.util.concurrent.atomic.AtomicBoolean(false)

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            ioExecutor.execute { loadPersistedCache() }
        } else {
            ioExecutor.execute { pruneExpired() }
        }
    }

    private fun getCacheFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, CACHE_FILE_NAME)
    }

    private fun cleanupOrphanThumbnails(
        previousItems: List<SniffedMediaItem>,
        currentItems: List<SniffedMediaItem>,
    ) {
        val retainedPaths = currentItems.mapNotNull { it.thumbnailUri }.toSet()
        val stalePaths = previousItems
            .mapNotNull { it.thumbnailUri }
            .filter { path ->
                path !in retainedPaths &&
                    !path.startsWith("http://", ignoreCase = true) &&
                    !path.startsWith("https://", ignoreCase = true) &&
                    path.contains("sniff_thumb_")
            }
        if (stalePaths.isEmpty()) return
        ioExecutor.execute {
            stalePaths.forEach { path ->
                try {
                    val f = File(path)
                    if (f.exists()) f.delete()
                } catch (_: Exception) {}
            }
        }
    }

    private fun scheduleSavePersistedCache() {
        if (!savePending.compareAndSet(false, true)) return
        ioExecutor.execute {
            savePending.set(false)
            savePersistedCacheSync()
        }
    }

    private fun loadPersistedCache(nowMs: Long = System.currentTimeMillis()) {
        val file = getCacheFile() ?: return
        if (!file.exists() || file.length() <= 0L) return
        try {
            val content = file.readText(Charsets.UTF_8)
            val parsed = parseFromJson(content)
            synchronized(this) {
                val combined = (_cachedItems.value + parsed)
                val pruned = pruneAndCap(combined, nowMs)
                cleanupOrphanThumbnails(parsed, pruned)
                _cachedItems.value = pruned
            }
            savePersistedCacheSync()
        } catch (e: Exception) {
            Log.w(TAG, "Gagal membaca cache sniffer: ${e.message}")
        }
    }

    private fun savePersistedCacheSync() {
        val file = getCacheFile() ?: return
        val snapshot = _cachedItems.value
        try {
            val jsonStr = serializeToJson(snapshot)
            val tmpFile = File(file.parentFile, "$CACHE_FILE_NAME.tmp")
            FileOutputStream(tmpFile).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(jsonStr)
                    writer.flush()
                }
            }
            if (tmpFile.exists()) {
                if (file.exists()) file.delete()
                tmpFile.renameTo(file)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menyimpan cache sniffer: ${e.message}")
        }
    }

    @Synchronized
    fun pruneExpired(nowMs: Long = System.currentTimeMillis()) {
        val current = _cachedItems.value
        val pruned = pruneAndCap(current, nowMs)
        if (pruned != current) {
            _cachedItems.value = pruned
            cleanupOrphanThumbnails(current, pruned)
            scheduleSavePersistedCache()
        }
    }

    @Synchronized
    fun upsertItem(item: SniffedMediaItem, nowMs: Long = System.currentTimeMillis()) {
        val current = _cachedItems.value
        val updated = upsertAndPrune(current, item, nowMs)
        if (updated != current) {
            _cachedItems.value = updated
            cleanupOrphanThumbnails(current, updated)
            scheduleSavePersistedCache()
        }
    }

    /**
     * Memperbarui metadata item di cache HANYA jika item tersebut masih ada (belum dihapus pengguna).
     * Mencegah item yang sudah dihapus saat proses pemindaian metadata hidup kembali (zombie item).
     */
    @Synchronized
    fun updateIfPresent(item: SniffedMediaItem, nowMs: Long = System.currentTimeMillis()): Boolean {
        val current = _cachedItems.value
        val updated = updateIfPresentInList(current, item, nowMs) ?: return false
        if (updated != current) {
            _cachedItems.value = updated
            cleanupOrphanThumbnails(current, updated)
            scheduleSavePersistedCache()
        }
        return true
    }

    @Synchronized
    fun updateCustomGroups(updatesById: Map<String, String?>, urlsById: Map<String, String> = emptyMap()) {
        if (updatesById.isEmpty()) return
        val current = _cachedItems.value
        var changed = false
        val updated = current.map { item ->
            val matchedKey = when {
                updatesById.containsKey(item.id) -> item.id
                else -> urlsById.entries.firstOrNull { (_, url) -> url == item.url }?.key
            }
            if (matchedKey != null) {
                val nextGroup = updatesById[matchedKey]?.trim()?.takeIf { it.isNotBlank() }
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
            _cachedItems.value = updated
            scheduleSavePersistedCache()
        }
    }

    @Synchronized
    fun removeItem(itemId: String, url: String? = null) {
        val current = _cachedItems.value
        val filtered = current.filterNot { candidate ->
            candidate.id == itemId || (!url.isNullOrBlank() && candidate.url == url)
        }
        if (filtered.size != current.size) {
            _cachedItems.value = filtered
            cleanupOrphanThumbnails(current, filtered)
            scheduleSavePersistedCache()
        }
    }

    @Synchronized
    fun clearOlderThan(cutoffTimestampMs: Long) {
        val current = _cachedItems.value
        val remaining = current.filter { it.timestamp >= cutoffTimestampMs }
        if (remaining.size != current.size) {
            _cachedItems.value = remaining
            cleanupOrphanThumbnails(current, remaining)
            scheduleSavePersistedCache()
        }
    }

    @Synchronized
    fun clearExceptUrls(urlsToKeep: Set<String>) {
        val current = _cachedItems.value
        val remaining = current.filter { it.url in urlsToKeep }
        if (remaining.size != current.size) {
            _cachedItems.value = remaining
            cleanupOrphanThumbnails(current, remaining)
            scheduleSavePersistedCache()
        }
    }

    @Synchronized
    fun clearAll() {
        val current = _cachedItems.value
        if (current.isNotEmpty()) {
            _cachedItems.value = emptyList()
            cleanupOrphanThumbnails(current, emptyList())
            scheduleSavePersistedCache()
        }
    }

    internal fun pruneAndCap(
        items: List<SniffedMediaItem>,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = CACHE_TTL_MS,
        maxItems: Int = MAX_CACHED_ITEMS,
    ): List<SniffedMediaItem> {
        return items
            .asSequence()
            .filter { it.url.isNotBlank() && (nowMs - it.timestamp) in 0L..ttlMs }
            .sortedByDescending { it.timestamp }
            .distinctBy { it.url }
            .take(maxItems)
            .toList()
    }

    internal fun upsertAndPrune(
        current: List<SniffedMediaItem>,
        incoming: SniffedMediaItem,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = CACHE_TTL_MS,
        maxItems: Int = MAX_CACHED_ITEMS,
    ): List<SniffedMediaItem> {
        val sanitized = incoming.copy(isResolvingMetadata = false)
        val existing = current.firstOrNull { it.id == sanitized.id || it.url == sanitized.url }
        val merged = if (existing != null) {
            sanitized.copy(
                mimeType = sanitized.mimeType ?: existing.mimeType,
                title = sanitized.title.ifBlank { existing.title },
                headers = sanitized.headers.ifEmpty { existing.headers },
                isSubtitle = sanitized.isSubtitle || existing.isSubtitle,
                subtitleLanguage = sanitized.subtitleLanguage?.takeIf { it.isNotBlank() } ?: existing.subtitleLanguage,
                sizeBytes = sanitized.sizeBytes?.takeIf { it > 0L } ?: existing.sizeBytes,
                quality = sanitized.quality?.takeIf { it.isNotBlank() } ?: existing.quality,
                durationMs = sanitized.durationMs?.takeIf { it > 0L } ?: existing.durationMs,
                thumbnailUri = sanitized.thumbnailUri?.takeIf { it.isNotBlank() } ?: existing.thumbnailUri,
                hlsVariants = sanitized.hlsVariants.ifEmpty { existing.hlsVariants },
                selectedVariantUrl = sanitized.selectedVariantUrl ?: existing.selectedVariantUrl,
                httpStatusCode = sanitized.httpStatusCode ?: existing.httpStatusCode,
                customGroup = sanitized.customGroup?.trim()?.takeIf { it.isNotBlank() } ?: existing.customGroup,
                timestamp = maxOf(sanitized.timestamp, existing.timestamp),
            )
        } else {
            sanitized
        }
        val withoutDuplicate = current.filterNot { it.id == merged.id || it.url == merged.url }
        return pruneAndCap(listOf(merged) + withoutDuplicate, nowMs, ttlMs, maxItems)
    }

    internal fun updateIfPresentInList(
        current: List<SniffedMediaItem>,
        incoming: SniffedMediaItem,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = CACHE_TTL_MS,
        maxItems: Int = MAX_CACHED_ITEMS,
    ): List<SniffedMediaItem>? {
        val sanitized = incoming.copy(isResolvingMetadata = false)
        val idx = current.indexOfFirst { it.id == sanitized.id || it.url == sanitized.url }
        if (idx < 0) return null
        val existing = current[idx]
        val merged = existing.copy(
            mimeType = sanitized.mimeType ?: existing.mimeType,
            title = sanitized.title.ifBlank { existing.title },
            headers = sanitized.headers.ifEmpty { existing.headers },
            isHls = sanitized.isHls,
            isDash = sanitized.isDash,
            isVideo = sanitized.isVideo,
            isSubtitle = sanitized.isSubtitle || existing.isSubtitle,
            subtitleLanguage = sanitized.subtitleLanguage?.takeIf { it.isNotBlank() } ?: existing.subtitleLanguage,
            sizeBytes = sanitized.sizeBytes?.takeIf { it > 0L } ?: existing.sizeBytes,
            quality = sanitized.quality?.takeIf { it.isNotBlank() } ?: existing.quality,
            durationMs = sanitized.durationMs?.takeIf { it > 0L } ?: existing.durationMs,
            thumbnailUri = sanitized.thumbnailUri?.takeIf { it.isNotBlank() } ?: existing.thumbnailUri,
            hlsVariants = sanitized.hlsVariants.ifEmpty { existing.hlsVariants },
            selectedVariantUrl = existing.selectedVariantUrl ?: sanitized.selectedVariantUrl,
            httpStatusCode = sanitized.httpStatusCode ?: existing.httpStatusCode,
            customGroup = existing.customGroup?.trim()?.takeIf { it.isNotBlank() }
                ?: sanitized.customGroup?.trim()?.takeIf { it.isNotBlank() },
            timestamp = maxOf(sanitized.timestamp, existing.timestamp),
            isResolvingMetadata = false,
        )
        val replaced = current.toMutableList().apply { this[idx] = merged }
        return pruneAndCap(replaced, nowMs, ttlMs, maxItems)
    }

    internal fun serializeToJson(items: List<SniffedMediaItem>): String {
        val jsonArray = JSONArray()
        items.forEach { item ->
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
                if (item.isSubtitle) put("isSubtitle", true)
                item.subtitleLanguage?.takeIf { it.isNotBlank() }?.let { put("subtitleLanguage", it) }
                put("timestamp", item.timestamp)
                item.sizeBytes?.let { put("sizeBytes", it) }
                item.quality?.let { put("quality", it) }
                item.durationMs?.let { put("durationMs", it) }
                item.thumbnailUri?.let { put("thumbnailUri", it) }
                item.selectedVariantUrl?.let { put("selectedVariantUrl", it) }
                item.httpStatusCode?.let { put("httpStatusCode", it) }
                item.customGroup?.takeIf { it.isNotBlank() }?.let { put("customGroup", it) }
                if (item.hlsVariants.isNotEmpty()) {
                    val vArr = JSONArray()
                    item.hlsVariants.forEach { v ->
                        vArr.put(
                            JSONObject().apply {
                                put("label", v.label)
                                put("url", v.url)
                                put("bandwidth", v.bandwidth)
                            }
                        )
                    }
                    put("hlsVariants", vArr)
                }
            }
            jsonArray.put(obj)
        }
        return jsonArray.toString(2)
    }

    internal fun parseFromJson(content: String): List<SniffedMediaItem> {
        if (content.isBlank()) return emptyList()
        val jsonArray = JSONArray(content)
        val restored = mutableListOf<SniffedMediaItem>()
        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.optJSONObject(i) ?: continue
            val url = obj.optString("url")
            if (url.isBlank()) continue

            val headersMap = mutableMapOf<String, String>()
            val hJsonStr = obj.optString("headersJson")
            if (hJsonStr.isNotBlank() && hJsonStr != "{}") {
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

            val variants = mutableListOf<HlsVariantOption>()
            val vArr = obj.optJSONArray("hlsVariants")
            if (vArr != null) {
                for (j in 0 until vArr.length()) {
                    val vObj = vArr.optJSONObject(j) ?: continue
                    val vUrl = vObj.optString("url")
                    if (vUrl.isNotBlank()) {
                        variants.add(
                            HlsVariantOption(
                                label = vObj.optString("label", "Stream"),
                                url = vUrl,
                                bandwidth = vObj.optLong("bandwidth", 0L),
                            )
                        )
                    }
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
                    isSubtitle = obj.optBoolean("isSubtitle", false),
                    subtitleLanguage = obj.optString("subtitleLanguage").takeIf { it.isNotBlank() },
                    timestamp = obj.optLong("timestamp", 0L),
                    sizeBytes = if (obj.has("sizeBytes")) obj.optLong("sizeBytes") else null,
                    quality = obj.optString("quality").takeIf { it.isNotBlank() },
                    durationMs = if (obj.has("durationMs")) obj.optLong("durationMs") else null,
                    thumbnailUri = obj.optString("thumbnailUri").takeIf { it.isNotBlank() },
                    isResolvingMetadata = false,
                    hlsVariants = variants,
                    selectedVariantUrl = obj.optString("selectedVariantUrl").takeIf { it.isNotBlank() },
                    httpStatusCode = if (obj.has("httpStatusCode")) obj.optInt("httpStatusCode") else null,
                    customGroup = obj.optString("customGroup").takeIf { it.isNotBlank() },
                )
            )
        }
        return restored
    }
}
