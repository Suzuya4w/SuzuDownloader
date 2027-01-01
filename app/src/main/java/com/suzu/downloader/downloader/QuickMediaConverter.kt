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
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.roundToInt

enum class QuickConvertAction {
    VIDEO_TRIM,
    VIDEO_COMPRESS,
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
    val fileSizeBytes: Long = 0L,
    val bitrateBps: Int = 0,
    val isVideo: Boolean = false,
    val isImage: Boolean = false,
    val isAudio: Boolean = false,
    val isMotionPhoto: Boolean = false,
    val hasAudio: Boolean? = null,
)

enum class MotionKeyPhotoPosition {
    START,
    MIDDLE,
    END,
}

enum class MotionAudioMode {
    /** Pertahankan audio asli dari video sumber. */
    ORIGINAL,
    /** Buang trek audio (hasil Motion Photo bisu). */
    MUTE,
    /** Ganti audio Motion Photo dengan lagu/audio kustom pilihan. */
    CUSTOM_MUSIC,
}

enum class MotionCoverSource {
    /** Otomatis memindai beberapa frame kandidat di sekitar target dan memilih yang paling tajam. */
    AUTO_SHARPEST,
    /** Pilih frame video secara manual (slider / fine-step per-frame / preview). */
    VIDEO_FRAME,
    /** Pakai foto HD terpisah dari galeri HP sebagai foto sampul & target akhir transisi. */
    CUSTOM_GALLERY_IMAGE,
}

enum class CoverSharpenLevel(
    val amount: Float,
    val noiseThreshold: Int,
) {
    OFF(amount = 0f, noiseThreshold = 0),
    LIGHT(amount = 0.55f, noiseThreshold = 7),
    MEDIUM(amount = 1.05f, noiseThreshold = 6),
    STRONG(amount = 1.65f, noiseThreshold = 5),
}

enum class LivePhotoTransitionPreset(
    val transitionDurationMs: Long,
    val holdDurationMs: Long,
) {
    FAST(transitionDurationMs = 500L, holdDurationMs = 300L),
    NORMAL(transitionDurationMs = 900L, holdDurationMs = 500L),
    CINEMATIC(transitionDurationMs = 1_400L, holdDurationMs = 750L),
    EXTRA_SLOW(transitionDurationMs = 2_000L, holdDurationMs = 1_000L),
}

