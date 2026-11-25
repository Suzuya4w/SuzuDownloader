package com.suzu.downloader.sniffer

import android.content.Context
import com.suzu.downloader.R
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.scraper.RemoteZipReader
import com.suzu.downloader.scraper.ScraperFactory
import com.suzu.downloader.util.UrlExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolver cerdas untuk mengurai URL sebelum diputar atau ditambahkan ke antrian streaming.
 * Mendukung deteksi Live Stream, URL direct (.mp4, .m3u8, .mpd), file-hoster tanpa login
 * (MediaFire, Google Drive publik, PixelDrain termasuk folder/album), serta tautan media sosial
 * (YouTube, TikTok, Instagram, X, Facebook, Reddit, Pinterest, dll.) melalui ScraperFactory.
 */
object StreamUrlResolver {

    sealed interface ResolveResult {
        data class Success(val sniffedItem: SniffedMediaItem) : ResolveResult
        data class LiveNotSupported(val message: String) : ResolveResult
        data class ImageContent(val message: String) : ResolveResult
        data class Error(val message: String) : ResolveResult
    }

    sealed interface BatchResolveResult {
        data class Success(val sniffedItems: List<SniffedMediaItem>) : BatchResolveResult
        data class Error(val message: String) : BatchResolveResult
    }

    suspend fun resolveStreamItems(
        context: Context,
        rawInput: String,
    ): BatchResolveResult = withContext(Dispatchers.IO) {
        val extractedUrls = UrlExtractor.extractUrls(rawInput).ifEmpty {
            listOfNotNull(rawInput.trim().takeIf { it.isNotBlank() })
        }
        if (extractedUrls.isEmpty()) {
            return@withContext BatchResolveResult.Error(context.getString(R.string.error_invalid_url))
        }

        val hosterResolver = FileHosterResolver()
        val expandedUrls = mutableListOf<Pair<String, String?>>()
        for (url in extractedUrls) {
            if (FileHosterResolver.isFolderUrl(url)) {
                try {
                    val entries = hosterResolver.expandFolderIfNeeded(url).orEmpty()
                    if (entries.isEmpty()) {
                        return@withContext BatchResolveResult.Error(
                            context.getString(R.string.error_stream_no_video_url)
                        )
                    }
                    entries.forEach { entry ->
                        if (!FileHosterResolver.isArchiveNameOrUrl(entry.title) &&
                            !FileHosterResolver.isArchiveNameOrUrl(entry.url)
                        ) {
                            expandedUrls.add(entry.url to entry.title)
                        }
                    }
                } catch (e: FileHosterResolver.PrivateOrQuotaException) {
                    return@withContext BatchResolveResult.Error(
                        context.getString(R.string.error_gdrive_private_or_quota)
                    )
                } catch (e: Exception) {
                    return@withContext BatchResolveResult.Error(
                        e.message ?: context.getString(R.string.error_stream_extraction_failed)
                    )
                }
            } else {
                expandedUrls.add(url to null)
            }
        }

        if (expandedUrls.isEmpty()) {
            return@withContext BatchResolveResult.Error(
                context.getString(R.string.error_archive_not_streamable)
            )
        }

        val resolved = mutableListOf<SniffedMediaItem>()
        var lastErrorMessage: String? = null
        for ((targetUrl, hintTitle) in expandedUrls) {
            if (isZipTarget(targetUrl, hintTitle)) {
                val zipItems = tryResolveRemoteZipItems(context, targetUrl)
                if (zipItems.isNotEmpty()) {
                    resolved.addAll(zipItems)
                    continue
                }
            }
            when (val single = resolveStreamItem(context, targetUrl, customTitle = hintTitle)) {
                is ResolveResult.Success -> resolved.add(single.sniffedItem)
                is ResolveResult.LiveNotSupported -> lastErrorMessage = single.message
                is ResolveResult.ImageContent -> lastErrorMessage = single.message
                is ResolveResult.Error -> {
                    // Jika direct/hoster file ternyata berujung .zip, coba baca isi ZIP via Range
                    if (single.message == context.getString(R.string.error_archive_not_streamable)) {
                        val zipItems = tryResolveRemoteZipItems(context, targetUrl)
                        if (zipItems.isNotEmpty()) {
                            resolved.addAll(zipItems)
                            continue
                        }
                    }
                    lastErrorMessage = single.message
                }
            }
        }

        if (resolved.isNotEmpty()) {
            BatchResolveResult.Success(resolved)
        } else {
            BatchResolveResult.Error(
                lastErrorMessage ?: context.getString(R.string.error_stream_extraction_failed)
            )
        }
    }

