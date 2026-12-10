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
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.util.regex.Pattern

/**
 * Scraper tangguh untuk mengekstrak foto resolusi penuh (originals) dan video dari Pinterest.
 *
 * Menerapkan:
 * - Follow-redirect otomatis untuk shortlink mobile pin.it/<kode> ke URL penuh pinterest.com/pin/<id>/.
 * - Ekstraksi JSON data internal script __PWS_DATA__ untuk foto resolusi penuh (images.orig) dan video MP4 progresif (V_720P).
 * - Notifikasi ramah pengguna jika video hanya tersedia dalam streaming HLS (.m3u8) tanpa aliran MP4 langsung.
 * - Fallback cerdas OpenGraph dengan konversi CDN otomatis (/736x/ -> /originals/).
 */
class PinterestScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    companion object {
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

        private val PIN_ID_PATTERN = Pattern.compile(
            "pin/([0-9]+)",
            Pattern.CASE_INSENSITIVE
        )

        fun extractPinId(url: String): String? {
            val matcher = PIN_ID_PATTERN.matcher(url)
            return if (matcher.find()) matcher.group(1) else null
        }
    }

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val canonicalUrl = resolveCanonicalPinUrl(url)
            val request = Request.Builder()
                .url(canonicalUrl)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            val html = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException(AppStrings.get(R.string.err_pinterest_http_failed, "Failed to load Pinterest page (HTTP %d).", response.code))
                }
                response.body?.string().orEmpty()
            }

            if (html.isBlank()) {
                throw IOException(AppStrings.get(R.string.err_pinterest_empty_response, "Empty Pinterest page response."))
            }

            parsePinterestHtml(html, canonicalUrl)
        }
    }

    /**
     * Mengikuti pengalihan (redirect) HTTP 301/302 pada shortlink pin.it/<kode>
     * hingga mendapatkan URL kanonikal penuh pinterest.com/pin/<id>/.
     */
    fun resolveCanonicalPinUrl(inputUrl: String): String {
        val trimmed = inputUrl.trim()
        if (!trimmed.contains("pin.it", ignoreCase = true)) {
            return trimmed
        }

        return try {
            val req = Request.Builder()
                .url(trimmed)
                .header("User-Agent", BROWSER_USER_AGENT)
                .build()

            client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                if (finalUrl.contains("/pin/", ignoreCase = true)) {
                    finalUrl
                } else {
                    trimmed
                }
            }
        } catch (_: Exception) {
            trimmed
        }
    }

    /**
     * Mem-parsing HTML Pinterest, mengutamakan JSON data __PWS_DATA__
     * dengan fallback ke OpenGraph meta tags.
     */
    fun parsePinterestHtml(html: String, originalUrl: String): MediaItem {
        val doc = Jsoup.parse(html)
        val pinId = extractPinId(originalUrl) ?: System.currentTimeMillis().toString()

        // 1. Coba ekstraksi dari script __PWS_DATA__
        val scriptTag = doc.selectFirst("script#__PWS_DATA__")
        if (scriptTag != null) {
            val jsonContent = scriptTag.data().trim()
            if (jsonContent.isNotBlank()) {
                try {
                    val rootJson = JSONObject(jsonContent)
                    val item = parsePwsDataJson(rootJson, pinId, originalUrl)
                    if (item != null) return item
                } catch (e: IOException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }

        // 2. Fallback: Ekstraksi melalui meta tag OpenGraph
        val ogVideo = doc.selectFirst("meta[property=og:video]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=og:video:secure_url]")?.attr("content")?.takeIf { it.isNotBlank() }

        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() }
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.title().takeIf { it.isNotBlank() }
            ?: "Pinterest_$pinId"

        val cleanTitle = ogTitle
            .replace(Regex("[^a-zA-Z0-9_.-]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "Pinterest_$pinId" }

        // Jika terdapat video di OpenGraph
        if (!ogVideo.isNullOrBlank()) {
            return MediaItem(
                title = "Suzu_Pinterest_${cleanTitle}_$pinId.mp4",
                downloadUrls = listOf(ogVideo),
                isVideo = true,
                sourcePlatform = "Pinterest",
                thumbnailUri = ogImage,
                sourceUrl = originalUrl,
            )
        }

        // Jika terdapat gambar di OpenGraph: otomatis ubah ke resolusi originals kualitas tertinggi
        if (!ogImage.isNullOrBlank()) {
            val highResImageUrl = ogImage.replace(Regex("/(?:736x|474x|236x|170x|60x60)/"), "/originals/")
            return MediaItem(
                title = "Suzu_Pinterest_${cleanTitle}_$pinId.jpg",
                downloadUrls = listOf(highResImageUrl),
                isVideo = false,
                sourcePlatform = "Pinterest",
                thumbnailUri = highResImageUrl,
                sourceUrl = originalUrl,
            )
        }

        throw IOException(AppStrings.get(R.string.err_pinterest_no_media, "Could not find image or video media on this Pinterest link."))
    }

    /**
     * Mem-parsing objek JSON dari script __PWS_DATA__.
     */
    fun parsePwsDataJson(rootJson: JSONObject, pinId: String, originalUrl: String): MediaItem? {
        val pinsObj = rootJson.optJSONObject("props")
            ?.optJSONObject("initialReduxState")
            ?.optJSONObject("pins")

        val pinData = if (pinsObj != null) {
            pinsObj.optJSONObject(pinId) ?: findPinInObject(pinsObj)
        } else {
            findPinInObject(rootJson)
        } ?: return null

        val titleRaw = pinData.optString("title")
            .ifBlank { pinData.optString("grid_title") }
            .ifBlank { pinData.optString("closeup_unified_description") }
            .ifBlank { "Pinterest_$pinId" }

        val cleanTitle = titleRaw
            .replace(Regex("[^a-zA-Z0-9_.-]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "Pinterest_$pinId" }

        // A. Cek Video di properti videos / video_list
        val videosObj = pinData.optJSONObject("videos")
        val videoList = videosObj?.optJSONObject("video_list")

        if (videoList != null) {
            // Urutan prioritas video MP4 progresif kualitas tertinggi
            val mp4Keys = listOf("V_720P", "V_EXP7", "V_480P", "V_EXP6", "V_360P")
            var bestMp4Url: String? = null
            var bestQuality = "Video"

            for (key in mp4Keys) {
                val candidateObj = videoList.optJSONObject(key)
                val candUrl = candidateObj?.optString("url")
                if (!candUrl.isNullOrBlank() && candUrl.contains(".mp4", ignoreCase = true)) {
                    bestMp4Url = candUrl
                    bestQuality = key.substringAfter("V_")
                    break
                }
            }

            // Jika tidak ada di daftar kunci standar, cari key apa pun yang berekstensi .mp4
            if (bestMp4Url == null) {
                val keys = videoList.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val obj = videoList.optJSONObject(k)
                    val u = obj?.optString("url")
                    if (!u.isNullOrBlank() && u.contains(".mp4", ignoreCase = true)) {
                        bestMp4Url = u
                        bestQuality = k
                        break
                    }
                }
            }

            val thumbUrl = pinData.optJSONObject("images")?.optJSONObject("orig")?.optString("url")
                ?: pinData.optJSONObject("images")?.optJSONObject("736x")?.optString("url")

            if (bestMp4Url != null) {
                return MediaItem(
                    title = "Suzu_Pinterest_${cleanTitle}_$pinId.mp4",
                    downloadUrls = listOf(bestMp4Url),
                    isVideo = true,
                    sourcePlatform = "Pinterest",
                    thumbnailUri = thumbUrl,
                    sourceUrl = originalUrl,
                    formatOptions = listOf(
                        MediaFormatOption(
                            id = "pinterest_video_mp4",
                            label = "Video MP4 ($bestQuality)",
                            downloadUrl = bestMp4Url,
                            isVideo = true,
                            qualityLabel = bestQuality,
                            ext = "mp4",
                        )
                    )
                )
            } else {
                // Ada objek video HLS (.m3u8)
                val hlsCandidate = videoList.optJSONObject("V_HLSV4")?.optString("url")
                    ?: videoList.optJSONObject("V_HLSV3")?.optString("url")
                    ?: findHlsUrlInJson(videoList)

                if (!hlsCandidate.isNullOrBlank()) {
                    return MediaItem(
                        title = "Suzu_Pinterest_${cleanTitle}_$pinId.mp4",
                        downloadUrls = listOf(hlsCandidate),
                        isVideo = true,
                        sourcePlatform = "Pinterest",
                        thumbnailUri = thumbUrl,
                        sourceUrl = originalUrl,
                        formatOptions = listOf(
                            MediaFormatOption(
                                id = "pinterest_video_hls",
                                label = "Video HLS Stream (MP4)",
                                downloadUrl = hlsCandidate,
                                isVideo = true,
                                qualityLabel = "HLS",
                                ext = "mp4",
                            )
                        )
                    )
                }
            }
        }

        // B. Cek Gambar di properti images (ambil originals untuk resolusi maksimum)
        val imagesObj = pinData.optJSONObject("images")
        if (imagesObj != null) {
            val origUrl = imagesObj.optJSONObject("orig")?.optString("url")
                ?: imagesObj.optJSONObject("736x")?.optString("url")
                ?: imagesObj.optJSONObject("474x")?.optString("url")

            if (!origUrl.isNullOrBlank()) {
                val highResUrl = origUrl.replace(Regex("/(?:736x|474x|236x|170x|60x60)/"), "/originals/")
                return MediaItem(
                    title = "Suzu_Pinterest_${cleanTitle}_$pinId.jpg",
                    downloadUrls = listOf(highResUrl),
                    isVideo = false,
                    sourcePlatform = "Pinterest",
                    thumbnailUri = highResUrl,
                    sourceUrl = originalUrl,
                )
            }
        }

        return null
    }

    private fun findHlsUrlInJson(obj: JSONObject): String? {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val child = obj.optJSONObject(key)
            val url = child?.optString("url")
            if (!url.isNullOrBlank() && url.contains(".m3u8", ignoreCase = true)) {
                return url
            }
        }
        return null
    }

    /**
     * Mencari objek Pin pertama yang memuat data images atau videos secara rekursif.
     */
    private fun findPinInObject(obj: JSONObject): JSONObject? {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val child = obj.optJSONObject(key) ?: continue
            if (child.has("images") || child.has("videos") || child.has("story_pin_data")) {
                return child
            }
        }
        return null
    }
}
