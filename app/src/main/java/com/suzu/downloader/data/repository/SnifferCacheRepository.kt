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

    private var appContext: Context? = null
    private val _cachedItems = MutableStateFlow<List<SniffedMediaItem>>(emptyList())
    val cachedItems: StateFlow<List<SniffedMediaItem>> = _cachedItems.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            loadPersistedCache()
        } else {
            pruneExpired()
        }
    }

    private fun getCacheFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, CACHE_FILE_NAME)
    }

    @Synchronized
    private fun loadPersistedCache(nowMs: Long = System.currentTimeMillis()) {
        val file = getCacheFile() ?: return
        if (!file.exists() || file.length() <= 0L) return
        try {
            val content = file.readText(Charsets.UTF_8)
            val parsed = parseFromJson(content)
            val pruned = pruneAndCap(parsed, nowMs)
            _cachedItems.value = pruned
            if (pruned.size != parsed.size) {
                savePersistedCache()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal membaca cache sniffer: ${e.message}")
        }
    }

    @Synchronized
    private fun savePersistedCache() {
        val file = getCacheFile() ?: return
        try {
            val jsonStr = serializeToJson(_cachedItems.value)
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
            savePersistedCache()
        }
    }

    @Synchronized
    fun upsertItem(item: SniffedMediaItem, nowMs: Long = System.currentTimeMillis()) {
        val updated = upsertAndPrune(_cachedItems.value, item, nowMs)
        if (updated != _cachedItems.value) {
            _cachedItems.value = updated
            savePersistedCache()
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
            savePersistedCache()
        }
    }

    @Synchronized
    fun clearOlderThan(cutoffTimestampMs: Long) {
        val current = _cachedItems.value
        val remaining = current.filter { it.timestamp >= cutoffTimestampMs }
        if (remaining.size != current.size) {
            _cachedItems.value = remaining
            savePersistedCache()
        }
    }

    @Synchronized
    fun clearAll() {
        if (_cachedItems.value.isNotEmpty()) {
            _cachedItems.value = emptyList()
            savePersistedCache()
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
                sizeBytes = sanitized.sizeBytes?.takeIf { it > 0L } ?: existing.sizeBytes,
                quality = sanitized.quality?.takeIf { it.isNotBlank() } ?: existing.quality,
                durationMs = sanitized.durationMs?.takeIf { it > 0L } ?: existing.durationMs,
                thumbnailUri = sanitized.thumbnailUri?.takeIf { it.isNotBlank() } ?: existing.thumbnailUri,
                hlsVariants = sanitized.hlsVariants.ifEmpty { existing.hlsVariants },
                selectedVariantUrl = sanitized.selectedVariantUrl ?: existing.selectedVariantUrl,
                httpStatusCode = sanitized.httpStatusCode ?: existing.httpStatusCode,
                timestamp = maxOf(sanitized.timestamp, existing.timestamp),
            )
        } else {
            sanitized
        }
        val withoutDuplicate = current.filterNot { it.id == merged.id || it.url == merged.url }
        return pruneAndCap(listOf(merged) + withoutDuplicate, nowMs, ttlMs, maxItems)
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
                put("timestamp", item.timestamp)
                item.sizeBytes?.let { put("sizeBytes", it) }
                item.quality?.let { put("quality", it) }
                item.durationMs?.let { put("durationMs", it) }
                item.thumbnailUri?.let { put("thumbnailUri", it) }
                item.selectedVariantUrl?.let { put("selectedVariantUrl", it) }
                item.httpStatusCode?.let { put("httpStatusCode", it) }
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
                    timestamp = obj.optLong("timestamp", 0L),
                    sizeBytes = if (obj.has("sizeBytes")) obj.optLong("sizeBytes") else null,
                    quality = obj.optString("quality").takeIf { it.isNotBlank() },
                    durationMs = if (obj.has("durationMs")) obj.optLong("durationMs") else null,
                    thumbnailUri = obj.optString("thumbnailUri").takeIf { it.isNotBlank() },
                    isResolvingMetadata = false,
                    hlsVariants = variants,
                    selectedVariantUrl = obj.optString("selectedVariantUrl").takeIf { it.isNotBlank() },
                    httpStatusCode = if (obj.has("httpStatusCode")) obj.optInt("httpStatusCode") else null,
                )
            )
        }
        return restored
    }
}