    private fun isZipTarget(url: String, hintTitle: String?): Boolean {
        val cleanUrl = url.substringBefore('?').substringBefore('#').lowercase()
        val cleanTitle = hintTitle.orEmpty().lowercase()
        return cleanUrl.endsWith(".zip") || cleanTitle.endsWith(".zip")
    }

    private suspend fun tryResolveRemoteZipItems(
        context: Context,
        url: String,
    ): List<SniffedMediaItem> {
        return try {
            val platform = PlatformDetector.detectPlatform(url)
            val directZipUrl = if (FileHosterResolver.isSupportedFileHoster(url)) {
                val scraper = ScraperFactory.getScraper(platform)
                val extracted = scraper.extract(url).getOrNull() ?: return emptyList()
                val dlUrl = extracted.downloadUrls.firstOrNull() ?: return emptyList()
                val isZip = extracted.title.endsWith(".zip", ignoreCase = true) ||
                    dlUrl.substringBefore('?').endsWith(".zip", ignoreCase = true)
                if (!isZip) return emptyList()
                dlUrl
            } else {
                url
            }

            val entries = RemoteZipReader.listRemoteMediaEntries(directZipUrl)
            if (entries.isEmpty()) return emptyList()

            entries.map { entry ->
                val localStreamUrl = LocalZipStreamServer.registerRemoteEntry(
                    zipUrl = directZipUrl,
                    entry = entry,
                )
                val isVid = FileHosterResolver.inferIsVideo(entry.displayName)
                SniffedMediaItem(
                    url = localStreamUrl,
                    title = entry.displayName,
                    pageUrl = url,
                    isVideo = isVid,
                    sizeBytes = entry.uncompressedSize.coerceAtLeast(entry.compressedSize),
                    quality = SnifferMetadataResolver.extractQualityFromText(entry.displayName),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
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

        // 2. Tolak arsip (.zip/.rar/.7z) yang jelas bukan stream video
        if (FileHosterResolver.isArchiveNameOrUrl(trimmedUrl)) {
            return@withContext ResolveResult.Error(
                context.getString(R.string.error_archive_not_streamable)
            )
        }

        val platform = PlatformDetector.detectPlatform(trimmedUrl)
        val lower = trimmedUrl.lowercase()
        val isHosterPage = FileHosterResolver.isSupportedFileHoster(trimmedUrl) &&
            !WebMediaSniffer.isMediaStreamOrFile(lower)
        val isDirectMedia = !isHosterPage && (
            platform == SupportedPlatform.DIRECT_LINK ||
                lower.contains(".m3u8") ||
                lower.contains(".mpd") ||
                WebMediaSniffer.isCandidateMediaUrl(lower)
            )

        // 3. Jika tautan direct media langsung (.mp4, .m3u8, .mpd, dll.)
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
                quality = SnifferMetadataResolver.extractQualityFromText("$fileName $trimmedUrl"),
            )
            return@withContext ResolveResult.Success(sniffed)
        }

        // 4. Ekstraksi File Hoster (MediaFire, Google Drive publik, PixelDrain) atau Platform Sosial Media
        try {
            val scraper = ScraperFactory.getScraper(platform)
            val extractResult = scraper.extract(trimmedUrl)
            if (extractResult.isFailure) {
                val ex = extractResult.exceptionOrNull()
                val errorMsg = if (ex is FileHosterResolver.PrivateOrQuotaException) {
                    context.getString(R.string.error_gdrive_private_or_quota)
                } else {
                    ex?.message ?: context.getString(R.string.error_stream_extraction_failed)
                }
                return@withContext ResolveResult.Error(errorMsg)
            }

            val mediaItem = extractResult.getOrNull()
                ?: return@withContext ResolveResult.Error(context.getString(R.string.error_stream_extraction_failed))

            // Periksa apakah file hasil ekstraksi adalah arsip (.zip/.rar/.7z)
            if (!mediaItem.isVideo && FileHosterResolver.isArchiveNameOrUrl(mediaItem.title)) {
                return@withContext ResolveResult.Error(
                    context.getString(R.string.error_archive_not_streamable)
                )
            }

            // Periksa apakah konten berupa gambar/carousel non-video
            if (!mediaItem.isVideo) {
                return@withContext ResolveResult.ImageContent(
                    context.getString(R.string.error_stream_image_content)
                )
            }

            // Pilih stream video terbaik (utamakan format progresif yang menyertakan audio agar tidak bisu)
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
                sizeBytes = progressiveOption?.fileSizeEstimate,
                quality = progressiveOption?.qualityLabel
                    ?: SnifferMetadataResolver.extractQualityFromText("$title $videoUrl"),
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
