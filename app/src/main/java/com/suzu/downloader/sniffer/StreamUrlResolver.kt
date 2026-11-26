package com.suzu.downloader.sniffer

import android.content.Context
import com.suzu.downloader.R
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.scraper.PlatformDetector
import com.suzu.downloader.scraper.RemoteRarReader
import com.suzu.downloader.scraper.RemoteZipReader
import com.suzu.downloader.scraper.ScraperFactory
import com.suzu.downloader.scraper.YouTubeScraper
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
        data class ArchiveDetected(
            val directUrl: String,
            val title: String,
            val sizeBytes: Long? = null,
        ) : ResolveResult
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
        val youTubeScraper = YouTubeScraper()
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
                        val isNonStreamableArchive = (FileHosterResolver.isArchiveNameOrUrl(entry.title) ||
                            FileHosterResolver.isArchiveNameOrUrl(entry.url)) &&
                            !isStreamableArchiveTarget(entry.url, entry.title)
                        if (!isNonStreamableArchive) {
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
            } else if (YouTubeScraper.isCollectionUrl(url)) {
                val collectionResult = youTubeScraper.expandCollection(url)
                if (collectionResult.isFailure) {
                    val ex = collectionResult.exceptionOrNull()
                    return@withContext BatchResolveResult.Error(
                        ex?.message ?: context.getString(R.string.error_stream_extraction_failed)
                    )
                }
                val entries = collectionResult.getOrNull()?.entries.orEmpty()
                if (entries.isEmpty()) {
                    return@withContext BatchResolveResult.Error(
                        context.getString(R.string.error_stream_no_video_url)
                    )
                }
                entries.forEach { entry ->
                    expandedUrls.add(entry.url to entry.title)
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
            if (isStreamableArchiveTarget(targetUrl, hintTitle)) {
                when (val archiveResult = tryResolveRemoteArchiveItems(context, targetUrl)) {
                    is ArchiveResolveResult.Success -> {
                        resolved.addAll(archiveResult.items)
                        continue
                    }
                    is ArchiveResolveResult.Error -> {
                        lastErrorMessage = archiveResult.message
                        continue
                    }
                    ArchiveResolveResult.NotApplicable -> Unit
                }
            }
            when (val single = resolveStreamItem(context, targetUrl, customTitle = hintTitle)) {
                is ResolveResult.Success -> resolved.add(single.sniffedItem)
                is ResolveResult.LiveNotSupported -> lastErrorMessage = single.message
                is ResolveResult.ImageContent -> lastErrorMessage = single.message
                is ResolveResult.ArchiveDetected -> {
                    when (
                        val archiveResult = tryResolveRemoteArchiveItems(
                            context = context,
                            url = targetUrl,
                            preResolvedDirectUrl = single.directUrl,
                            preResolvedTitle = single.title,
                            preResolvedSize = single.sizeBytes,
                        )
                    ) {
                        is ArchiveResolveResult.Success -> {
                            resolved.addAll(archiveResult.items)
                            continue
                        }
                        is ArchiveResolveResult.Error -> {
                            lastErrorMessage = archiveResult.message
                            continue
                        }
                        ArchiveResolveResult.NotApplicable -> {
                            lastErrorMessage = context.getString(R.string.error_archive_not_streamable)
                        }
                    }
                }
                is ResolveResult.Error -> {
                    // Jika direct/hoster file ternyata berujung .zip atau .rar, coba baca isinya via Range
                    if (single.message == context.getString(R.string.error_archive_not_streamable)) {
                        when (val archiveResult = tryResolveRemoteArchiveItems(context, targetUrl)) {
                            is ArchiveResolveResult.Success -> {
                                resolved.addAll(archiveResult.items)
                                continue
                            }
                            is ArchiveResolveResult.Error -> {
                                lastErrorMessage = archiveResult.message
                                continue
                            }
                            ArchiveResolveResult.NotApplicable -> Unit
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

    private sealed interface ArchiveResolveResult {
        data class Success(val items: List<SniffedMediaItem>) : ArchiveResolveResult
        data class Error(val message: String) : ArchiveResolveResult
        data object NotApplicable : ArchiveResolveResult
    }

    private fun isStreamableArchiveTarget(url: String, hintTitle: String?): Boolean {
        val cleanUrl = url.substringBefore('?').substringBefore('#').lowercase()
        val cleanTitle = hintTitle.orEmpty().lowercase()
        return cleanUrl.endsWith(".zip") || cleanTitle.endsWith(".zip") ||
            cleanUrl.endsWith(".rar") || cleanTitle.endsWith(".rar")
    }

    private suspend fun tryResolveRemoteArchiveItems(
        context: Context,
        url: String,
        preResolvedDirectUrl: String? = null,
        preResolvedTitle: String? = null,
        preResolvedSize: Long? = null,
    ): ArchiveResolveResult {
        return try {
            val platform = PlatformDetector.detectPlatform(url)
            val directArchiveUrl: String
            val archiveNameHint: String
            val knownSize: Long
            if (!preResolvedDirectUrl.isNullOrBlank()) {
                directArchiveUrl = preResolvedDirectUrl
                archiveNameHint = "${preResolvedTitle.orEmpty()} ${directArchiveUrl.substringBefore('?')}"
                knownSize = preResolvedSize ?: -1L
            } else if (FileHosterResolver.isSupportedFileHoster(url)) {
                val scraper = ScraperFactory.getScraper(platform)
                val extracted = scraper.extract(url).getOrNull() ?: return ArchiveResolveResult.NotApplicable
                directArchiveUrl = extracted.downloadUrls.firstOrNull() ?: return ArchiveResolveResult.NotApplicable
                archiveNameHint = "${extracted.title} ${directArchiveUrl.substringBefore('?')}"
                knownSize = extracted.formatOptions.firstOrNull()?.fileSizeEstimate ?: -1L
            } else {
                directArchiveUrl = url
                archiveNameHint = url.substringBefore('?')
                knownSize = -1L
            }

            val isZip = archiveNameHint.contains(".zip", ignoreCase = true)
            val isRar = archiveNameHint.contains(".rar", ignoreCase = true)
            if (!isZip && !isRar) return ArchiveResolveResult.NotApplicable

            val headers = mapOf("User-Agent" to FileHosterResolver.DESKTOP_UA)

            if (isZip) {
                val entries = RemoteZipReader.listRemoteMediaEntries(
                    url = directArchiveUrl,
                    headers = headers,
                    knownTotalSize = knownSize,
                )
                if (entries.isEmpty()) return ArchiveResolveResult.NotApplicable

                val items = entries.map { entry ->
                    val localStreamUrl = LocalZipStreamServer.registerRemoteEntry(
                        zipUrl = directArchiveUrl,
                        headers = headers,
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
                return ArchiveResolveResult.Success(items)
            }

            val rarEntries = RemoteRarReader.listRemotePlayableMediaEntries(
                url = directArchiveUrl,
                headers = headers,
                knownTotalSize = knownSize,
            )
            if (rarEntries.isEmpty()) return ArchiveResolveResult.NotApplicable

            val items = rarEntries.map { entry ->
                val localStreamUrl = LocalZipStreamServer.registerRemoteRarEntry(
                    rarUrl = directArchiveUrl,
                    headers = headers,
                    entry = entry,
                )
                val isVid = FileHosterResolver.inferIsVideo(entry.displayName)
                SniffedMediaItem(
                    url = localStreamUrl,
                    title = entry.displayName,
                    pageUrl = url,
                    isVideo = isVid,
                    sizeBytes = entry.unpackedSize.coerceAtLeast(entry.packedSize),
                    quality = SnifferMetadataResolver.extractQualityFromText(entry.displayName),
                )
            }
            ArchiveResolveResult.Success(items)
        } catch (e: RemoteRarReader.UnsupportedRarException) {
            val msg = when (e.reason) {
                RemoteRarReader.UnsupportedReason.ENCRYPTED_HEADERS,
                RemoteRarReader.UnsupportedReason.ENCRYPTED_DATA -> {
                    context.getString(R.string.error_rar_encrypted_not_streamable)
                }
                RemoteRarReader.UnsupportedReason.SPLIT_ARCHIVE -> {
                    context.getString(R.string.error_rar_split_not_streamable)
                }
                RemoteRarReader.UnsupportedReason.COMPRESSED_UNSUPPORTED -> {
                    context.getString(R.string.error_rar_compressed_not_streamable)
                }
                else -> context.getString(R.string.error_archive_not_streamable)
            }
            ArchiveResolveResult.Error(msg)
        } catch (_: Exception) {
            ArchiveResolveResult.NotApplicable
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
                val directUrl = mediaItem.downloadUrls.firstOrNull()
                if (!directUrl.isNullOrBlank() &&
                    (mediaItem.title.endsWith(".zip", ignoreCase = true) ||
                        mediaItem.title.endsWith(".rar", ignoreCase = true))
                ) {
                    return@withContext ResolveResult.ArchiveDetected(
                        directUrl = directUrl,
                        title = mediaItem.title,
                        sizeBytes = mediaItem.formatOptions.firstOrNull()?.fileSizeEstimate,
                    )
                }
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
