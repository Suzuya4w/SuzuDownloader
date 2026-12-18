package com.suzu.downloader.music

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.content.Context
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

sealed class LyricsLookupResult {
    data class Found(val lyrics: TrackLyrics) : LyricsLookupResult()
    data object NotFound : LyricsLookupResult()
    data class Error(val message: String) : LyricsLookupResult()
}

/**
 * Mengambil lirik lagu (prioritas synced LRC) dari LRCLIB dengan cache memori + disk ringan,
 * penyimpanan offset sinkronisasi permanen per lagu, serta pencarian multi-kandidat versi lirik.
 */
object LyricsClient {

    private const val BASE_URL = "https://lrclib.net/api"
    private const val MAX_MEMORY_ENTRIES = 64
    private const val DISK_CACHE_DIR = "lyrics_cache_v2"
    private const val OFFSETS_FILE_NAME = "lyrics_offsets_v1.json"
    private const val MAX_SAVED_OFFSETS = 300
    const val MIN_OFFSET_MS = -60_000L
    const val MAX_OFFSET_MS = 60_000L

    private val memoryCache = ConcurrentHashMap<String, TrackLyrics?>()
    private val offsetsLock = Any()
    @Volatile
    private var loadedOffsets: MutableMap<String, Long>? = null
    private val notFoundSentinel = TrackLyrics(
        lines = emptyList(),
        plainText = "",
        isSynced = false,
        sourceLabel = "NONE",
    )

    fun buildOffsetKey(rawTitle: String, rawArtist: String, durationSec: Int?): String {
        val cleaned = LrcParser.cleanTrackQuery(rawTitle = rawTitle, rawArtist = rawArtist)
        val durBucket = durationSec?.takeIf { it > 0 }?.let { (it / 3) * 3 } ?: 0
        return "${cleaned.artist.lowercase()}|${cleaned.title.lowercase()}|$durBucket"
    }

