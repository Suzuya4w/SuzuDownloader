package com.suzu.downloader.music

import com.suzu.downloader.data.model.SponsorCategory
import com.suzu.downloader.data.model.SponsorSegment
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.scraper.YouTubeScraper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/**
 * Klien API terbuka SponsorBlock (https://sponsor.ajay.app) gratis tanpa API key.
 * Menggunakan endpoint k-Anonymity `/api/skipSegments/{4-char-sha256-prefix}` agar
 * ID video mentah tidak dikirim ke server sekaligus memanfaatkan cache CDN SponsorBlock.
 */
object SponsorBlockClient {

    private const val BASE_URL = "https://sponsor.ajay.app/api/skipSegments"
    private const val MAX_CACHE_SIZE = 128

    private val segmentCache = ConcurrentHashMap<String, List<SponsorSegment>>()

    fun clearCache() {
        segmentCache.clear()
    }

    /**
     * Mengekstrak 11-karakter YouTube Video ID dari URL sumber (baik streaming maupun
     * file offline yang memiliki `sourceUrl` di riwayat unduhan).
     */
    fun extractYouTubeVideoId(vararg candidateUrls: String?): String? {
        for (raw in candidateUrls) {
            val clean = raw?.trim().orEmpty()
            if (clean.isEmpty()) continue
            YouTubeScraper.extractVideoId(clean)?.let { return it }
        }
        return null
    }

    suspend fun fetchSegments(
        videoId: String,
        enabledCategories: Set<SponsorCategory> = SponsorCategory.DEFAULT_ENABLED,
    ): List<SponsorSegment> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.length != 11 || enabledCategories.isEmpty()) return@withContext emptyList()

        val allSegments = segmentCache[cleanId] ?: run {
            val fetched = requestFromSponsorBlock(cleanId)
            if (fetched != null) {
                if (segmentCache.size >= MAX_CACHE_SIZE) {
                    segmentCache.clear()
                }
                segmentCache[cleanId] = fetched
            }
            fetched.orEmpty()
        }

        allSegments.filter { it.category in enabledCategories }
    }

    private fun requestFromSponsorBlock(videoId: String): List<SponsorSegment>? {
        val prefix = sha256Prefix4(videoId)
        val allCategoryKeys = SponsorCategory.entries.joinToString(
            prefix = "[",
            postfix = "]",
            separator = ",",
        ) { "\"${it.apiKey}\"" }
        val encodedCats = URLEncoder.encode(allCategoryKeys, "UTF-8")
        val url = "$BASE_URL/$prefix?categories=$encodedCats"

        val client = NetworkClientProvider.defaultClient.newBuilder()
            .callTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> emptyList()
                    200 -> {
                        val body = response.body?.string().orEmpty()
                        if (body.isBlank()) emptyList() else parseResponse(body, videoId)
                    }
                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseResponse(jsonBody: String, targetVideoId: String): List<SponsorSegment> {
        val root = runCatching { JSONArray(jsonBody) }.getOrNull() ?: return emptyList()
        val rawSegments = mutableListOf<SponsorSegment>()

        for (i in 0 until root.length()) {
            val videoObj = root.optJSONObject(i) ?: continue
            val vid = videoObj.optString("videoID", "")
            if (vid != targetVideoId) continue

            val segmentsArr = videoObj.optJSONArray("segments") ?: continue
            for (j in 0 until segmentsArr.length()) {
                val segObj = segmentsArr.optJSONObject(j) ?: continue
                val actionType = segObj.optString("actionType", "skip")
                if (!actionType.equals("skip", ignoreCase = true)) continue

                val category = SponsorCategory.fromApiKey(segObj.optString("category")) ?: continue
                val bounds = segObj.optJSONArray("segment") ?: continue
                if (bounds.length() < 2) continue

                val startSec = bounds.optDouble(0, -1.0)
                val endSec = bounds.optDouble(1, -1.0)
                if (startSec < 0.0 || endSec <= startSec + 0.3) continue

                rawSegments.add(
                    SponsorSegment(
                        uuid = segObj.optString("UUID", "${targetVideoId}_${category.apiKey}_$j"),
                        category = category,
                        startMs = (startSec * 1000.0).roundToLong(),
                        endMs = (endSec * 1000.0).roundToLong(),
                        actionType = actionType,
                    )
                )
            }
        }

        return rawSegments
            .sortedBy { it.startMs }
            .distinctBy { "${it.category.apiKey}_${it.startMs / 500L}_${it.endMs / 500L}" }
    }

    internal fun sha256Prefix4(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return buildString(4) {
            for (i in 0 until 2) {
                val b = digest[i].toInt() and 0xFF
                append(HEX_CHARS[b ushr 4])
                append(HEX_CHARS[b and 0x0F])
            }
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"
}