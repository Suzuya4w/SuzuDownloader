package com.suzu.downloader.music

import android.content.Context
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

sealed class LyricsLookupResult {
    data class Found(val lyrics: TrackLyrics) : LyricsLookupResult()
    data object NotFound : LyricsLookupResult()
    data class Error(val message: String) : LyricsLookupResult()
}

/**
 * Mengambil lirik lagu (prioritas synced LRC) dari LRCLIB dengan cache memori + disk ringan.
 */
object LyricsClient {

    private const val BASE_URL = "https://lrclib.net/api"
    private const val MAX_MEMORY_ENTRIES = 64
    private const val DISK_CACHE_DIR = "lyrics_cache_v2"
    private val memoryCache = ConcurrentHashMap<String, TrackLyrics?>()
    private val notFoundSentinel = TrackLyrics(
        lines = emptyList(),
        plainText = "",
        isSynced = false,
        sourceLabel = "NONE",
    )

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
            LyricsLookupResult.Error(e.localizedMessage ?: "Gagal memuat lirik")
        }
    }

    private fun executeGet(client: OkHttpClient, url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "SuzuDownloader/1.0 (https://github.com/suzu-downloader)")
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
                matchedDurationSec = matchedDurationSec,
                syncWarning = syncWarning,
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
                lyrics.matchedDurationSec?.let { put("matchedDurationSec", it) }
                lyrics.syncWarning?.let { put("syncWarning", it.name) }
                put("lines", linesArr)
            }
            file.writeText(payload.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