    fun getSavedOffsetMs(
        context: Context,
        rawTitle: String,
        rawArtist: String,
        durationSec: Int?,
    ): Long {
        val exactKey = buildOffsetKey(rawTitle, rawArtist, durationSec)
        val fallbackKey = buildOffsetKey(rawTitle, rawArtist, null)
        synchronized(offsetsLock) {
            val map = ensureOffsetsLoaded(context)
            return (map[exactKey] ?: map[fallbackKey] ?: 0L).coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)
        }
    }

    fun saveOffsetMs(
        context: Context,
        rawTitle: String,
        rawArtist: String,
        durationSec: Int?,
        offsetMs: Long,
    ) {
        val clamped = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)
        val exactKey = buildOffsetKey(rawTitle, rawArtist, durationSec)
        synchronized(offsetsLock) {
            val map = ensureOffsetsLoaded(context)
            if (clamped == 0L) {
                map.remove(exactKey)
                val fallbackKey = buildOffsetKey(rawTitle, rawArtist, null)
                if (fallbackKey != exactKey) map.remove(fallbackKey)
            } else {
                if (map.size >= MAX_SAVED_OFFSETS && !map.containsKey(exactKey)) {
                    val oldestKey = map.keys.firstOrNull()
                    if (oldestKey != null) map.remove(oldestKey)
                }
                map[exactKey] = clamped
            }
            persistOffsetsLocked(context, map)
        }
    }

    fun reloadOffsetsFromDisk(context: Context) {
        synchronized(offsetsLock) {
            loadedOffsets = null
            ensureOffsetsLoaded(context)
        }
    }

    private fun ensureOffsetsLoaded(context: Context): MutableMap<String, Long> {
        loadedOffsets?.let { return it }
        val result = LinkedHashMap<String, Long>()
        try {
            val file = File(context.applicationContext.filesDir, OFFSETS_FILE_NAME)
            if (file.exists() && file.length() > 0L) {
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optLong(k, 0L)
                    if (v != 0L) {
                        result[k] = v.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)
                    }
                }
            }
        } catch (_: Exception) {
        }
        loadedOffsets = result
        return result
    }

    private fun persistOffsetsLocked(context: Context, map: Map<String, Long>) {
        try {
            val file = File(context.applicationContext.filesDir, OFFSETS_FILE_NAME)
            val tmpFile = File(file.parentFile, "$OFFSETS_FILE_NAME.tmp")
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            FileOutputStream(tmpFile).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(obj.toString())
                    writer.flush()
                }
            }
            if (tmpFile.exists()) {
                if (file.exists()) file.delete()
                tmpFile.renameTo(file)
            }
        } catch (_: Exception) {
        }
    }

    suspend fun savePreferredLyrics(
        context: Context,
        rawTitle: String,
        rawArtist: String,
        durationSec: Int?,
        selectedLyrics: TrackLyrics,
    ): TrackLyrics = withContext(Dispatchers.IO) {
        val cleaned = LrcParser.cleanTrackQuery(rawTitle = rawTitle, rawArtist = rawArtist)
        val cacheKey = buildCacheKey(cleaned.title, cleaned.artist, durationSec)
        val warning = LrcParser.evaluateSyncWarning(
            rawTrackTitle = rawTitle,
            rawTrackArtist = rawArtist,
            trackDurationSec = durationSec,
            lyrics = selectedLyrics,
        )
        val finalLyrics = selectedLyrics.copy(syncWarning = warning)
        putMemoryCache(cacheKey, finalLyrics)
        writeDiskCache(context, cacheKey, finalLyrics)
        finalLyrics
    }

    suspend fun fetchAlternativeCandidates(
        rawTitle: String,
        rawArtist: String,
        durationSec: Int? = null,
        client: OkHttpClient = NetworkClientProvider.defaultClient,
    ): List<TrackLyrics> = withContext(Dispatchers.IO) {
        val cleaned = LrcParser.cleanTrackQuery(rawTitle = rawTitle, rawArtist = rawArtist)
        if (cleaned.title.isBlank() && cleaned.artist.isBlank()) return@withContext emptyList()

        val collected = mutableListOf<TrackLyrics>()
        val seenKeys = mutableSetOf<String>()

        fun addFromArray(rawJson: String?) {
            if (rawJson.isNullOrBlank()) return
            val ranked = runCatching {
                LrcParser.rankLrclibSearchResults(
                    jsonArray = JSONArray(rawJson),
                    queryTitle = cleaned.title,
                    queryArtist = cleaned.artist,
                    durationSec = durationSec,
                    limit = 10,
                )
            }.getOrDefault(emptyList())
            ranked.forEach { cand ->
                val dedupeKey = cand.candidateId.ifBlank {
                    "${cand.matchedArtist.lowercase()}|${cand.matchedTitle.lowercase()}|${cand.matchedDurationSec ?: 0}|${cand.isSynced}|${cand.lines.firstOrNull()?.timeMs ?: -1L}"
                }
                if (seenKeys.add(dedupeKey)) {
                    val warning = LrcParser.evaluateSyncWarning(
                        rawTrackTitle = rawTitle,
                        rawTrackArtist = rawArtist,
                        trackDurationSec = durationSec,
                        lyrics = cand,
                    )
                    collected.add(cand.copy(syncWarning = warning))
                }
            }
        }

        try {
            if (cleaned.artist.isNotBlank() && cleaned.title.isNotBlank()) {
                val structuredUrl = "$BASE_URL/search?track_name=${encode(cleaned.title)}&artist_name=${encode(cleaned.artist)}"
                addFromArray(executeGet(client, structuredUrl))
            }
            if (collected.size < 4) {
                val combined = listOf(cleaned.artist, cleaned.title).filter { it.isNotBlank() }.joinToString(" ")
                if (combined.isNotBlank()) {
                    addFromArray(executeGet(client, "$BASE_URL/search?q=${encode(combined)}"))
                }
            }
            if (collected.size < 4) {
                val variantFallback = LrcParser.extractVariantFallbackQuery(rawTitle, rawArtist)
                if (variantFallback != null) {
                    val vQuery = listOf(variantFallback.artist, variantFallback.title)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    if (vQuery.isNotBlank()) {
                        val rawJson = executeGet(client, "$BASE_URL/search?q=${encode(vQuery)}")
                        if (!rawJson.isNullOrBlank()) {
                            val effectiveDur = if (LrcParser.isSpeedAlteredVariant(rawTitle, rawArtist)) null else durationSec
                            val ranked = runCatching {
                                LrcParser.rankLrclibSearchResults(
                                    jsonArray = JSONArray(rawJson),
                                    queryTitle = variantFallback.title,
                                    queryArtist = variantFallback.artist,
                                    durationSec = effectiveDur,
                                    limit = 10,
                                )
                            }.getOrDefault(emptyList())
                            ranked.forEach { cand ->
                                val dedupeKey = cand.candidateId.ifBlank {
                                    "${cand.matchedArtist.lowercase()}|${cand.matchedTitle.lowercase()}|${cand.matchedDurationSec ?: 0}|${cand.isSynced}|${cand.lines.firstOrNull()?.timeMs ?: -1L}"
                                }
                                if (seenKeys.add(dedupeKey)) {
                                    val warning = LrcParser.evaluateSyncWarning(
                                        rawTrackTitle = rawTitle,
                                        rawTrackArtist = rawArtist,
                                        trackDurationSec = durationSec,
                                        lyrics = cand,
                                    )
                                    collected.add(cand.copy(syncWarning = warning))
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        collected.take(10)
    }

    suspend fun fetchLyrics(
        context: Context,
        rawTitle: String,
        rawArtist: String,
        durationSec: Int? = null,
        forceRefresh: Boolean = false,
        client: OkHttpClient = NetworkClientProvider.defaultClient,
    ): LyricsLookupResult = withContext(Dispatchers.IO) {
        val cleaned = LrcParser.cleanTrackQuery(rawTitle = rawTitle, rawArtist = rawArtist)
        if (cleaned.title.isBlank() && cleaned.artist.isBlank()) {
            return@withContext LyricsLookupResult.NotFound
        }

        val cacheKey = buildCacheKey(cleaned.title, cleaned.artist, durationSec)
        if (!forceRefresh) {
            memoryCache[cacheKey]?.let { cached ->
                return@withContext if (cached === notFoundSentinel) {
                    LyricsLookupResult.NotFound
                } else {
                    LyricsLookupResult.Found(cached)
                }
            }
            readDiskCache(context, cacheKey)?.let { diskLyrics ->
                putMemoryCache(cacheKey, diskLyrics)
                return@withContext LyricsLookupResult.Found(diskLyrics)
            }
        }

        try {
            // 1. Exact/duration-aware get jika artis & judul tersedia
            var resolved: TrackLyrics? = null
            if (cleaned.artist.isNotBlank() && cleaned.title.isNotBlank()) {
                val getUrl = buildString {
                    append("$BASE_URL/get?track_name=")
                    append(encode(cleaned.title))
                    append("&artist_name=")
                    append(encode(cleaned.artist))
                    if (durationSec != null && durationSec > 0) {
                        append("&duration=")
                        append(durationSec)
                    }
                }
                val body = executeGet(client, getUrl)
                if (body != null) {
                    resolved = LrcParser.parseSingleLrclibJson(JSONObject(body))
                }
            }

            // 2. Fallback ke /search (menangani variasi judul YouTube atau artis kosong)
            if (resolved == null) {
                val searchUrl = if (cleaned.artist.isNotBlank() && cleaned.title.isNotBlank()) {
                    "$BASE_URL/search?track_name=${encode(cleaned.title)}&artist_name=${encode(cleaned.artist)}"
                } else {
                    val combined = listOf(cleaned.artist, cleaned.title).filter { it.isNotBlank() }.joinToString(" ")
                    "$BASE_URL/search?q=${encode(combined)}"
                }
                val searchBody = executeGet(client, searchUrl)
                if (searchBody != null) {
                    resolved = LrcParser.selectBestLrclibSearchResult(
                        jsonArray = JSONArray(searchBody),
                        queryTitle = cleaned.title,
                        queryArtist = cleaned.artist,
                        durationSec = durationSec,
                    )
                }
            }

            // 3. Fallback tambahan: pencarian bebas `?q=` jika pencarian terpisah masih kosong
            if (resolved == null && cleaned.artist.isNotBlank() && cleaned.title.isNotBlank()) {
                val combined = "${cleaned.artist} ${cleaned.title}"
                val fallbackBody = executeGet(client, "$BASE_URL/search?q=${encode(combined)}")
                if (fallbackBody != null) {
                    resolved = LrcParser.selectBestLrclibSearchResult(
                        jsonArray = JSONArray(fallbackBody),
                        queryTitle = cleaned.title,
                        queryArtist = cleaned.artist,
                        durationSec = durationSec,
                    )
                }
            }

            // 4. Fallback varian/re-uploader (mis. `Nightcore - Phoenix` oleh `Nightcore Zodiac` -> cari judul asli `Phoenix`)
            if (resolved == null) {
                val variantFallback = LrcParser.extractVariantFallbackQuery(rawTitle = rawTitle, rawArtist = rawArtist)
                if (variantFallback != null) {
                    val effectiveDur = if (LrcParser.isSpeedAlteredVariant(rawTitle, rawArtist)) null else durationSec
                    val variantUrl = if (variantFallback.artist.isNotBlank() && variantFallback.title.isNotBlank()) {
                        "$BASE_URL/search?track_name=${encode(variantFallback.title)}&artist_name=${encode(variantFallback.artist)}"
                    } else {
                        val combined = listOf(variantFallback.artist, variantFallback.title)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                        "$BASE_URL/search?q=${encode(combined)}"
                    }
                    val variantBody = executeGet(client, variantUrl)
                    if (variantBody != null) {
                        resolved = LrcParser.selectBestLrclibSearchResult(
                            jsonArray = JSONArray(variantBody),
                            queryTitle = variantFallback.title,
                            queryArtist = variantFallback.artist,
                            durationSec = effectiveDur,
                        )
                    }
                    if (resolved == null && variantFallback.artist.isNotBlank()) {
                        val titleOnlyBody = executeGet(client, "$BASE_URL/search?q=${encode(variantFallback.title)}")
                        if (titleOnlyBody != null) {
                            resolved = LrcParser.selectBestLrclibSearchResult(
                                jsonArray = JSONArray(titleOnlyBody),
                                queryTitle = variantFallback.title,
                                queryArtist = "",
                                durationSec = effectiveDur,
                            )
                        }
                    }
                }
            }

            if (resolved != null) {
                val warning = LrcParser.evaluateSyncWarning(
                    rawTrackTitle = rawTitle,
                    rawTrackArtist = rawArtist,
                    trackDurationSec = durationSec,
                    lyrics = resolved,
                )
                val finalLyrics = resolved.copy(syncWarning = warning)
                putMemoryCache(cacheKey, finalLyrics)
                writeDiskCache(context, cacheKey, finalLyrics)
                LyricsLookupResult.Found(finalLyrics)
            } else {
                putMemoryCache(cacheKey, notFoundSentinel)
                LyricsLookupResult.NotFound
            }
        } catch (e: Exception) {
            LyricsLookupResult.Error(e.localizedMessage ?: AppStrings.get(R.string.err_lyrics_load_failed, "Failed to load lyrics"))
        }
    }

    private fun executeGet(client: OkHttpClient, url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "SuzuDownloader/1.0 (https://github.com/Suzuya4w/SuzuDownloader)")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            return resp.body?.string()?.takeIf { it.isNotBlank() }
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun buildCacheKey(title: String, artist: String, durationSec: Int?): String {
        val raw = "${artist.lowercase()}|${title.lowercase()}|${durationSec ?: 0}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun putMemoryCache(key: String, value: TrackLyrics) {
        if (memoryCache.size >= MAX_MEMORY_ENTRIES) {
            val firstKey = memoryCache.keys.firstOrNull()
            if (firstKey != null) memoryCache.remove(firstKey)
        }
        memoryCache[key] = value
    }

    private fun readDiskCache(context: Context, key: String): TrackLyrics? {
        return try {
            val file = File(File(context.cacheDir, DISK_CACHE_DIR), "$key.json")
            if (!file.exists()) return null
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val isSynced = obj.optBoolean("isSynced", false)
            val plainText = obj.optString("plainText", "")
            val matchedTitle = obj.optString("matchedTitle", "")
            val matchedArtist = obj.optString("matchedArtist", "")
            val matchedAlbum = obj.optString("matchedAlbum", "")
            val candidateId = obj.optString("candidateId", "")
            val matchedDurationSec = obj.optInt("matchedDurationSec", -1).takeIf { it > 0 }
            val warningName = obj.optString("syncWarning", "")
            val syncWarning = LyricsSyncWarning.entries.firstOrNull { it.name == warningName }
            val linesArr = obj.optJSONArray("lines") ?: return null
            val lines = buildList {
                for (i in 0 until linesArr.length()) {
                    val item = linesArr.optJSONObject(i) ?: continue
                    val text = item.optString("text", "")
                    if (text.isNotBlank()) {
                        add(LyricLine(timeMs = item.optLong("timeMs", 0L), text = text))
                    }
                }
            }
            if (lines.isEmpty()) return null
            TrackLyrics(
                lines = lines,
                plainText = plainText,
                isSynced = isSynced,
                sourceLabel = "LRCLIB (Cache)",
                matchedTitle = matchedTitle,
                matchedArtist = matchedArtist,
                matchedAlbum = matchedAlbum,
                matchedDurationSec = matchedDurationSec,
                syncWarning = syncWarning,
                candidateId = candidateId,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun writeDiskCache(context: Context, key: String, lyrics: TrackLyrics) {
        try {
            val dir = File(context.cacheDir, DISK_CACHE_DIR)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "$key.json")
            val linesArr = JSONArray()
            lyrics.lines.forEach { line ->
                linesArr.put(
                    JSONObject().apply {
                        put("timeMs", line.timeMs)
                        put("text", line.text)
                    }
                )
            }
            val payload = JSONObject().apply {
                put("isSynced", lyrics.isSynced)
                put("plainText", lyrics.plainText)
                put("matchedTitle", lyrics.matchedTitle)
                put("matchedArtist", lyrics.matchedArtist)
                put("matchedAlbum", lyrics.matchedAlbum)
                put("candidateId", lyrics.candidateId)
                lyrics.matchedDurationSec?.let { put("matchedDurationSec", it) }
                lyrics.syncWarning?.let { put("syncWarning", it.name) }
                put("lines", linesArr)
            }
            file.writeText(payload.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