data class QuickConvertOptions(
    val startMs: Long = 0L,
    val durationMs: Long = 3_000L,
    val gifMaxDimension: Int = 480,
    val gifFps: Int = 15,
    val audioUri: String? = null,
    val audioStartMs: Long = 0L,
    val audioDurationMs: Long = 15_000L,
    val motionKeyPhotoPosition: MotionKeyPhotoPosition = MotionKeyPhotoPosition.MIDDLE,
    val motionKeyPhotoOffsetMs: Long? = null,
    val motionCoverSource: MotionCoverSource = MotionCoverSource.AUTO_SHARPEST,
    val customCoverImageUri: String? = null,
    val coverSharpenLevel: CoverSharpenLevel = CoverSharpenLevel.OFF,
    val enableLivePhotoTransition: Boolean = true,
    val livePhotoTransitionPreset: LivePhotoTransitionPreset = LivePhotoTransitionPreset.NORMAL,
    val livePhotoTransitionStyle: LivePhotoTransitionStyle = LivePhotoTransitionStyle.CRISP_SETTLE,
    val motionAudioMode: MotionAudioMode = MotionAudioMode.ORIGINAL,
    val slideshowImageUris: List<String> = emptyList(),
    val slideshowAspectMode: SlideshowAspectMode = SlideshowAspectMode.AUTO,
    val slideshowTransition: SlideshowTransition = SlideshowTransition.CROSSFADE,
    val videoTrimEndMs: Long? = null,
    val videoTrimMode: VideoTrimMode = VideoTrimMode.FAST_LOSSLESS,
    val videoCompressPreset: VideoCompressPreset = VideoCompressPreset.BALANCED_720P,
    val stripAudio: Boolean = false,
    val sourceBitrateBps: Int = 0,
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
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
                val displayW = if (rot == 90 || rot == 270) h else w
                val displayH = if (rot == 90 || rot == 270) w else h
                val sizeBytes = resolveUriSizeBytes(context, mediaUri)
                val metaBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toIntOrNull() ?: 0
                val effectiveBitrate = when {
                    metaBitrate > 0 -> metaBitrate
                    sizeBytes > 0L && dur > 500L -> ((sizeBytes * 8_000L) / dur).toInt().coerceAtLeast(0)
                    else -> 0
                }
                val hasAudioMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                val hasAudio = if (hasAudioMeta?.equals("yes", ignoreCase = true) == true) {
                    true
                } else {
                    detectHasAudioTrack(context, mediaUri)
                }
                QuickConvertMediaProbe(
                    durationMs = dur,
                    width = displayW,
                    height = displayH,
                    fileSizeBytes = sizeBytes,
                    bitrateBps = effectiveBitrate,
                    isVideo = true,
                    isImage = false,
                    isMotionPhoto = false,
                    hasAudio = hasAudio,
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
        } else {
            val dur = probeAudioDurationMs(context, mediaUri)
            QuickConvertMediaProbe(
                durationMs = dur,
                isVideo = false,
                isImage = false,
                isAudio = true,
                isMotionPhoto = false,
                hasAudio = true,
            )
        }
    }

    /**
     * Scrubber frame persisten yang menahan satu instance [MediaMetadataRetriever] tetap terbuka
     * sehingga geser mikro di UI menampilkan preview hampir instan (~15–30 ms per frame) tanpa
     * berulang kali memanggil `setDataSource`.
     */
    class PersistentVideoFrameScrubber(
        private val context: Context,
        private val mediaUri: String,
    ) {
        private val lock = Any()
        private var retriever: MediaMetadataRetriever? = null
        private var closed = false

        private fun ensureOpenLocked(): MediaMetadataRetriever? {
            if (closed) return null
            retriever?.let { return it }
            return try {
                val r = MediaMetadataRetriever()
                setRetrieverDataSource(context, r, mediaUri)
                retriever = r
                r
            } catch (_: Exception) {
                null
            }
        }

        suspend fun extractFrame(timeMs: Long, maxDim: Int = 320): Bitmap? = withContext(Dispatchers.IO) {
            synchronized(lock) {
                val r = ensureOpenLocked() ?: return@withContext null
                try {
                    val timeUs = timeMs.coerceAtLeast(0L) * 1000L
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, maxDim, maxDim)
                            ?: r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxDim, maxDim)
                    } else {
                        val raw = r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                            ?: r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: return@withContext null
                        val longEdge = maxOf(raw.width, raw.height).coerceAtLeast(1)
                        if (longEdge <= maxDim) {
                            raw
                        } else {
                            val scale = maxDim.toFloat() / longEdge.toFloat()
                            val scaled = raw.scale(
                                (raw.width * scale).roundToInt().coerceAtLeast(16),
                                (raw.height * scale).roundToInt().coerceAtLeast(16),
                            )
                            if (scaled !== raw) raw.recycle()
                            scaled
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }

        fun close() {
            synchronized(lock) {
                closed = true
                runCatching { retriever?.release() }
                retriever = null
            }
        }
    }

    /**
     * Penajaman foto sampul dengan **Adaptive Unsharp Mask (3x3 Gaussian + Noise Threshold)**:
     * - Memperkuat tepi/detail (mata, rambut, teks) menggunakan aritmatika integer fixed-point cepat.
     * - Melewati area halus dengan `|diff| <= noiseThreshold` agar kulit/langit tetap bersih tanpa bintik.
     */
    internal fun applyAdaptiveUnsharpMask(
        srcPixels: IntArray,
        width: Int,
        height: Int,
        amount: Float,
        noiseThreshold: Int,
    ): IntArray {
        if (width < 3 || height < 3 || srcPixels.size < width * height || amount <= 0.01f) {
            return srcPixels.copyOf()
        }
        val out = srcPixels.copyOf()
        val amount256 = (amount * 256f).roundToInt()
        val thr = noiseThreshold.coerceAtLeast(0)

        for (y in 1 until height - 1) {
            val row = y * width
            val rowUp = row - width
            val rowDn = row + width
            for (x in 1 until width - 1) {
                val idx = row + x
                val pC = srcPixels[idx]
                val pL = srcPixels[idx - 1]
                val pR = srcPixels[idx + 1]
                val pT = srcPixels[rowUp + x]
                val pB = srcPixels[rowDn + x]
                val pTL = srcPixels[rowUp + x - 1]
                val pTR = srcPixels[rowUp + x + 1]
                val pBL = srcPixels[rowDn + x - 1]
                val pBR = srcPixels[rowDn + x + 1]

                val a = pC ushr 24

                val rC = (pC shr 16) and 0xFF
                val rBlur = (
                    ((pTL shr 16) and 0xFF) + (((pT shr 16) and 0xFF) shl 1) + ((pTR shr 16) and 0xFF) +
                    (((pL shr 16) and 0xFF) shl 1) + (rC shl 2) + (((pR shr 16) and 0xFF) shl 1) +
                    ((pBL shr 16) and 0xFF) + (((pB shr 16) and 0xFF) shl 1) + ((pBR shr 16) and 0xFF) + 8
                ) shr 4
                val rDiff = rC - rBlur
                val rOut = if (kotlin.math.abs(rDiff) > thr) {
                    (rC + ((rDiff * amount256) shr 8)).coerceIn(0, 255)
                } else rC

                val gC = (pC shr 8) and 0xFF
                val gBlur = (
                    ((pTL shr 8) and 0xFF) + (((pT shr 8) and 0xFF) shl 1) + ((pTR shr 8) and 0xFF) +
                    (((pL shr 8) and 0xFF) shl 1) + (gC shl 2) + (((pR shr 8) and 0xFF) shl 1) +
                    ((pBL shr 8) and 0xFF) + (((pB shr 8) and 0xFF) shl 1) + ((pBR shr 8) and 0xFF) + 8
                ) shr 4
                val gDiff = gC - gBlur
                val gOut = if (kotlin.math.abs(gDiff) > thr) {
                    (gC + ((gDiff * amount256) shr 8)).coerceIn(0, 255)
                } else gC

                val bC = pC and 0xFF
                val bBlur = (
                    (pTL and 0xFF) + ((pT and 0xFF) shl 1) + (pTR and 0xFF) +
                    ((pL and 0xFF) shl 1) + (bC shl 2) + ((pR and 0xFF) shl 1) +
                    (pBL and 0xFF) + ((pB and 0xFF) shl 1) + (pBR and 0xFF) + 8
                ) shr 4
                val bDiff = bC - bBlur
                val bOut = if (kotlin.math.abs(bDiff) > thr) {
                    (bC + ((bDiff * amount256) shr 8)).coerceIn(0, 255)
                } else bC

                out[idx] = (a shl 24) or (rOut shl 16) or (gOut shl 8) or bOut
            }
        }
        return out
    }

    suspend fun sharpenCoverBitmap(
        source: Bitmap,
        level: CoverSharpenLevel,
    ): Bitmap = withContext(Dispatchers.Default) {
        if (level == CoverSharpenLevel.OFF || source.width < 3 || source.height < 3) {
            return@withContext source
        }
        val argb = if (source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }
        try {
            val w = argb.width
            val h = argb.height
            val pixels = IntArray(w * h)
            argb.getPixels(pixels, 0, w, 0, 0, w, h)
            val sharpened = applyAdaptiveUnsharpMask(pixels, w, h, level.amount, level.noiseThreshold)
            createBitmap(w, h).apply {
                setPixels(sharpened, 0, w, 0, 0, w, h)
            }
        } finally {
            if (argb !== source) argb.recycle()
        }
    }

    /**
     * Menghitung skor ketajaman Laplacian variance dari array luma grayscale [w] x [h].
     * Semakin tinggi nilainya, semakin tajam tepi gambar (semakin kecil motion blur).
     */
    internal fun computeLaplacianSharpness(luma: IntArray, w: Int, h: Int): Double {
        if (w < 3 || h < 3 || luma.size < w * h) return 0.0
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val lap = (-4 * luma[idx]) + luma[idx - 1] + luma[idx + 1] + luma[idx - w] + luma[idx + w]
                val d = lap.toDouble()
                sum += d
                sumSq += d * d
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return (sumSq / count) - (mean * mean)
    }

    private fun scoreBitmapSharpness(bmp: Bitmap): Double {
        val maxSample = 96
        val longEdge = maxOf(bmp.width, bmp.height).coerceAtLeast(1)
        val scale = if (longEdge > maxSample) maxSample.toFloat() / longEdge.toFloat() else 1f
        val sw = (bmp.width * scale).roundToInt().coerceAtLeast(8)
        val sh = (bmp.height * scale).roundToInt().coerceAtLeast(8)
        val sampled = if (sw != bmp.width || sh != bmp.height) {
            bmp.scale(sw, sh)
        } else {
            bmp
        }
        return try {
            val pixels = IntArray(sw * sh)
            sampled.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            val luma = IntArray(pixels.size) { i ->
                val p = pixels[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                (r * 77 + g * 150 + b * 29) shr 8
            }
            computeLaplacianSharpness(luma, sw, sh)
        } finally {
            if (sampled !== bmp) sampled.recycle()
        }
    }

    /**
     * Memindai beberapa frame kandidat di sekitar [targetMs] (rentang +/- 360 ms) dan mengembalikan
     * frame dengan ketajaman Laplacian tertinggi agar bebas motion blur.
     */
    private fun extractSharpestFrameNear(
        retriever: MediaMetadataRetriever,
        targetMs: Long,
        minMs: Long,
        maxMs: Long,
    ): Pair<Bitmap, Long>? {
        val offsets = longArrayOf(0L, -120L, 120L, -240L, 240L, -360L, 360L)
        val candidatesMs = offsets
            .map { (targetMs + it).coerceIn(minMs, maxMs.coerceAtLeast(minMs)) }
            .distinct()
        var bestBmp: Bitmap? = null
        var bestMs = targetMs.coerceIn(minMs, maxMs.coerceAtLeast(minMs))
        var bestScore = -1.0
        for (candMs in candidatesMs) {
            val bmp = retriever.getFrameAtTime(candMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: continue
            val score = scoreBitmapSharpness(bmp)
            if (bestBmp == null || score > bestScore) {
                bestBmp?.recycle()
                bestBmp = bmp
                bestMs = candMs
                bestScore = score
            } else {
                bmp.recycle()
            }
        }
        if (bestBmp != null) return bestBmp to bestMs
        val fallback = retriever.getFrameAtTime(targetMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: return null
        return fallback to targetMs.coerceAtLeast(0L)
    }

    /**
     * Memuat gambar sampul HD kustom dari URI galeri (menghormati orientasi EXIF & batas 2560px agar hemat RAM).
     */
    suspend fun decodeCustomCoverBitmap(
        context: Context,
        imageUri: String,
        maxDim: Int = 2560,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val parsed = runCatching { imageUri.toUri() }.getOrNull() ?: return@withContext null
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = if (parsed.scheme.equals("file", ignoreCase = true) && !parsed.path.isNullOrBlank()) {
                    android.graphics.ImageDecoder.createSource(File(parsed.path!!))
                } else {
                    android.graphics.ImageDecoder.createSource(context.contentResolver, parsed)
                }
                android.graphics.ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width.coerceAtLeast(1)
                    val h = info.size.height.coerceAtLeast(1)
                    val longEdge = maxOf(w, h)
                    if (longEdge > maxDim) {
                        val scale = maxDim.toFloat() / longEdge.toFloat()
                        decoder.setTargetSize(
                            (w * scale).roundToInt().coerceAtLeast(16),
                            (h * scale).roundToInt().coerceAtLeast(16),
                        )
                    }
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val longEdge = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                var sample = 1
                while (longEdge / (sample * 2) >= maxDim) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, opts) }
            }
        } catch (_: Exception) {
            null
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
                QuickConvertAction.VIDEO_TRIM -> {
                    val srcFile = stageSourceToFile(context, sourceUri, File(workDir, "src_video.mp4"))
                        ?: throw IOException(locCtx.getString(R.string.convert_error_read_source))
                    onProgress(0.15f)
                    coroutineContext.ensureActive()
                    val totalDurMs = probeLocalVideoDurationMs(srcFile)
                    val requestedEndMs = options.videoTrimEndMs
                        ?: (options.startMs.coerceAtLeast(0L) + options.durationMs.coerceAtLeast(1_000L))
                    val (normStartMs, normEndMs) = VideoTranscoder.normalizeTrimRange(
                        startMs = options.startMs,
                        endMs = requestedEndMs,
                        totalDurationMs = totalDurMs,
                        minDurationMs = 1_000L,
                    )
                    val outFile = File(workDir, "trimmed_video.mp4")
                    val startUs = normStartMs * 1000L
                    val endUs = normEndMs * 1000L

                    val trimSucceeded = if (options.videoTrimMode == VideoTrimMode.FAST_LOSSLESS) {
                        val fastRes = trimMp4LosslessWithMeta(
                            sourceFile = srcFile,
                            destFile = outFile,
                            startUs = startUs,
                            endUs = endUs,
                            stripAudio = options.stripAudio,
                        )
                        if (fastRes.success && outFile.exists() && outFile.length() > 1024L) {
                            onProgress(0.90f)
                            true
                        } else {
                            // Fallback otomatis ke GPU transcode jika sumber tidak bisa di-remux langsung (mis. MKV/WebM)
                            outFile.delete()
                            val gpuFallback = VideoTranscoder.transcodeVideo(
                                sourceVideo = srcFile,
                                outputMp4 = outFile,
                                startUs = startUs,
                                endUs = endUs,
                                compressPreset = null,
                                stripAudio = options.stripAudio,
                                sourceBitrateBps = options.sourceBitrateBps,
                                isCancelled = { !coroutineContext.isActive },
                                onProgress = { p -> onProgress(0.18f + p * 0.72f) },
                            )
                            gpuFallback.success && outFile.exists() && outFile.length() > 1024L
                        }
                    } else {
                        val exactRes = VideoTranscoder.transcodeVideo(
                            sourceVideo = srcFile,
                            outputMp4 = outFile,
                            startUs = startUs,
                            endUs = endUs,
                            compressPreset = null,
                            stripAudio = options.stripAudio,
                            sourceBitrateBps = options.sourceBitrateBps,
                            isCancelled = { !coroutineContext.isActive },
                            onProgress = { p -> onProgress(0.15f + p * 0.75f) },
                        )
                        if (!exactRes.success) {
                            throw IOException(exactRes.errorMessage ?: locCtx.getString(R.string.convert_error_generic))
                        }
                        outFile.exists() && outFile.length() > 1024L
                    }
                    if (!trimSucceeded) {
                        throw IOException(locCtx.getString(R.string.convert_error_generic))
                    }
                    Quad(outFile, "${baseStem}_Trim_${timestampTag}.mp4", true, "video/mp4")
                }

                QuickConvertAction.VIDEO_COMPRESS -> {
                    val srcFile = stageSourceToFile(context, sourceUri, File(workDir, "src_video.mp4"))
                        ?: throw IOException(locCtx.getString(R.string.convert_error_read_source))
                    onProgress(0.12f)
                    coroutineContext.ensureActive()
                    val outFile = File(workDir, "compressed_video.mp4")
                    val compRes = VideoTranscoder.transcodeVideo(
                        sourceVideo = srcFile,
                        outputMp4 = outFile,
                        startUs = 0L,
                        endUs = -1L,
                        compressPreset = options.videoCompressPreset,
                        stripAudio = options.stripAudio,
                        sourceBitrateBps = options.sourceBitrateBps,
                        isCancelled = { !coroutineContext.isActive },
                        onProgress = { p -> onProgress(0.12f + p * 0.78f) },
                    )
                    if (!compRes.success || !outFile.exists() || outFile.length() <= 1024L) {
                        throw IOException(compRes.errorMessage ?: locCtx.getString(R.string.convert_error_generic))
                    }
                    Quad(
                        outFile,
                        "${baseStem}_${options.videoCompressPreset.fileSuffix}_${timestampTag}.mp4",
                        true,
                        "video/mp4",
                    )
                }

                QuickConvertAction.VIDEO_TO_MOTION_PHOTO -> {
                    val srcFile = stageSourceToFile(context, sourceUri, File(workDir, "src_video.mp4"))
                        ?: throw IOException(locCtx.getString(R.string.convert_error_read_source))
                    onProgress(0.20f)
                    val outFile = File(workDir, "motion_out.jpg")
                    convertVideoToMotionPhoto(
                        context = context,
                        sourceVideo = srcFile,
                        outputFile = outFile,
                        workDir = workDir,
                        startMs = options.startMs.coerceAtLeast(0L),
                        durationMs = options.durationMs.coerceIn(MIN_CLIP_DURATION_MS, MAX_MOTION_DURATION_MS),
                        keyPhotoPosition = options.motionKeyPhotoPosition,
                        keyPhotoOffsetMs = options.motionKeyPhotoOffsetMs,
                        coverSource = options.motionCoverSource,
                        customCoverImageUri = options.customCoverImageUri,
                        coverSharpenLevel = options.coverSharpenLevel,
                        enableLivePhotoTransition = options.enableLivePhotoTransition,
                        transitionPreset = options.livePhotoTransitionPreset,
                        transitionStyle = options.livePhotoTransitionStyle,
                        motionAudioMode = options.motionAudioMode,
                        customAudioUri = options.audioUri,
                        customAudioStartMs = options.audioStartMs.coerceAtLeast(0L),
                        sourceBitrateBps = options.sourceBitrateBps,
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
                        maxDim = options.gifMaxDimension.coerceIn(240, 720),
                        fps = options.gifFps.coerceIn(6, 20),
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
        context: Context,
        sourceVideo: File,
        outputFile: File,
        workDir: File,
        startMs: Long,
        durationMs: Long,
        keyPhotoPosition: MotionKeyPhotoPosition = MotionKeyPhotoPosition.MIDDLE,
        keyPhotoOffsetMs: Long? = null,
        coverSource: MotionCoverSource = MotionCoverSource.AUTO_SHARPEST,
        customCoverImageUri: String? = null,
        coverSharpenLevel: CoverSharpenLevel = CoverSharpenLevel.OFF,
        enableLivePhotoTransition: Boolean = true,
        transitionPreset: LivePhotoTransitionPreset = LivePhotoTransitionPreset.NORMAL,
        transitionStyle: LivePhotoTransitionStyle = LivePhotoTransitionStyle.CRISP_SETTLE,
        motionAudioMode: MotionAudioMode = MotionAudioMode.ORIGINAL,
        customAudioUri: String? = null,
        customAudioStartMs: Long = 0L,
        sourceBitrateBps: Int = 0,
        onProgress: (Float) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val locCtx = LocaleHelper.getLocalizedContext(context)
        val shouldStripOriginalAudio = motionAudioMode != MotionAudioMode.ORIGINAL
        val stagedCustomAudio: File? = if (motionAudioMode == MotionAudioMode.CUSTOM_MUSIC) {
            val uriStr = customAudioUri?.takeIf { it.isNotBlank() }
                ?: throw IOException(locCtx.getString(R.string.convert_music_required))
            val staged = stageSourceToFile(context, uriStr, File(workDir, "motion_custom_audio.bin"))
                ?: throw IOException(locCtx.getString(R.string.convert_error_read_source))
            if (AudioExtractor.getAudioTrackInfo(staged).first == -1) {
                throw IOException("Berkas audio pilihan tidak memiliki trek audio yang valid.")
            }
            staged
        } else {
            null
        }
        val retriever = MediaMetadataRetriever()
        val videoTotalDurMs: Long
        var coverOffsetInClipMs: Long
        var absoluteCoverMs: Long
        val coverFile = File(workDir, "cover.jpg")
        var coverBitmap: Bitmap? = null
        var usedExternalGalleryCover = false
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
                val clipMinMs = startMs.coerceAtLeast(0L)
                val clipMaxMs = (startMs + effectiveClipDurMs - 80L)
                    .let { if (videoTotalDurMs > 0L) it.coerceIn(clipMinMs, (videoTotalDurMs - 80L).coerceAtLeast(clipMinMs)) else it.coerceAtLeast(clipMinMs) }

                coverOffsetInClipMs = if (coverSource == MotionCoverSource.VIDEO_FRAME && keyPhotoOffsetMs != null) {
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

                val bmp: Bitmap = if (coverSource == MotionCoverSource.CUSTOM_GALLERY_IMAGE && !customCoverImageUri.isNullOrBlank()) {
                    val customBmp = decodeCustomCoverBitmap(context, customCoverImageUri, maxDim = 2560)
                    if (customBmp != null) {
                        usedExternalGalleryCover = true
                        customBmp
                    } else {
                        extractSharpestFrameNear(retriever, absoluteCoverMs, clipMinMs, clipMaxMs)?.let { (b, bestMs) ->
                            absoluteCoverMs = bestMs
                            coverOffsetInClipMs = (bestMs - startMs).coerceAtLeast(0L)
                            b
                        } ?: throw IOException("Unable to capture cover frame from video")
                    }
                } else if (coverSource == MotionCoverSource.AUTO_SHARPEST) {
                    val (sharpBmp, sharpMs) = extractSharpestFrameNear(retriever, absoluteCoverMs, clipMinMs, clipMaxMs)
                        ?: throw IOException("Unable to capture cover frame from video")
                    absoluteCoverMs = sharpMs
                    coverOffsetInClipMs = (sharpMs - startMs).coerceAtLeast(0L)
                    sharpBmp
                } else {
                    val frameTimeUs = absoluteCoverMs * 1000L
                    retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: throw IOException("Unable to capture cover frame from video")
                }

                val finalBmp = if (coverSharpenLevel != CoverSharpenLevel.OFF) {
                    val sharp = sharpenCoverBitmap(bmp, coverSharpenLevel)
                    if (sharp !== bmp) bmp.recycle()
                    sharp
                } else {
                    bmp
                }

                coverBitmap = finalBmp
                FileOutputStream(coverFile).use { fos ->
                    if (!finalBmp.compress(Bitmap.CompressFormat.JPEG, 95, fos)) {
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
            var motionSpanUs = 0L
            var baseMp4ToEmbed: File? = null

            if (enableLivePhotoTransition) {
                val gpuClip = File(workDir, "live_transition_clip.mp4")
                val gpuRes = MotionPhotoLiveTransitionEncoder.encodeWithCoverTransition(
                    sourceVideo = sourceVideo,
                    coverBitmapDisplay = coverBitmap,
                    outputMp4 = gpuClip,
                    startUs = startMs * 1000L,
                    endUs = endMs * 1000L,
                    transitionDurationUs = transitionPreset.transitionDurationMs * 1000L,
                    holdDurationUs = transitionPreset.holdDurationMs * 1000L,
                    transitionStyle = transitionStyle,
                    isExternalGalleryCover = usedExternalGalleryCover,
                    stripAudio = shouldStripOriginalAudio,
                    onProgress = { p -> onProgress(0.25f + p * 0.52f) },
                )
                if (gpuRes.success && gpuClip.exists() && gpuClip.length() > 1024L) {
                    // Cover sudah di-bake & di-hold di ujung akhir MP4: arahkan presentationTimestampUs ke tengah segmen hold
                    val holdUs = transitionPreset.holdDurationMs * 1000L
                    presentationTimestampUs = (gpuRes.encodedDurationUs - holdUs / 2L)
                        .coerceIn(0L, gpuRes.encodedDurationUs.coerceAtLeast(0L))
                    motionSpanUs = gpuRes.motionDurationUs
                    baseMp4ToEmbed = gpuClip
                }
            }

            if (baseMp4ToEmbed == null) {
                val needsRangeTrim = videoTotalDurMs <= 0L ||
                    startMs > 250L ||
                    videoTotalDurMs > (startMs + durationMs + 400L)
                val needsTrim = shouldStripOriginalAudio || needsRangeTrim
                baseMp4ToEmbed = if (needsTrim) {
                    val trimStartUs = if (needsRangeTrim) startMs * 1000L else 0L
                    val trimEndUs = if (needsRangeTrim) endMs * 1000L else -1L
                    val trimRes = trimMp4LosslessWithMeta(
                        sourceFile = sourceVideo,
                        destFile = clipFile,
                        startUs = trimStartUs,
                        endUs = trimEndUs,
                        stripAudio = shouldStripOriginalAudio,
                    )
                    if (trimRes.success && clipFile.exists() && clipFile.length() > 1024L) {
                        presentationTimestampUs = (absoluteCoverMs * 1000L - trimRes.actualStartUs).coerceAtLeast(0L)
                        clipFile
                    } else if (shouldStripOriginalAudio) {
                        // Fallback bila wadah sumber (mis. MKV/WebM) gagal di-remux lossless tanpa audio
                        clipFile.delete()
                        val transcodeRes = VideoTranscoder.transcodeVideo(
                            sourceVideo = sourceVideo,
                            outputMp4 = clipFile,
                            startUs = trimStartUs,
                            endUs = trimEndUs,
                            compressPreset = null,
                            stripAudio = true,
                            sourceBitrateBps = sourceBitrateBps,
                            isCancelled = { !coroutineContext.isActive },
                            onProgress = { p -> onProgress(0.25f + p * 0.52f) },
                        )
                        if (!transcodeRes.success || !clipFile.exists() || clipFile.length() <= 1024L) {
                            throw IOException(
                                transcodeRes.errorMessage ?: "Gagal memproses video tanpa audio asli."
                            )
                        }
                        presentationTimestampUs = if (needsRangeTrim) {
                            coverOffsetInClipMs * 1000L
                        } else {
                            absoluteCoverMs * 1000L
                        }
                        clipFile
                    } else {
                        presentationTimestampUs = absoluteCoverMs * 1000L
                        sourceVideo
                    }
                } else {
                    presentationTimestampUs = absoluteCoverMs * 1000L
                    sourceVideo
                }
            }

            onProgress(0.78f)
            coroutineContext.ensureActive()

            val mp4ToEmbed: File = if (motionAudioMode == MotionAudioMode.CUSTOM_MUSIC && stagedCustomAudio != null) {
                val targetAudioDurationMs = if (motionSpanUs > 0L) {
                    (motionSpanUs / 1000L).coerceAtLeast(500L)
                } else {
                    probeLocalVideoDurationMs(baseMp4ToEmbed)
                        .takeIf { it >= 500L }
                        ?: durationMs.coerceAtLeast(500L)
                }
                val trimmedM4a = File(workDir, "motion_custom_trimmed.m4a")
                PhotoMusicVideoEncoder.trimAudioToM4a(
                    sourceAudio = stagedCustomAudio,
                    outputM4a = trimmedM4a,
                    startMs = customAudioStartMs.coerceAtLeast(0L),
                    durationMs = targetAudioDurationMs,
                    onProgress = { p -> onProgress(0.78f + p * 0.10f) },
                ).getOrThrow()

                val muxedWithMusic = File(workDir, "motion_with_music.mp4")
                AudioExtractor.muxVideoAndAudio(
                    sourceVideo = baseMp4ToEmbed,
                    sourceAudio = trimmedM4a,
                    outputFile = muxedWithMusic,
                    failOnAudioError = true,
                    maxAudioDurationUs = targetAudioDurationMs * 1000L,
                ).getOrThrow()
                muxedWithMusic
            } else {
                baseMp4ToEmbed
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
        stripAudio: Boolean = false,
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
                    (!stripAudio && mime.startsWith("audio/") && AudioExtractor.isSupportedMp4AudioMime(mime))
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
                if (endUs in 1L..<ptsUs) {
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
    ): Unit = withContext(Dispatchers.IO) {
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

            // Selaraskan stepMs ke kelipatan 10 ms (centisecond GIF89a) agar kecepatan tidak meleset
            val delayCs = (100.0 / fps).roundToInt().coerceIn(4, 20)
            val stepMs = delayCs * 10
            val totalFrames = (effectiveDurMs / stepMs).toInt().coerceIn(2, 250)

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
            val shortSide = minOf(w, h).toFloat()
            val longSide = maxOf(w, h).toFloat()
            // Perlakukan maxDim sebagai target sisi pendek (480p = 854×480, 720p = 1280×720)
            var scale = minOf(1f, maxDim.toFloat() / shortSide)
            // Pengaman agar video ultra-wide / layar 20:9 tidak membengkak berlebih
            if (longSide * scale > 1600f) {
                scale = 1600f / longSide
            }
            outW = ((w * scale / 2f).roundToInt() * 2).coerceAtLeast(16)
            outH = ((h * scale / 2f).roundToInt() * 2).coerceAtLeast(16)
        }

        if (raw.width == outW && raw.height == outH && raw.config == Bitmap.Config.ARGB_8888) {
            return raw
        }
        val scaled = raw.scale(outW, outH)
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
                retriever.setDataSource(context, mediaUri.toUri())
            }
            mediaUri.startsWith("file://", ignoreCase = true) -> {
                val path = mediaUri.toUri().path ?: throw IOException("Invalid file URI")
                retriever.setDataSource(path)
            }
            else -> retriever.setDataSource(mediaUri)
        }
    }

    private fun openUriStream(context: Context, mediaUri: String) = when {
        mediaUri.startsWith("content://", ignoreCase = true) -> {
            context.contentResolver.openInputStream(mediaUri.toUri())
        }
        mediaUri.startsWith("file://", ignoreCase = true) -> {
            mediaUri.toUri().path?.let { File(it).takeIf(File::exists)?.inputStream() }
        }
        else -> File(mediaUri).takeIf(File::exists)?.inputStream()
    }

    private fun stageSourceToFile(context: Context, mediaUri: String, targetFile: File): File? {
        if (mediaUri.startsWith("file://", ignoreCase = true)) {
            val f = mediaUri.toUri().path?.let { File(it) }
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

    private fun detectHasAudioTrack(context: Context, mediaUri: String): Boolean? {
        val extractor = MediaExtractor()
        return try {
            when {
                mediaUri.startsWith("content://", ignoreCase = true) -> {
                    extractor.setDataSource(context, mediaUri.toUri(), null)
                }
                mediaUri.startsWith("file://", ignoreCase = true) -> {
                    val path = mediaUri.toUri().path ?: return null
                    extractor.setDataSource(path)
                }
                else -> extractor.setDataSource(mediaUri)
            }
            (0 until extractor.trackCount).any { idx ->
                extractor.getTrackFormat(idx)
                    .getString(MediaFormat.KEY_MIME)
                    .orEmpty()
                    .startsWith("audio/")
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun probeLocalVideoDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveUriSizeBytes(context: Context, mediaUri: String): Long {
        return runCatching {
            when {
                mediaUri.startsWith("content://", ignoreCase = true) -> {
                    val uri = mediaUri.toUri()
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        afd.length.takeIf { it > 0L }
                    } ?: context.contentResolver.query(
                        uri,
                        arrayOf(android.provider.OpenableColumns.SIZE),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getLong(0).takeIf { it > 0L } else null
                    } ?: 0L
                }
                mediaUri.startsWith("file://", ignoreCase = true) -> {
                    mediaUri.toUri().path?.let { File(it).takeIf(File::exists)?.length() } ?: 0L
                }
                else -> File(mediaUri).takeIf(File::exists)?.length() ?: 0L
            }
        }.getOrDefault(0L)
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
