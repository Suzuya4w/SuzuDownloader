package com.suzu.downloader.downloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import com.suzu.downloader.R
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.media.MediaStoreManager
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.MusicSearchResult
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.scraper.DirectLinkScraper
import com.suzu.downloader.scraper.TikTokScraper
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.ui.util.LocaleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

enum class QuickConvertAction {
    VIDEO_TO_MOTION_PHOTO,
    VIDEO_TO_GIF,
    VIDEO_TO_AUDIO,
    MOTION_PHOTO_TO_MP4,
    MOTION_PHOTO_TO_STILL_JPG,
    IMAGE_WITH_MUSIC_TO_MP4,
    IMAGE_TO_JPG,
    IMAGE_TO_PNG,
    IMAGE_TO_WEBP,
    AUDIO_TRIM,
}

data class QuickConvertMediaProbe(
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val isVideo: Boolean = false,
    val isImage: Boolean = false,
    val isAudio: Boolean = false,
    val isMotionPhoto: Boolean = false,
)

enum class MotionKeyPhotoPosition {
    START,
    MIDDLE,
    END,
}

data class QuickConvertOptions(
    val startMs: Long = 0L,
    val durationMs: Long = 3_000L,
    val gifMaxDimension: Int = 360,
    val gifFps: Int = 10,
    val audioUri: String? = null,
    val audioStartMs: Long = 0L,
    val audioDurationMs: Long = 15_000L,
    val motionKeyPhotoPosition: MotionKeyPhotoPosition = MotionKeyPhotoPosition.MIDDLE,
    val motionKeyPhotoOffsetMs: Long? = null,
    val enableLivePhotoTransition: Boolean = true,
    val slideshowImageUris: List<String> = emptyList(),
    val slideshowAspectMode: SlideshowAspectMode = SlideshowAspectMode.AUTO,
    val slideshowTransition: SlideshowTransition = SlideshowTransition.CROSSFADE,
)

data class SavedAudioPickItem(
    val mediaUri: String,
    val title: String,
    val durationMs: Long = 0L,
    val sourceUrl: String? = null,
    val thumbnailUri: String? = null,
)

data class QuickConvertResult(
    val savedUri: Uri,
    val fileName: String,
    val isVideo: Boolean,
    val fileSizeBytes: Long,
)

/**
 * Mesin konversi media ringan lokal (0 MB library eksternal) menggunakan API native Android
 * (`MediaExtractor`, `MediaMuxer`, `MediaMetadataRetriever`, `Bitmap`), [AudioExtractor],
 * [MotionPhotoMuxer], dan [AnimatedGifEncoder].
 */
object QuickMediaConverter {

    private const val MAX_GIF_DURATION_MS = 10_000L
    private const val MIN_CLIP_DURATION_MS = 1_500L
    private const val MAX_MOTION_DURATION_MS = 60_000L
    private val TIKTOK_URL_REGEX = Regex(
        """https?://(?:www\.|m\.|vt\.|vm\.)?tiktok\.com/[^\s"'<>]+""",
        RegexOption.IGNORE_CASE,
    )
    private val YOUTUBE_ID_REGEX = Regex(
        """(?:youtube\.com/watch\?[^#\s]*v=|youtu\.be/|music\.youtube\.com/watch\?[^#\s]*v=)([A-Za-z0-9_-]{11})""",
        RegexOption.IGNORE_CASE,
    )

    /** Mengekstrak tautan TikTok pertama dari teks/input pengguna (mendukung teks bagikan TikTok). */
    fun extractFirstTikTokUrl(rawInput: String): String? {
        return TIKTOK_URL_REGEX.find(rawInput.trim())?.value
            ?.trimEnd('.', ',', ')', ']', '>', '"', '\'')
    }

