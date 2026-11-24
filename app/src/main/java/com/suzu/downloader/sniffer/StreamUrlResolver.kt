package com.suzu.downloader.sniffer

import android.content.Context
import com.suzu.downloader.R
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.scraper.ScraperFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolver cerdas untuk mengurai URL sebelum diputar atau ditambahkan ke antrian streaming.
 * Mendukung deteksi Live Stream, URL direct (.mp4, .m3u8, .mpd), serta tautan media sosial
 * (YouTube, TikTok, Instagram, X, Facebook, Reddit, Pinterest) melalui ScraperFactory.
 */
object StreamUrlResolver {

    sealed interface ResolveResult {
        data class Success(val sniffedItem: SniffedMediaItem) : ResolveResult
        data class LiveNotSupported(val message: String) : ResolveResult
        data class ImageContent(val message: String) : ResolveResult
        data class Error(val message: String) : ResolveResult
    }

    suspend fun resolveStreamItem(
        context: Context,
        rawUrl: String,
        customTitle: String? = null,
    ): ResolveResult = withContext(Dispatchers.IO) {
        val trimmedUrl = rawUrl.trim()
        if (trimmedUrl.isBlank()) {
            return@withContext ResolveResult.Error(context.getString(R.string.error_invalid_url))
        }

        // 1. Validasi siaran langsung (Live Stream)
        if (PlatformDetector.isLiveStreamUrl(trimmedUrl)) {
            return@withContext ResolveResult.LiveNotSupported(
                context.getString(R.string.error_live_stream_not_supported)
            )
        }

        val platform = PlatformDetector.detectPlatform(trimmedUrl)
        val lower = trimmedUrl.lowercase()
        val isDirectMedia = platform == SupportedPlatform.DIRECT_LINK ||
                lower.contains(".m3u8") ||
                lower.contains(".mpd") ||
                WebMediaSniffer.isCandidateMediaUrl(lower)

        // 2. Jika tautan direct media langsung (.mp4, .m3u8, .mpd, dll.)
        if (isDirectMedia) {
            val fileName = customTitle?.takeIf { it.isNotBlank() }
                ?: WebMediaSniffer.deriveTitleFromUrl(trimmedUrl, null)
            val isHls = lower.contains(".m3u8")
            val isDash = lower.contains(".mpd")
            val isAudio = lower.endsWith(".mp3") || lower.endsWith(".m4a") ||
                    lower.endsWith(".aac") || lower.endsWith(".wav") ||
                    lower.endsWith(".flac") || lower.endsWith(".ogg")

            val sniffed = SniffedMediaItem(
                url = trimmedUrl,
                title = fileName,
                pageUrl = trimmedUrl,
                isHls = isHls,
                isDash = isDash,
                isVideo = !isAudio,
            )
            return@withContext ResolveResult.Success(sniffed)
        }

        // 3. Ekstraksi Platform Sosial Media via ScraperFactory
        try {
            val scraper = ScraperFactory.getScraper(platform)
            val extractResult = scraper.extract(trimmedUrl)
            if (extractResult.isFailure) {
                val errorMsg = extractResult.exceptionOrNull()?.message
                    ?: context.getString(R.string.error_stream_extraction_failed)
                return@withContext ResolveResult.Error(errorMsg)
            }

            val mediaItem = extractResult.getOrNull()
                ?: return@withContext ResolveResult.Error(context.getString(R.string.error_stream_extraction_failed))

            // 4. Periksa apakah konten berupa gambar/carousel non-video
            if (!mediaItem.isVideo) {
                return@withContext ResolveResult.ImageContent(
                    context.getString(R.string.error_stream_image_content)
                )
            }

            // 5. Pilih stream video terbaik (utamakan format progresif yang menyertakan audio agar tidak bisu)
            val progressiveOption = mediaItem.formatOptions.firstOrNull {
                it.isVideo && !it.id.contains("_vo_") && !it.id.contains("video_only")
            }
            val videoUrl = progressiveOption?.downloadUrl
                ?: mediaItem.downloadUrls.firstOrNull()
                ?: return@withContext ResolveResult.Error(context.getString(R.string.error_stream_no_video_url))

            val title = customTitle?.takeIf { it.isNotBlank() } ?: mediaItem.title
            val lowerVideoUrl = videoUrl.lowercase()
            val sniffed = SniffedMediaItem(
                url = videoUrl,
                title = title,
                pageUrl = mediaItem.sourceUrl ?: trimmedUrl,
                thumbnailUri = mediaItem.thumbnailUri,
                isHls = lowerVideoUrl.contains(".m3u8"),
                isDash = lowerVideoUrl.contains(".mpd"),
                isVideo = true,
            )
            ResolveResult.Success(sniffed)
        } catch (e: Exception) {
            ResolveResult.Error(e.message ?: context.getString(R.string.error_stream_extraction_failed))
        }
    }
}
