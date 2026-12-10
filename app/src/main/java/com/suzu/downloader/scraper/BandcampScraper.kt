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

/**
 * Scraper untuk mengekstraksi audio streaming MP3 (128 kbps) dari Bandcamp (bandcamp.com).
 * Mengekstrak data Tralbum (track/album) dari tag script HTML tanpa perlu login.
 */
class BandcampScraper(
    private val client: OkHttpClient = NetworkClientProvider.defaultClient,
) : MediaScraper {

    override suspend fun extract(url: String): Result<MediaItem> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            val html = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP error ${response.code} saat mengakses Bandcamp: ${response.message}")
                }
                response.body?.string().orEmpty()
            }

            parseHtml(html)
                ?: throw IOException(AppStrings.get(R.string.err_bandcamp_extract_failed, "Failed to extract audio from Bandcamp. This track or album may not offer free streaming."))
        }
    }

    /**
     * Mem-parsing HTML respons halaman Bandcamp untuk mengambil TralbumData.
     * Terisolasi dari HTTP call agar mudah diuji dengan Unit Test.
     */
    fun parseHtml(html: String): MediaItem? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html)

        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() }

        // 1. Coba baca dari atribut data-tralbum pada script tag
        val tralbumScript = doc.selectFirst("script[data-tralbum]")
        val dataTralbumAttr = tralbumScript?.attr("data-tralbum")?.takeIf { it.isNotBlank() }
        if (dataTralbumAttr != null) {
            val item = parseTralbumJson(dataTralbumAttr, ogImage)
            if (item != null) return item
        }

        // 2. Coba baca dari data-blob pada script id="pagedata"
        val pageDataScript = doc.selectFirst("script#pagedata[data-blob]")
        val dataBlob = pageDataScript?.attr("data-blob")?.takeIf { it.isNotBlank() }
        if (dataBlob != null) {
            val item = parseTralbumJson(dataBlob, ogImage)
            if (item != null) return item
        }

        // 3. Coba regex parsing dari konten JavaScript di script tags (var TralbumData = { ... })
        val scripts = doc.select("script")
        for (script in scripts) {
            val data = script.data()
            if (data.contains("TralbumData") || (data.contains("trackinfo") && data.contains("mp3-128"))) {
                val startIdx = data.indexOf("TralbumData = {")
                if (startIdx != -1) {
                    val candidate = data.substring(startIdx + "TralbumData = ".length)
                    val jsonPart = candidate.substringBefore("};") + "}"
                    val item = parseTralbumJson(jsonPart, ogImage)
                    if (item != null) return item
                }
            }
        }

        return null
    }

    /**
     * Mem-parsing JSON TralbumData Bandcamp.
     */
    fun parseTralbumJson(jsonStr: String, ogThumbnail: String? = null): MediaItem? {
        return runCatching {
            val root = JSONObject(jsonStr)

            // Dapatkan info album/track saat ini
            val current = root.optJSONObject("current")
            val artistName = root.optString("artist").takeIf { it.isNotBlank() }
                ?: current?.optString("artist")?.takeIf { it.isNotBlank() }
                ?: "Bandcamp_Artist"

            val itemTitle = current?.optString("title")?.takeIf { it.isNotBlank() }
                ?: root.optString("current_title").takeIf { it.isNotBlank() }
                ?: "Track"

            val artId = root.optLong("art_id", 0L)
            val thumbnail = ogThumbnail
                ?: (if (artId > 0) "https://f4.bcbits.com/img/a0${artId}_10.jpg" else null)

            val trackInfoArray = root.optJSONArray("trackinfo") ?: return null
            if (trackInfoArray.length() == 0) return null

            data class StreamableTrack(val title: String, val mp3Url: String, val trackNum: Int)
            val streamableTracks = mutableListOf<StreamableTrack>()

            for (i in 0 until trackInfoArray.length()) {
                val tObj = trackInfoArray.optJSONObject(i) ?: continue
                val title = tObj.optString("title").takeIf { it.isNotBlank() } ?: "Track_${i + 1}"
                val trackNum = tObj.optInt("track_num", i + 1)
                val fileObj = tObj.optJSONObject("file") ?: continue
                val mp3Url = fileObj.optString("mp3-128").takeIf { it.isNotBlank() }
                if (mp3Url != null) {
                    // Pastikan skema HTTPS
                    val formattedUrl = if (mp3Url.startsWith("//")) "https:$mp3Url" else mp3Url
                    streamableTracks.add(StreamableTrack(title, formattedUrl, trackNum))
                }
            }

            if (streamableTracks.isEmpty()) {
                return null
            }

            // Jika hanya ada 1 lagu streamable
            if (streamableTracks.size == 1) {
                val singleTrack = streamableTracks.first()
                val safeTitle = sanitizeFileName("${artistName}_-_${singleTrack.title}")
                val fileName = "Suzu_Bandcamp_${safeTitle}_${System.currentTimeMillis()}.mp3"

                return MediaItem(
                    title = fileName,
                    downloadUrls = listOf(singleTrack.mp3Url),
                    isVideo = false,
                    sourcePlatform = "Bandcamp",
                    thumbnailUri = thumbnail,
                    formatOptions = listOf(
                        MediaFormatOption(
                            id = "bc_mp3_128",
                            label = "Audio MP3 (128 kbps)",
                            downloadUrl = singleTrack.mp3Url,
                            isVideo = false,
                            qualityLabel = "MP3",
                            ext = "mp3",
                        )
                    ),
                    isCarousel = false,
                )
            }

            // Jika album dengan banyak lagu streamable
            val safeAlbumTitle = sanitizeFileName("${artistName}_-_${itemTitle}")
            val fileName = "Suzu_Bandcamp_Album_${safeAlbumTitle}_${System.currentTimeMillis()}.mp3"
            val allUrls = streamableTracks.map { it.mp3Url }

            val formatOptions = mutableListOf<MediaFormatOption>()
            formatOptions.add(
                MediaFormatOption(
                    id = "bc_album_all",
                    label = AppStrings.get(R.string.format_download_all_album_tracks, "Download All Album Tracks (%d Songs)", streamableTracks.size),
                    downloadUrl = allUrls.first(),
                    isVideo = false,
                    qualityLabel = "${streamableTracks.size} Lagu",
                    ext = "mp3",
                )
            )

            // Tambahkan juga opsi untuk mengunduh lagu pertama
            val firstTrack = streamableTracks.first()
            formatOptions.add(
                MediaFormatOption(
                    id = "bc_first_track",
                    label = AppStrings.get(R.string.format_first_track_mp3, "First Track: %s (MP3)", firstTrack.title),
                    downloadUrl = firstTrack.mp3Url,
                    isVideo = false,
                    qualityLabel = "MP3",
                    ext = "mp3",
                )
            )

            MediaItem(
                title = fileName,
                downloadUrls = allUrls,
                isVideo = false,
                sourcePlatform = "Bandcamp",
                thumbnailUri = thumbnail,
                formatOptions = formatOptions,
                isCarousel = true,
            )
        }.getOrNull()
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").take(60)
    }

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