    /** Mengekstrak 11-karakter YouTube video ID dari URL YouTube / YouTube Music. */
    fun extractYouTubeVideoId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return YOUTUBE_ID_REGEX.find(url)?.groupValues?.getOrNull(1)
    }

    /**
     * Mem-parsing input waktu menuju detik tertentu menjadi milidetik:
     * - `"45"` atau `"45.5"` -> `45_000L` / `45_500L`
     * - `"1:23"` atau `"01:23"` -> `83_000L`
     * - `"1:02:03"` -> `3_723_000L`
     */
    fun parseTimestampInputToMs(rawInput: String): Long? {
        val cleaned = rawInput.trim()
        if (cleaned.isEmpty()) return null
        if (!cleaned.contains(':')) {
            val sec = cleaned.replace(',', '.').toDoubleOrNull() ?: return null
            if (sec.isNaN() || sec.isInfinite() || sec < 0.0) return null
            return (sec * 1000.0).toLong()
        }
        val parts = cleaned.split(':')
        if (parts.size !in 2..3) return null
        return try {
            if (parts.size == 2) {
                val mins = parts[0].trim().toLong()
                val secs = parts[1].trim().replace(',', '.').toDouble()
                if (mins < 0L || secs < 0.0 || secs >= 60.0) return null
                mins * 60_000L + (secs * 1000.0).toLong()
            } else {
                val hours = parts[0].trim().toLong()
                val mins = parts[1].trim().toLong()
                val secs = parts[2].trim().replace(',', '.').toDouble()
                if (hours < 0L || mins !in 0L..59L || secs < 0.0 || secs >= 60.0) return null
                hours * 3_600_000L + mins * 60_000L + (secs * 1000.0).toLong()
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Memeriksa metadata dasar media (durasi, dimensi, apakah Motion Photo) secara cepat di IO thread.
     */
    suspend fun probeMedia(
        context: Context,
        mediaUri: String,
        fileName: String,
        isVideoHint: Boolean,
    ): QuickConvertMediaProbe = withContext(Dispatchers.IO) {
        val mime = DownloadFormatUtils.resolveMimeType(fileName, isVideoHint)
        val isAudio = !isVideoHint && mime.startsWith("audio/")
        val isVideo = isVideoHint || mime.startsWith("video/")
        val isImage = !isVideo && !isAudio

        if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                setRetrieverDataSource(context, retriever, mediaUri)
                val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                QuickConvertMediaProbe(
                    durationMs = dur,
                    width = w,
                    height = h,
                    isVideo = true,
                    isImage = false,
                    isMotionPhoto = false,
                )
            } catch (_: Exception) {
                QuickConvertMediaProbe(isVideo = true)
            } finally {
                runCatching { retriever.release() }
            }
        } else if (isImage) {
            val motionFile = MotionPhotoMuxer.extractMotionVideoToCache(context, mediaUri)
            var width = 0
            var height = 0
            runCatching {
                openUriStream(context, mediaUri)?.use { stream ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, bounds)
                    width = bounds.outWidth.coerceAtLeast(0)
                    height = bounds.outHeight.coerceAtLeast(0)
                }
            }
            QuickConvertMediaProbe(
                width = width,
                height = height,
                isVideo = false,
                isImage = true,
                isAudio = false,
                isMotionPhoto = motionFile != null,
            )
        } else if (isAudio) {
            val dur = probeAudioDurationMs(context, mediaUri)
            QuickConvertMediaProbe(
                durationMs = dur,
                isVideo = false,
                isImage = false,
                isAudio = true,
                isMotionPhoto = false,
            )
        } else {
            QuickConvertMediaProbe()
        }
    }

    /**
     * Mengekstrak thumbnail kecil (hemat RAM) pada stempel waktu [timeMs] untuk pratinjau langsung
     * saat pengguna menggeser slider Foto Sampul Kustom (Key Photo).
     */
    suspend fun extractVideoFramePreview(
        context: Context,
        mediaUri: String,
        timeMs: Long,
        maxDim: Int = 280,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            setRetrieverDataSource(context, retriever, mediaUri)
            val timeUs = timeMs.coerceAtLeast(0L) * 1000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    maxDim,
                    maxDim,
                ) ?: retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    maxDim,
                    maxDim,
                )
            } else {
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return@withContext null
                val longEdge = maxOf(raw.width, raw.height).coerceAtLeast(1)
                if (longEdge <= maxDim) {
                    raw
                } else {
                    val scale = maxDim.toFloat() / longEdge.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * scale).roundToInt().coerceAtLeast(16),
                        (raw.height * scale).roundToInt().coerceAtLeast(16),
                        true,
                    )
                    if (scaled !== raw) raw.recycle()
                    scaled
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Memecahkan URL stream audio langsung (YouTube / YouTube Music / TikTok) untuk pratinjau
     * dengar sebelum pengguna memutuskan mengunduh lagu.
     */
    suspend fun resolveOnlineAudioStreamUrl(
        sourceUrl: String,
        isTikTok: Boolean = false,
    ): Result<Pair<String, Map<String, String>>> = withContext(Dispatchers.IO) {
        runCatching {
            val ttUrl = if (isTikTok) sourceUrl else extractFirstTikTokUrl(sourceUrl)
            if (ttUrl != null) {
                val meta = TikTokScraper().extractAudioMetadata(ttUrl).getOrThrow()
                val stream = meta.audioStreamUrl?.takeIf { it.isNotBlank() }
                    ?: throw IOException("TikTok audio stream unavailable")
                stream to mapOf(
                    "Referer" to "https://www.tiktok.com/",
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
                )
            } else {
                val extracted = YouTubeScraper().extract(sourceUrl).getOrThrow()
                val stream = extracted.audioUrl?.takeIf { it.isNotBlank() }
                    ?: extracted.formatOptions.firstOrNull { !it.isVideo && it.downloadUrl.isNotBlank() }?.downloadUrl
                    ?: extracted.downloadUrls.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: throw IOException("Audio stream unavailable")
                stream to extracted.customHeaders
            }
        }
    }

    suspend fun probeAudioDurationMs(context: Context, audioUri: String): Long = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            setRetrieverDataSource(context, retriever, audioUri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun loadSavedAudioItems(context: Context): List<SavedAudioPickItem> = withContext(Dispatchers.IO) {
        val all = runCatching {
            AppDatabase.getInstance(context).downloadHistoryDao().getAllHistoryList()
        }.getOrDefault(emptyList())
        all.asSequence()
            .filter { entity ->
                entity.status == "COMPLETED" &&
                    entity.mediaUri.isNotBlank() &&
                    (entity.isAudioOnly || DownloadFormatUtils.resolveMimeType(entity.fileName, entity.isVideo).startsWith("audio/"))
            }
            .take(50)
            .map { entity ->
                SavedAudioPickItem(
                    mediaUri = entity.mediaUri,
                    title = entity.fileName.substringBeforeLast('.').ifBlank { entity.fileName },
                    durationMs = 0L,
                    sourceUrl = entity.sourceUrl,
                    thumbnailUri = entity.thumbnailUri,
                )
            }
            .toList()
    }

    /**
     * Mengunduh lagu hasil pencarian YouTube Music menjadi berkas audio offline di `Music/SuzuDownloader`
     * + mencatatnya di Riwayat, atau langsung memakai berkas offline yang sudah ada jika pernah diunduh.
     */
    suspend fun downloadOnlineTrackForConvert(
        context: Context,
        track: MusicSearchResult,
        onProgress: (Float) -> Unit = {},
    ): Result<SavedAudioPickItem> = withContext(Dispatchers.IO) {
        val locCtx = LocaleHelper.getLocalizedContext(context)
        val workDir = File(context.cacheDir, "quick_music_dl_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            onProgress(0.05f)
            // 1. Cek apakah lagu ini sudah tersedia offline di Riwayat SuzuDownloader
            if (track.videoId.isNotBlank()) {
                val existing = loadSavedAudioItems(context).firstOrNull { item ->
                    item.sourceUrl?.contains(track.videoId, ignoreCase = true) == true
                }
                if (existing != null && openUriStream(context, existing.mediaUri)?.use { true } == true) {
                    val dur = probeAudioDurationMs(context, existing.mediaUri)
                    onProgress(1f)
                    return@withContext Result.success(existing.copy(durationMs = dur))
                }
            }

            // 2. Ekstrak stream audio YouTube Music
            val watchUrl = track.watchUrl.ifBlank { "https://music.youtube.com/watch?v=${track.videoId}" }
            val extracted = YouTubeScraper().extract(watchUrl).getOrThrow()
            val audioStreamUrl = extracted.audioUrl?.takeIf { it.isNotBlank() }
                ?: extracted.formatOptions.firstOrNull { !it.isVideo && it.downloadUrl.isNotBlank() }?.downloadUrl
                ?: extracted.downloadUrls.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: throw IOException(locCtx.getString(R.string.convert_music_download_failed))

            onProgress(0.15f)
            coroutineContext.ensureActive()

            val rawTemp = File(workDir, "raw_audio.tmp")
            val engine = MultiThreadDownloadEngine(NetworkClientProvider.defaultClient)
            engine.download(
                url = audioStreamUrl,
                destinationFile = rawTemp,
                maxDirectThreads = 4,
                headers = extracted.customHeaders.takeIf { it.isNotEmpty() },
                onProgress = { downloaded, total, _ ->
                    if (total > 0L) {
                        val frac = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        onProgress(0.15f + frac * 0.65f)
                    }
                },
            )
            if (!rawTemp.exists() || rawTemp.length() < 1024L) {
                throw IOException(locCtx.getString(R.string.convert_music_download_failed))
            }

            coroutineContext.ensureActive()
            onProgress(0.82f)

            // 3. Normalisasi ke .m4a (AAC) agar kompatibel penuh saat dipotong & digabung ke MP4
            val (_, fmt) = AudioExtractor.getAudioTrackInfo(rawTemp)
            val mime = fmt?.getString(MediaFormat.KEY_MIME).orEmpty()
            val finalAudioFile: File
            val finalExt: String
            val finalMime: String
            if (AudioExtractor.isSupportedMp4AudioMime(mime)) {
                finalAudioFile = rawTemp
                finalExt = "m4a"
                finalMime = "audio/mp4"
            } else {
                val m4aOut = File(workDir, "normalized_audio.m4a")
                AudioExtractor.extractAudio(rawTemp, m4aOut).getOrThrow()
                finalAudioFile = m4aOut
                finalExt = "m4a"
                finalMime = "audio/mp4"
            }

            val rawLabel = if (track.artist.isNotBlank() && !track.title.contains(track.artist, ignoreCase = true)) {
                "${track.artist} - ${track.title}"
            } else {
                track.title
            }
            val safeName = DirectLinkScraper.sanitizeFileName(rawLabel).ifBlank { "Suzu_Music_${track.videoId}" }
            val displayName = "${safeName.take(80)}.$finalExt"
            val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)
            val savedUri = MediaStoreManager(context).saveDownloadedMedia(
                tempFile = finalAudioFile,
                displayName = displayName,
                isVideo = false,
                customFolderUri = customFolderUri,
                customMimeType = finalMime,
                platform = "YouTube",
                sourceUrl = watchUrl,
            ) ?: throw IOException(locCtx.getString(R.string.convert_error_save_failed))

            val sizeBytes = finalAudioFile.length()
            val durMs = probeAudioDurationMs(context, savedUri.toString())
                .takeIf { it > 0L } ?: ((track.durationSec ?: 0) * 1000L)

            val entity = DownloadHistoryEntity(
                fileName = displayName,
                platform = "YouTube",
                thumbnailUri = track.thumbnailUrl ?: savedUri.toString(),
                mediaUri = savedUri.toString(),
                isVideo = false,
                timestamp = System.currentTimeMillis(),
                status = "COMPLETED",
                sourceUrl = watchUrl,
                isAudioOnly = true,
                downloadedBytes = sizeBytes,
                totalBytes = sizeBytes,
                isVault = false,
            )
            runCatching {
                AppDatabase.getInstance(context).downloadHistoryDao().insert(entity)
            }

            onProgress(1f)
            Result.success(
                SavedAudioPickItem(
                    mediaUri = savedUri.toString(),
                    title = rawLabel,
                    durationMs = durMs,
                    sourceUrl = watchUrl,
                    thumbnailUri = track.thumbnailUrl,
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    /**
     * Mengunduh audio/sound dari tautan TikTok (video, foto, atau halaman `/music/`) menjadi
     * berkas audio offline di `Music/SuzuDownloader` + Riwayat agar siap digabung ke foto.
     */
    suspend fun downloadTikTokAudioForConvert(
        context: Context,
        meta: TikTokScraper.TikTokAudioMetadata,
        onProgress: (Float) -> Unit = {},
    ): Result<SavedAudioPickItem> = withContext(Dispatchers.IO) {
        val locCtx = LocaleHelper.getLocalizedContext(context)
        val workDir = File(context.cacheDir, "quick_tiktok_audio_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            onProgress(0.05f)
            val savedList = loadSavedAudioItems(context)
            val existing = savedList.firstOrNull { item ->
                val url = item.sourceUrl.orEmpty()
                url.equals(meta.sourceUrl, ignoreCase = true) ||
                    (!meta.soundId.isNullOrBlank() && url.contains(meta.soundId, ignoreCase = true))
            }
            if (existing != null && openUriStream(context, existing.mediaUri)?.use { true } == true) {
                val dur = probeAudioDurationMs(context, existing.mediaUri)
                onProgress(1f)
                return@withContext Result.success(existing.copy(durationMs = dur))
            }

            val streamUrl = meta.audioStreamUrl?.takeIf { it.isNotBlank() }
                ?: TikTokScraper().extractAudioMetadata(meta.sourceUrl).getOrNull()?.audioStreamUrl
                ?: throw IOException(locCtx.getString(R.string.convert_music_download_failed))

            onProgress(0.15f)
            coroutineContext.ensureActive()

            val rawTemp = File(workDir, "tiktok_audio.tmp")
            val engine = MultiThreadDownloadEngine(NetworkClientProvider.defaultClient)
            engine.download(
                url = streamUrl,
                destinationFile = rawTemp,
                maxDirectThreads = 4,
                headers = mapOf(
                    "Referer" to "https://www.tiktok.com/",
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
                ),
                onProgress = { downloaded, total, _ ->
                    if (total > 0L) {
                        val frac = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        onProgress(0.15f + frac * 0.65f)
                    }
                },
            )
            if (!rawTemp.exists() || rawTemp.length() < 1024L) {
                throw IOException(locCtx.getString(R.string.convert_music_download_failed))
            }

            coroutineContext.ensureActive()
            onProgress(0.82f)

            val (_, fmt) = AudioExtractor.getAudioTrackInfo(rawTemp)
            val mime = fmt?.getString(MediaFormat.KEY_MIME).orEmpty()
            val finalAudioFile: File
            val finalExt: String
            val finalMime: String
            if (AudioExtractor.isSupportedMp4AudioMime(mime)) {
                finalAudioFile = rawTemp
                finalExt = "m4a"
                finalMime = "audio/mp4"
            } else {
                val m4aOut = File(workDir, "normalized_tiktok.m4a")
                val normOk = AudioExtractor.extractAudio(rawTemp, m4aOut).isSuccess &&
                    m4aOut.exists() && m4aOut.length() > 1024L
                if (normOk) {
                    finalAudioFile = m4aOut
                    finalExt = "m4a"
                    finalMime = "audio/mp4"
                } else {
                    finalAudioFile = rawTemp
                    finalExt = "mp3"
                    finalMime = "audio/mpeg"
                }
            }

            val rawLabel = if (meta.artist.isNotBlank() &&
                !meta.artist.equals("TikTok", ignoreCase = true) &&
                !meta.title.contains(meta.artist, ignoreCase = true)
            ) {
                "${meta.artist} - ${meta.title}"
            } else {
                meta.title.ifBlank { "TikTok Sound" }
            }
            val safeName = DirectLinkScraper.sanitizeFileName(rawLabel).ifBlank { "Suzu_TikTok_Sound" }
            val displayName = "${safeName.take(80)}.$finalExt"
            val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)
            val savedUri = MediaStoreManager(context).saveDownloadedMedia(
                tempFile = finalAudioFile,
                displayName = displayName,
                isVideo = false,
                customFolderUri = customFolderUri,
                customMimeType = finalMime,
                platform = "TikTok",
                sourceUrl = meta.sourceUrl,
            ) ?: throw IOException(locCtx.getString(R.string.convert_error_save_failed))

            val sizeBytes = finalAudioFile.length()
            val durMs = probeAudioDurationMs(context, savedUri.toString())
                .takeIf { it > 0L } ?: ((meta.durationSec ?: 0) * 1000L)

            val entity = DownloadHistoryEntity(
                fileName = displayName,
                platform = "TikTok",
                thumbnailUri = meta.thumbnailUrl ?: savedUri.toString(),
                mediaUri = savedUri.toString(),
                isVideo = false,
                timestamp = System.currentTimeMillis(),
                status = "COMPLETED",
                sourceUrl = meta.sourceUrl,
                isAudioOnly = true,
                downloadedBytes = sizeBytes,
                totalBytes = sizeBytes,
                isVault = false,
            )
            runCatching {
                AppDatabase.getInstance(context).downloadHistoryDao().insert(entity)
            }

            onProgress(1f)
            Result.success(
                SavedAudioPickItem(
                    mediaUri = savedUri.toString(),
                    title = rawLabel,
                    durationMs = durMs,
                    sourceUrl = meta.sourceUrl,
                    thumbnailUri = meta.thumbnailUrl,
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    /**
     * Menggunakan lagu dari Smart Radio (Disukai / Playlist Tersimpan): langsung memakai file lokal
     * jika sudah tersedia offline, atau mengunduhnya dulu (YouTube / TikTok) jika masih online.
     */
    suspend fun downloadAudioQueueItemForConvert(
        context: Context,
        item: AudioQueueItem,
        onProgress: (Float) -> Unit = {},
    ): Result<SavedAudioPickItem> = withContext(Dispatchers.IO) {
        try {
            val local = item.localUri?.takeIf { it.isNotBlank() }
            if (local != null && openUriStream(context, local)?.use { true } == true) {
                val dur = probeAudioDurationMs(context, local)
                    .takeIf { it > 0L } ?: ((item.durationSec ?: 0) * 1000L)
                onProgress(1f)
                return@withContext Result.success(
                    SavedAudioPickItem(
                        mediaUri = local,
                        title = item.displayTitle,
                        durationMs = dur,
                        sourceUrl = item.sourceUrl,
                        thumbnailUri = item.thumbnailUrl,
                    )
                )
            }

            val tiktokUrl = extractFirstTikTokUrl(item.sourceUrl)
            if (tiktokUrl != null) {
                onProgress(0.08f)
                val meta = TikTokScraper().extractAudioMetadata(tiktokUrl).getOrThrow()
                return@withContext downloadTikTokAudioForConvert(context, meta, onProgress)
            }

            val ytId = extractYouTubeVideoId(item.sourceUrl).orEmpty()
            val track = MusicSearchResult(
                videoId = ytId,
                title = item.title,
                artist = item.artist,
                durationSec = item.durationSec,
                thumbnailUrl = item.thumbnailUrl,
                watchUrl = item.sourceUrl,
            )
            downloadOnlineTrackForConvert(context, track, onProgress)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Menjalankan konversi sesuai [action], menyimpan hasil ke Galeri / folder SAF pengguna,
     * dan mencatatnya ke Riwayat unduhan agar dapat langsung dibuka & dibagikan.
     */
    suspend fun convertAndSave(
        context: Context,
        sourceUri: String,
        sourceFileName: String,
        sourceUrl: String?,
        platform: String?,
        action: QuickConvertAction,
        options: QuickConvertOptions = QuickConvertOptions(),
        onProgress: (Float) -> Unit = {},
    ): Result<QuickConvertResult> = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "quick_convert_${System.currentTimeMillis()}").apply { mkdirs() }
        val locCtx = LocaleHelper.getLocalizedContext(context)
        try {
            onProgress(0.05f)
            val baseStem = sourceFileName.substringBeforeLast('.')
                .removeSuffix("_MP")
                .ifBlank { "Suzu_Media" }
            val timestampTag = (System.currentTimeMillis() / 1000L) % 100000L

            val (outputFile, outputFileName, outputIsVideo, outputMime) = when (action) {
                QuickConvertAction.VIDEO_TO_MOTION_PHOTO -> {
                    val srcFile = stageSourceToFile(context, sourceUri, File(workDir, "src_video.mp4"))
                        ?: throw IOException(locCtx.getString(R.string.convert_error_read_source))
                    onProgress(0.20f)
                    val outFile = File(workDir, "motion_out.jpg")
                    convertVideoToMotionPhoto(
                        sourceVideo = srcFile,
                        outputFile = outFile,
                        workDir = workDir,
                        startMs = options.startMs.coerceAtLeast(0L),
                        durationMs = options.durationMs.coerceIn(MIN_CLIP_DURATION_MS, MAX_MOTION_DURATION_MS),
                        keyPhotoPosition = options.motionKeyPhotoPosition,
                        keyPhotoOffsetMs = options.motionKeyPhotoOffsetMs,
                        enableLivePhotoTransition = options.enableLivePhotoTransition,
                        onProgress = { p -> onProgress(0.20f + p * 0.70f) },
                    )
                    Quad(outFile, "${baseStem}_${timestampTag}_MP.jpg", false, "image/jpeg")
                }

                QuickConvertAction.VIDEO_TO_GIF -> {
                    val outFile = File(workDir, "gif_out.gif")
                    convertVideoToGif(
                        context = context,
                        sourceUri = sourceUri,
                        outputFile = outFile,
                        startMs = options.startMs.coerceAtLeast(0L),
                        durationMs = options.durationMs.coerceIn(MIN_CLIP_DURATION_MS, MAX_GIF_DURATION_MS),
                        maxDim = options.gifMaxDimension.coerceIn(240, 540),
                        fps = options.gifFps.coerceIn(6, 15),
                        onProgress = { p -> onProgress(0.10f + p * 0.80f) },
                    )
                    Quad(outFile, "${baseStem}_${timestampTag}.gif", false, "image/gif")
                }

                QuickConvertAction.VIDEO_TO_AUDIO -> {
                    val srcFile = stageSourceToFile(context, sourceUri, File(workDir, "src_video.mp4"))
                        ?: throw IOException(locCtx.getString(R.string.convert_error_read_source))
                    onProgress(0.25f)
                    val (_, fmt) = AudioExtractor.getAudioTrackInfo(srcFile)
                    val audioMime = fmt?.getString(MediaFormat.KEY_MIME).orEmpty()
                    val useOggOpus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        audioMime.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, ignoreCase = true)
                    val ext = if (useOggOpus) "ogg" else "m4a"
                    val targetMime = if (useOggOpus) "audio/ogg" else "audio/mp4"
                    val outFile = File(workDir, "audio_out.$ext")
                    AudioExtractor.extractAudio(srcFile, outFile).getOrThrow()
                    onProgress(0.90f)
                    Quad(outFile, "${baseStem}_${timestampTag}.$ext", false, targetMime)
                }

                QuickConvertAction.MOTION_PHOTO_TO_MP4 -> {
                    val cachedMp4 = MotionPhotoMuxer.extractMotionVideoToCache(context, sourceUri)
                        ?: throw IOException(locCtx.getString(R.string.convert_error_not_motion_photo))
                    onProgress(0.50f)
                    val outFile = File(workDir, "motion_clip.mp4")
                    cachedMp4.copyTo(outFile, overwrite = true)
                    onProgress(0.90f)
                    Quad(outFile, "${baseStem}_Live_${timestampTag}.mp4", true, "video/mp4")
                }

                QuickConvertAction.MOTION_PHOTO_TO_STILL_JPG -> {
                    val outFile = File(workDir, "still_photo.jpg")
                    convertMotionPhotoToStillJpg(context, sourceUri, outFile)
                    onProgress(0.90f)
                    Quad(outFile, "${baseStem}_Still_${timestampTag}.jpg", false, "image/jpeg")
                }

                QuickConvertAction.IMAGE_WITH_MUSIC_TO_MP4 -> {
                    val audioUri = options.audioUri?.takeIf { it.isNotBlank() }
                        ?: throw IOException(locCtx.getString(R.string.convert_music_required))
                    val rawImageUris = options.slideshowImageUris
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .take(25)
                        .ifEmpty { listOf(sourceUri) }
                    val stagedImages = rawImageUris.mapIndexedNotNull { idx, uriStr ->
                        stageSourceToFile(context, uriStr, File(workDir, "src_photo_$idx.img"))
                    }
                    if (stagedImages.isEmpty()) {
                        throw IOException(locCtx.getString(R.string.convert_error_read_source))
                    }
                    val stagedAudio = stageSourceToFile(context, audioUri, File(workDir, "src_audio.bin"))
                        ?: throw IOException(locCtx.getString(R.string.convert_error_read_source))
                    onProgress(0.15f)
                    val outFile = File(workDir, "photo_music_out.mp4")
                    if (stagedImages.size >= 2) {
                        PhotoMusicVideoEncoder.composeSlideshowAndAudioToMp4(
                            imageFiles = stagedImages,
                            sourceAudio = stagedAudio,
                            outputMp4 = outFile,
                            workDir = workDir,
                            audioStartMs = options.audioStartMs.coerceAtLeast(0L),
                            durationMs = options.audioDurationMs.coerceIn(2_000L, 180_000L),
                            aspectMode = options.slideshowAspectMode,
                            transition = options.slideshowTransition,
                            onProgress = { p -> onProgress(0.15f + p * 0.78f) },
                        ).getOrThrow()
                        Quad(outFile, "${baseStem}_Slideshow_${timestampTag}.mp4", true, "video/mp4")
                    } else {
                        PhotoMusicVideoEncoder.composePhotoAndAudioToMp4(
                            imageFile = stagedImages.first(),
                            sourceAudio = stagedAudio,
                            outputMp4 = outFile,
                            workDir = workDir,
                            audioStartMs = options.audioStartMs.coerceAtLeast(0L),
                            durationMs = options.audioDurationMs.coerceIn(2_000L, 180_000L),
                            onProgress = { p -> onProgress(0.15f + p * 0.78f) },
                        ).getOrThrow()
                        Quad(outFile, "${baseStem}_Music_${timestampTag}.mp4", true, "video/mp4")
                    }
                }

                QuickConvertAction.AUDIO_TRIM -> {
                    val stagedAudio = stageSourceToFile(context, sourceUri, File(workDir, "src_audio_trim.bin"))
                        ?: throw IOException(locCtx.getString(R.string.convert_error_read_source))
                    onProgress(0.15f)
                    val outFile = File(workDir, "trimmed_audio.m4a")
                    PhotoMusicVideoEncoder.trimAudioToM4a(
                        sourceAudio = stagedAudio,
                        outputM4a = outFile,
                        startMs = options.startMs.coerceAtLeast(0L),
                        durationMs = options.durationMs.coerceIn(2_000L, 600_000L),
                        onProgress = { p -> onProgress(0.15f + p * 0.78f) },
                    ).getOrThrow()
                    Quad(outFile, "${baseStem}_Trim_${timestampTag}.m4a", false, "audio/mp4")
                }

                QuickConvertAction.IMAGE_TO_JPG,
                QuickConvertAction.IMAGE_TO_PNG,
                QuickConvertAction.IMAGE_TO_WEBP -> {
                    val (ext, mime, format) = when (action) {
                        QuickConvertAction.IMAGE_TO_PNG -> Triple("png", "image/png", Bitmap.CompressFormat.PNG)
                        QuickConvertAction.IMAGE_TO_WEBP -> Triple(
                            "webp",
                            "image/webp",
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                Bitmap.CompressFormat.WEBP_LOSSY
                            } else {
                                @Suppress("DEPRECATION")
                                Bitmap.CompressFormat.WEBP
                            },
                        )
                        else -> Triple("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG)
                    }
                    val outFile = File(workDir, "img_out.$ext")
                    convertImageFormat(context, sourceUri, outFile, format, quality = 92)
                    onProgress(0.90f)
                    Quad(outFile, "${baseStem}_${timestampTag}.$ext", false, mime)
                }
            }

            if (!outputFile.exists() || outputFile.length() == 0L) {
                throw IOException(locCtx.getString(R.string.convert_error_generic))
            }

            onProgress(0.95f)
            val customFolderUri = UserPreferencesRepository.getCustomDownloadFolderUriSync(context)
            val mediaStoreManager = MediaStoreManager(context)
            val savedUri = mediaStoreManager.saveDownloadedMedia(
                tempFile = outputFile,
                displayName = outputFileName,
                isVideo = outputIsVideo,
                customFolderUri = customFolderUri,
                customMimeType = outputMime,
                platform = platform?.takeIf { it.isNotBlank() } ?: "Suzu",
                sourceUrl = sourceUrl,
            ) ?: throw IOException(locCtx.getString(R.string.convert_error_save_failed))

            val sizeBytes = outputFile.length()
            val entity = DownloadHistoryEntity(
                fileName = outputFileName,
                platform = platform?.takeIf { it.isNotBlank() } ?: "Lokal",
                thumbnailUri = savedUri.toString(),
                mediaUri = savedUri.toString(),
                isVideo = outputIsVideo,
                timestamp = System.currentTimeMillis(),
                status = "COMPLETED",
                sourceUrl = sourceUrl,
                isAudioOnly = action == QuickConvertAction.VIDEO_TO_AUDIO || action == QuickConvertAction.AUDIO_TRIM,
                downloadedBytes = sizeBytes,
                totalBytes = sizeBytes,
                isVault = false,
            )
            runCatching {
                AppDatabase.getInstance(context).downloadHistoryDao().insert(entity)
            }

            onProgress(1f)
            Result.success(
                QuickConvertResult(
                    savedUri = savedUri,
                    fileName = outputFileName,
                    isVideo = outputIsVideo,
                    fileSizeBytes = sizeBytes,
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private suspend fun convertVideoToMotionPhoto(
        sourceVideo: File,
        outputFile: File,
        workDir: File,
        startMs: Long,
        durationMs: Long,
        keyPhotoPosition: MotionKeyPhotoPosition = MotionKeyPhotoPosition.MIDDLE,
        keyPhotoOffsetMs: Long? = null,
        enableLivePhotoTransition: Boolean = true,
        onProgress: (Float) -> Unit,
    ) {
        coroutineContext.ensureActive()
        val retriever = MediaMetadataRetriever()
        val videoTotalDurMs: Long
        val coverOffsetInClipMs: Long
        val absoluteCoverMs: Long
        val coverFile = File(workDir, "cover.jpg")
        var coverBitmap: Bitmap? = null
        try {
            try {
                retriever.setDataSource(sourceVideo.absolutePath)
                videoTotalDurMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L

                val effectiveClipDurMs = if (videoTotalDurMs > 0L) {
                    minOf(durationMs, (videoTotalDurMs - startMs).coerceAtLeast(500L))
                } else {
                    durationMs
                }
                coverOffsetInClipMs = if (keyPhotoOffsetMs != null) {
                    keyPhotoOffsetMs.coerceIn(0L, (effectiveClipDurMs - 80L).coerceAtLeast(0L))
                } else {
                    when (keyPhotoPosition) {
                        MotionKeyPhotoPosition.START -> 0L
                        MotionKeyPhotoPosition.MIDDLE -> (effectiveClipDurMs / 2L).coerceAtLeast(0L)
                        MotionKeyPhotoPosition.END -> (effectiveClipDurMs - 120L).coerceAtLeast(0L)
                    }
                }
                absoluteCoverMs = (startMs + coverOffsetInClipMs)
                    .let { if (videoTotalDurMs > 0L) it.coerceIn(0L, (videoTotalDurMs - 80L).coerceAtLeast(0L)) else it }
                val frameTimeUs = absoluteCoverMs * 1000L
                val bmp = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: throw IOException("Unable to capture cover frame from video")
                coverBitmap = bmp
                FileOutputStream(coverFile).use { fos ->
                    if (!bmp.compress(Bitmap.CompressFormat.JPEG, 94, fos)) {
                        throw IOException("Failed to encode cover JPEG")
                    }
                }
            } finally {
                runCatching { retriever.release() }
            }

            onProgress(0.25f)
            coroutineContext.ensureActive()

            val endMs = (startMs + durationMs).let {
                if (videoTotalDurMs > 0L) minOf(it, videoTotalDurMs) else it
            }
            val clipFile = File(workDir, "trimmed_clip.mp4")
            var presentationTimestampUs = coverOffsetInClipMs * 1000L

            val mp4ToEmbed: File = if (enableLivePhotoTransition) {
                val gpuClip = File(workDir, "live_transition_clip.mp4")
                val gpuRes = MotionPhotoLiveTransitionEncoder.encodeWithCoverTransition(
                    sourceVideo = sourceVideo,
                    coverBitmapDisplay = coverBitmap,
                    outputMp4 = gpuClip,
                    startUs = startMs * 1000L,
                    endUs = endMs * 1000L,
                    onProgress = { p -> onProgress(0.25f + p * 0.60f) },
                )
                if (gpuRes.success && gpuClip.exists() && gpuClip.length() > 1024L) {
                    val absCoverUs = absoluteCoverMs * 1000L
                    presentationTimestampUs = (absCoverUs - gpuRes.actualStartUs)
                        .coerceIn(0L, gpuRes.encodedDurationUs.coerceAtLeast(0L))
                    gpuClip
                } else {
                    // Fallback aman ke pemotongan lossless bila hardware encoder perangkat menolak format sumber
                    val needsTrim = videoTotalDurMs <= 0L ||
                        startMs > 250L ||
                        videoTotalDurMs > (startMs + durationMs + 400L)
                    if (needsTrim) {
                        val trimRes = trimMp4LosslessWithMeta(sourceVideo, clipFile, startMs * 1000L, endMs * 1000L)
                        if (trimRes.success && clipFile.exists() && clipFile.length() > 1024L) {
                            presentationTimestampUs = (absoluteCoverMs * 1000L - trimRes.actualStartUs).coerceAtLeast(0L)
                            clipFile
                        } else {
                            sourceVideo
                        }
                    } else {
                        sourceVideo
                    }
                }
            } else {
                val needsTrim = videoTotalDurMs <= 0L ||
                    startMs > 250L ||
                    videoTotalDurMs > (startMs + durationMs + 400L)
                if (needsTrim) {
                    val trimRes = trimMp4LosslessWithMeta(sourceVideo, clipFile, startMs * 1000L, endMs * 1000L)
                    if (trimRes.success && clipFile.exists() && clipFile.length() > 1024L) {
                        presentationTimestampUs = (absoluteCoverMs * 1000L - trimRes.actualStartUs).coerceAtLeast(0L)
                        clipFile
                    } else {
                        sourceVideo
                    }
                } else {
                    sourceVideo
                }
            }

            onProgress(0.88f)
            coroutineContext.ensureActive()

            val muxed = MotionPhotoMuxer.muxIntoMotionPhoto(
                imageFile = coverFile,
                videoFile = mp4ToEmbed,
                outputFile = outputFile,
                presentationTimestampUs = presentationTimestampUs,
            )
            if (!muxed) {
                throw IOException("Failed to mux Android Motion Photo")
            }
            onProgress(1f)
        } finally {
            runCatching { coverBitmap?.recycle() }
        }
    }

    private data class LosslessTrimResult(
        val success: Boolean,
        val actualStartUs: Long = 0L,
    )

    /**
     * Memotong klip MP4 secara lossless (tanpa re-encode video/audio) menggunakan `MediaExtractor` + `MediaMuxer`.
     */
    private fun trimMp4LosslessWithMeta(
        sourceFile: File,
        destFile: File,
        startUs: Long,
        endUs: Long,
    ): LosslessTrimResult {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            muxer = MediaMuxer(destFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            // Pertahankan rotasi video jika ada
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(sourceFile.absolutePath)
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull()
                if (rot != null && rot in setOf(0, 90, 180, 270)) {
                    muxer.setOrientationHint(rot)
                }
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }

            val trackMap = mutableMapOf<Int, Int>()
            val isVideoTrackBySrc = mutableMapOf<Int, Boolean>()
            var maxBufferSize = 512 * 1024
            var hasVideoTrack = false
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                val isVid = mime.startsWith("video/")
                val supported = isVid ||
                    (mime.startsWith("audio/") && AudioExtractor.isSupportedMp4AudioMime(mime))
                if (supported) {
                    val dstTrack = runCatching { muxer.addTrack(format) }.getOrNull() ?: continue
                    trackMap[i] = dstTrack
                    isVideoTrackBySrc[i] = isVid
                    extractor.selectTrack(i)
                    if (isVid) hasVideoTrack = true
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        runCatching {
                            maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    }
                }
            }
            if (!hasVideoTrack || trackMap.isEmpty()) return LosslessTrimResult(false)

            muxer.start()
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            val buffer = ByteBuffer.allocate(maxBufferSize.coerceIn(256 * 1024, 4 * 1024 * 1024))
            val info = MediaCodec.BufferInfo()
            var basePtsUs: Long? = null
            val lastAudioPtsByTrack = mutableMapOf<Int, Long>()
            val finishedTracks = mutableSetOf<Int>()
            var samplesWritten = 0

            while (true) {
                val trackIdx = extractor.sampleTrackIndex
                if (trackIdx < 0) break
                val dstTrack = trackMap[trackIdx]
                if (dstTrack == null || trackIdx in finishedTracks) {
                    if (!extractor.advance()) break
                    continue
                }
                val rawPtsUs = extractor.sampleTime
                // Jangan break pada PTS negatif (AAC priming/edit-list MP4 TikTok/IG sering -21ms!)
                val ptsUs = if (rawPtsUs < 0L) 0L else rawPtsUs
                if (endUs > 0L && ptsUs > endUs) {
                    finishedTracks.add(trackIdx)
                    if (finishedTracks.size >= trackMap.size) break
                    if (!extractor.advance()) break
                    continue
                }
                info.offset = 0
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                if (basePtsUs == null) basePtsUs = ptsUs
                val shifted = (ptsUs - basePtsUs).coerceAtLeast(0L)
                val safePts = if (isVideoTrackBySrc[trackIdx] == true) {
                    // Pertahankan PTS asli (termasuk urutan B-frame video)
                    shifted
                } else {
                    val prev = lastAudioPtsByTrack[dstTrack] ?: -1L
                    val mono = if (shifted <= prev) prev + 1L else shifted
                    lastAudioPtsByTrack[dstTrack] = mono
                    mono
                }
                info.presentationTimeUs = safePts
                info.flags = AudioExtractor.mapExtractorFlagsToBufferFlags(extractor.sampleFlags)
                muxer.writeSampleData(dstTrack, buffer, info)
                samplesWritten++
                if (!extractor.advance()) break
            }
            muxer.stop()
            LosslessTrimResult(success = samplesWritten > 0, actualStartUs = basePtsUs ?: startUs)
        } catch (_: Exception) {
            destFile.delete()
            LosslessTrimResult(false)
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun convertVideoToGif(
        context: Context,
        sourceUri: String,
        outputFile: File,
        startMs: Long,
        durationMs: Long,
        maxDim: Int,
        fps: Int,
        onProgress: (Float) -> Unit,
    ) {
        val retriever = MediaMetadataRetriever()
        try {
            setRetrieverDataSource(context, retriever, sourceUri)
            val totalDurMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val effectiveStartMs = if (totalDurMs > 0L) startMs.coerceIn(0L, (totalDurMs - 500L).coerceAtLeast(0L)) else startMs
            val effectiveDurMs = if (totalDurMs > 0L) {
                minOf(durationMs, (totalDurMs - effectiveStartMs).coerceAtLeast(500L))
            } else {
                durationMs
            }

            val stepMs = (1000.0 / fps).roundToInt().coerceAtLeast(66)
            val totalFrames = (effectiveDurMs / stepMs).toInt().coerceIn(2, 120)

            // Ambil frame pertama untuk menentukan dimensi output yang proporsional
            val firstFrame = extractScaledFrame(retriever, effectiveStartMs * 1000L, maxDim)
                ?: throw IOException("Unable to read frames from video")
            val gifW = firstFrame.width
            val gifH = firstFrame.height

            FileOutputStream(outputFile).use { fos ->
                val encoder = AnimatedGifEncoder(gifW, gifH, fos)
                val pixelBuf = IntArray(gifW * gifH)
                try {
                    firstFrame.getPixels(pixelBuf, 0, gifW, 0, 0, gifW, gifH)
                    encoder.addFrame(pixelBuf, stepMs)
                } finally {
                    firstFrame.recycle()
                }
                onProgress(1f / totalFrames.toFloat())

                for (i in 1 until totalFrames) {
                    coroutineContext.ensureActive()
                    val tUs = (effectiveStartMs + i.toLong() * stepMs) * 1000L
                    val frame = extractScaledFrame(retriever, tUs, maxDim, targetW = gifW, targetH = gifH)
                    if (frame != null) {
                        try {
                            frame.getPixels(pixelBuf, 0, gifW, 0, 0, gifW, gifH)
                            encoder.addFrame(pixelBuf, stepMs)
                        } finally {
                            frame.recycle()
                        }
                    }
                    onProgress((i + 1).toFloat() / totalFrames.toFloat())
                }
                encoder.finish()
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        maxDim: Int,
        targetW: Int? = null,
        targetH: Int? = null,
    ): Bitmap? {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && targetW != null && targetH != null) {
            runCatching {
                retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
            }.getOrNull()
        } else {
            null
        } ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: return null

        val outW: Int
        val outH: Int
        if (targetW != null && targetH != null) {
            outW = targetW
            outH = targetH
        } else {
            val w = raw.width.coerceAtLeast(1)
            val h = raw.height.coerceAtLeast(1)
            val scale = minOf(1f, maxDim.toFloat() / maxOf(w, h).toFloat())
            outW = (w * scale).roundToInt().coerceAtLeast(16)
            outH = (h * scale).roundToInt().coerceAtLeast(16)
        }

        if (raw.width == outW && raw.height == outH && raw.config == Bitmap.Config.ARGB_8888) {
            return raw
        }
        val scaled = Bitmap.createScaledBitmap(raw, outW, outH, true)
        if (scaled !== raw) raw.recycle()
        return if (scaled.config == Bitmap.Config.ARGB_8888) {
            scaled
        } else {
            val copy = scaled.copy(Bitmap.Config.ARGB_8888, false)
            scaled.recycle()
            copy
        }
    }

    private fun convertMotionPhotoToStillJpg(
        context: Context,
        sourceUri: String,
        outputFile: File,
    ) {
        // Re-encode bersih lewat BitmapFactory agar XMP Motion Photo & ekor MP4 terbuang sempurna
        // dan galeri mengenali berkas sebagai foto statis ringan murni.
        convertImageFormat(context, sourceUri, outputFile, Bitmap.CompressFormat.JPEG, quality = 95)
    }

    private fun convertImageFormat(
        context: Context,
        sourceUri: String,
        outputFile: File,
        format: Bitmap.CompressFormat,
        quality: Int,
    ) {
        val bitmap = openUriStream(context, sourceUri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: throw IOException("Unable to decode source image")
        try {
            FileOutputStream(outputFile).use { fos ->
                if (!bitmap.compress(format, quality, fos)) {
                    throw IOException("Failed to encode image")
                }
                fos.flush()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun setRetrieverDataSource(
        context: Context,
        retriever: MediaMetadataRetriever,
        mediaUri: String,
    ) {
        when {
            mediaUri.startsWith("content://", ignoreCase = true) -> {
                retriever.setDataSource(context, Uri.parse(mediaUri))
            }
            mediaUri.startsWith("file://", ignoreCase = true) -> {
                val path = Uri.parse(mediaUri).path ?: throw IOException("Invalid file URI")
                retriever.setDataSource(path)
            }
            else -> retriever.setDataSource(mediaUri)
        }
    }

    private fun openUriStream(context: Context, mediaUri: String) = when {
        mediaUri.startsWith("content://", ignoreCase = true) -> {
            context.contentResolver.openInputStream(Uri.parse(mediaUri))
        }
        mediaUri.startsWith("file://", ignoreCase = true) -> {
            Uri.parse(mediaUri).path?.let { File(it).takeIf(File::exists)?.inputStream() }
        }
        else -> File(mediaUri).takeIf(File::exists)?.inputStream()
    }

    private fun stageSourceToFile(context: Context, mediaUri: String, targetFile: File): File? {
        if (mediaUri.startsWith("file://", ignoreCase = true)) {
            val f = Uri.parse(mediaUri).path?.let { File(it) }
            if (f != null && f.exists()) return f
        } else if (mediaUri.startsWith("/")) {
            val f = File(mediaUri)
            if (f.exists()) return f
        }
        return try {
            openUriStream(context, mediaUri)?.use { input ->
                FileOutputStream(targetFile).use { fos ->
                    input.copyTo(fos, bufferSize = 64 * 1024)
                    fos.flush()
                }
            } ?: return null
            targetFile.takeIf { it.exists() && it.length() > 0L }
        } catch (_: Exception) {
            null
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
