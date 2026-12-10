package com.suzu.downloader.scraper

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import com.suzu.downloader.data.model.MediaFormatOption
import com.suzu.downloader.data.model.MediaItem
import com.suzu.downloader.data.network.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper untuk mengekstraksi audio streaming dari SoundCloud (soundcloud.com).
 * Menangani dynamic client_id dari web asset JS bundle dan mengatasi container mismatch
 * (MP3 progressive vs HLS AAC/M4A).
 */
class SoundCloudScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. Ambil halaman HTML SoundCloud
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            val html = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP error ${response.code} saat mengakses SoundCloud: ${response.message}")
                }
                response.body?.string().orEmpty()
            }

            val trackData = parseHydration(html)
                ?: throw IOException(AppStrings.get(R.string.err_soundcloud_no_metadata, "Could not find SoundCloud track metadata on this page."))

            // 2. Dapatkan dynamic client_id (dari cache atau parsing bundle JS)
            var clientId = cachedClientId ?: fetchClientIdFromHtml(html)
            if (clientId.isNullOrBlank()) {
                throw IOException(AppStrings.get(R.string.err_soundcloud_no_client_id, "Failed to extract SoundCloud client_id from asset bundle."))
            }

            // 3. Prioritaskan format progressive (MP3 direct stream), fallback ke HLS (AAC/M4A)
            val progressiveTranscoding = trackData.transcodings.firstOrNull { it.protocol == "progressive" }
            val hlsTranscoding = trackData.transcodings.firstOrNull { it.protocol == "hls" }
            val chosenTranscoding = progressiveTranscoding ?: hlsTranscoding
                ?: throw IOException(AppStrings.get(R.string.err_soundcloud_no_stream, "No valid transcoding audio stream found for this SoundCloud track."))

            // 4. Panggil endpoint transcoding API untuk mendapatkan direct CDN stream URL
            var directMediaUrl = resolveTranscodingUrl(chosenTranscoding.url, clientId)

            // Jika 401 Unauthorized (client_id kadaluwarsa), re-fetch client_id baru dan coba lagi sekali
            if (directMediaUrl == null) {
                cachedClientId = null
                clientId = fetchClientIdFromHtml(html)
                if (!clientId.isNullOrBlank()) {
                    directMediaUrl = resolveTranscodingUrl(chosenTranscoding.url, clientId)
                }
            }

            if (directMediaUrl.isNullOrBlank()) {
                throw IOException(AppStrings.get(R.string.err_soundcloud_auth_failed, "Failed to authorize SoundCloud audio stream via transcoding endpoint."))
            }

            val isProgressive = chosenTranscoding.protocol == "progressive"
            val ext = if (isProgressive) "mp3" else "m4a"
            val qualityLabel = if (isProgressive) "MP3" else "M4A"
            val safeTitle = sanitizeFileName("${trackData.artist}_-_${trackData.title}")
            val fileName = "Suzu_SoundCloud_${safeTitle}_${System.currentTimeMillis()}.$ext"

            val formatOptions = mutableListOf<MediaFormatOption>()
            formatOptions.add(
                MediaFormatOption(
                    id = if (isProgressive) "sc_progressive_mp3" else "sc_hls_m4a",
                    label = if (isProgressive) "Audio MP3 (Progressive Stream)" else "Audio Streaming M4A (HLS AAC)",
                    downloadUrl = directMediaUrl,
                    isVideo = false,
                    qualityLabel = qualityLabel,
                    ext = ext,
                )
            )

            // Jika format utama adalah HLS tapi tersedia juga opsi lainnya, siapkan
            MediaItem(
                title = fileName,
                downloadUrls = listOf(directMediaUrl),
                isVideo = false,
                sourcePlatform = "SoundCloud",
                thumbnailUri = trackData.artworkUrl,
                formatOptions = formatOptions,
                isCarousel = false,
            )
        }
    }

    /**
     * Mengekstrak metadata trek dan daftar transcoding dari HTML window.__sc_hydration.
     */
    fun parseHydration(html: String): SoundCloudTrackData? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html)

        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() }

        val scripts = doc.select("script")
        for (script in scripts) {
            val content = script.data()
            if (content.contains("__sc_hydration") && content.contains("transcodings")) {
                val startIdx = content.indexOf("__sc_hydration = [")
                if (startIdx != -1) {
                    val candidate = content.substring(startIdx + "__sc_hydration = ".length)
                    val jsonPart = candidate.substringBefore(";</script>").substringBefore(");")
                    val parsed = parseHydrationJson(jsonPart, ogTitle, ogImage)
                    if (parsed != null) return parsed
                }
            }
        }

        return null
    }

    /**
     * Mem-parsing array JSON hydration SoundCloud.
     */
    fun parseHydrationJson(jsonStr: String, fallbackTitle: String? = null, fallbackThumb: String? = null): SoundCloudTrackData? {
        return runCatching {
            val trimmed = jsonStr.trim()
            val array = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                return null
            }

            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val data = item.optJSONObject("data") ?: continue
                val media = data.optJSONObject("media") ?: continue
                val transcodings = media.optJSONArray("transcodings") ?: continue

                if (transcodings.length() > 0) {
                    val title = data.optString("title").takeIf { it.isNotBlank() }
                        ?: fallbackTitle ?: "Track"
                    val artist = data.optJSONObject("user")?.optString("username").takeIf { !it.isNullOrBlank() }
                        ?: "Artist"
                    val artwork = data.optString("artwork_url").takeIf { it.isNotBlank() }
                        ?: fallbackThumb

                    val transcodingList = mutableListOf<SoundCloudTranscoding>()
                    for (t in 0 until transcodings.length()) {
                        val tObj = transcodings.optJSONObject(t) ?: continue
                        val tUrl = tObj.optString("url").takeIf { it.isNotBlank() } ?: continue
                        val formatObj = tObj.optJSONObject("format")
                        val protocol = formatObj?.optString("protocol").orEmpty()
                        val mimeType = formatObj?.optString("mime_type").orEmpty()

                        transcodingList.add(SoundCloudTranscoding(tUrl, protocol, mimeType))
                    }

                    if (transcodingList.isNotEmpty()) {
                        return SoundCloudTrackData(
                            title = title,
                            artist = artist,
                            artworkUrl = artwork,
                            transcodings = transcodingList
                        )
                    }
                }
            }
            null
        }.getOrNull()
    }

    /**
     * Mengambil URL stream langsung dari endpoint transcoding SoundCloud dengan client_id.
     */
    fun resolveTranscodingUrl(transcodingUrl: String, clientId: String): String? {
        val separator = if (transcodingUrl.contains("?")) "&" else "?"
        val fullUrl = "$transcodingUrl${separator}client_id=$clientId"

        val req = Request.Builder()
            .url(fullUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .build()

        return try {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    parseTranscodingResponse(body)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mem-parsing JSON respons dari endpoint transcoding.
     */
    fun parseTranscodingResponse(jsonStr: String): String? {
        return runCatching {
            val obj = JSONObject(jsonStr)
            obj.optString("url").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Menemukan dan mengekstrak client_id dari script assets JS SoundCloud di HTML.
     */
    fun fetchClientIdFromHtml(html: String): String? {
        val doc = Jsoup.parse(html)
        val scriptUrls = doc.select("script[src]")
            .map { it.attr("src") }
            .filter { it.contains("sndcdn.com/assets/") && it.endsWith(".js") }

        // Coba periksa file JS terbaru (biasanya berada di urutan akhir)
        for (jsUrl in scriptUrls.reversed()) {
            val fullUrl = if (jsUrl.startsWith("//")) "https:$jsUrl" else jsUrl
            val jsContent = try {
                val req = Request.Builder()
                    .url(fullUrl)
                    .header("User-Agent", USER_AGENT)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                }
            } catch (_: Exception) {
                ""
            }

            if (jsContent.isNotBlank()) {
                val extracted = extractClientIdFromJs(jsContent)
                if (!extracted.isNullOrBlank()) {
                    cachedClientId = extracted
                    return extracted
                }
            }
        }

        return null
    }

    /**
     * Mengekstrak client_id 32 karakter dari konten JavaScript bundle.
     */
    fun extractClientIdFromJs(jsContent: String): String? {
        val matcher = CLIENT_ID_PATTERN.matcher(jsContent)
        return if (matcher.find()) {
            matcher.group(1)
        } else null
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").take(60)
    }

    data class SoundCloudTranscoding(
        val url: String,
        val protocol: String,
        val mimeType: String,
    )

    data class SoundCloudTrackData(
        val title: String,
        val artist: String,
        val artworkUrl: String?,
        val transcodings: List<SoundCloudTranscoding>,
    )

    companion object {
        @Volatile
        var cachedClientId: String? = null

        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        private val CLIENT_ID_PATTERN = Pattern.compile(
            """(?:client_id|clientId)\s*[:=]\s*["']([a-zA-Z0-9]{32})["']""",
            Pattern.CASE_INSENSITIVE
        )
    }
}
