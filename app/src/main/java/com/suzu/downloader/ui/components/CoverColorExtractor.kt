package com.suzu.downloader.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class ExtractedCoverPalette(
    val backdropTopArgb: Long,
    val backdropBottomArgb: Long,
    val accentOnDarkArgb: Long,
    val accentOnLightArgb: Long,
) {
    val backdropTop: Color get() = Color(backdropTopArgb)
    val backdropBottom: Color get() = Color(backdropBottomArgb)
    val accentOnDark: Color get() = Color(accentOnDarkArgb)
    val accentOnLight: Color get() = Color(accentOnLightArgb)
}

/**
 * Ekstraktor warna adaptif super-ringan (sampling bitmap 32×32 di `Dispatchers.Default`,
 * tanpa real-time GPU blur) plus helper luminance/HSL murni Kotlin untuk kontras teks otomatis
 * dan pemilih warna custom di Pemutar Modular.
 */
object CoverColorExtractor {
    private const val MAX_CACHE_ENTRIES = 64
    private val cache = ConcurrentHashMap<String, ExtractedCoverPalette>()

    private val FALLBACK_PALETTE = ExtractedCoverPalette(
        backdropTopArgb = 0xFF1D2336L,
        backdropBottomArgb = 0xFF10131CL,
        accentOnDarkArgb = 0xFF9E8CFFL,
        accentOnLightArgb = 0xFF5B47C7L,
    )

    fun relativeLuminance(argb: Long): Float {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    fun isLightColor(argb: Long): Boolean = relativeLuminance(argb) >= 0.48f

    fun argbToHsl(argb: Long): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) / 2f
        val s = if (delta < 1e-5f) {
            0f
        } else {
            delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
        }
        val h = when {
            delta < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    fun hslToArgb(hue: Float, saturation: Float, lightness: Float): Long {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    /**
     * Menghasilkan warna bawah gradien tonal yang harmonis untuk warna solid pilihan pengguna.
     */
    fun deriveGradientCompanionArgb(baseArgb: Long): Long {
        val hsl = argbToHsl(baseArgb)
        val isLight = isLightColor(baseArgb)
        val nextHue = (hsl[0] + 10f) % 360f
        val nextSat = (hsl[1] * (if (isLight) 1.05f else 0.92f)).coerceIn(0f, 1f)
        val nextLight = if (isLight) {
            (hsl[2] - 0.08f).coerceIn(0.68f, 0.94f)
        } else {
            (hsl[2] - 0.06f).coerceIn(0.02f, 0.42f)
        }
        return hslToArgb(nextHue, nextSat, nextLight)
    }

    fun extractPaletteFromArgbPixels(pixels: IntArray): ExtractedCoverPalette {
        if (pixels.isEmpty()) return FALLBACK_PALETTE

        // 12 hue buckets (masing-masing 30 derajat) untuk mencari rona dominan & rona paling vibrant
        val bucketCount = 12
        val bucketWeight = FloatArray(bucketCount)
        val bucketHueSin = FloatArray(bucketCount)
        val bucketHueCos = FloatArray(bucketCount)
        val bucketSatSum = FloatArray(bucketCount)
        val bucketLightSum = FloatArray(bucketCount)

        var bestVibrantScore = -1f
        var bestVibrantHue = 245f
        var bestVibrantSat = 0.55f

        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var visibleCount = 0

        for (px in pixels) {
            val alpha = (px ushr 24) and 0xFF
            if (alpha < 128) continue
            val argb = px.toLong() and 0xFFFFFFFFL
            rSum += (argb shr 16) and 0xFF
            gSum += (argb shr 8) and 0xFF
            bSum += argb and 0xFF
            visibleCount++

            val hsl = argbToHsl(argb)
            val h = hsl[0]
            val s = hsl[1]
            val l = hsl[2]

            // Bobot warna yang tidak terlalu gelap/putih pucat
            val lightWeight = 1f - abs(l - 0.48f) * 1.4f
            val chromaWeight = (s * 1.6f + 0.15f) * lightWeight.coerceAtLeast(0.1f)
            val bucket = ((h / 30f).toInt()).coerceIn(0, bucketCount - 1)
            val rad = Math.toRadians(h.toDouble())
            bucketWeight[bucket] += chromaWeight
            bucketHueSin[bucket] += (kotlin.math.sin(rad) * chromaWeight).toFloat()
            bucketHueCos[bucket] += (kotlin.math.cos(rad) * chromaWeight).toFloat()
            bucketSatSum[bucket] += s * chromaWeight
            bucketLightSum[bucket] += l * chromaWeight

            val vibrantScore = s * (1f - abs(l - 0.52f) * 1.6f)
            if (s >= 0.22f && vibrantScore > bestVibrantScore) {
                bestVibrantScore = vibrantScore
                bestVibrantHue = h
                bestVibrantSat = s
            }
        }

        if (visibleCount == 0) return FALLBACK_PALETTE

        var dominantBucket = 0
        var maxWeight = -1f
        for (i in 0 until bucketCount) {
            if (bucketWeight[i] > maxWeight) {
                maxWeight = bucketWeight[i]
                dominantBucket = i
            }
        }

        val dominantHue: Float
        val dominantSat: Float
        if (maxWeight > 0.01f) {
            val avgAngle = Math.toDegrees(
                kotlin.math.atan2(
                    bucketHueSin[dominantBucket].toDouble(),
                    bucketHueCos[dominantBucket].toDouble(),
                )
            ).toFloat()
            dominantHue = (avgAngle + 360f) % 360f
            dominantSat = (bucketSatSum[dominantBucket] / maxWeight).coerceIn(0.08f, 0.9f)
        } else {
            val avgArgb = (0xFFL shl 24) or
                ((rSum / visibleCount) shl 16) or
                ((gSum / visibleCount) shl 8) or
                (bSum / visibleCount)
            val avgHsl = argbToHsl(avgArgb)
            dominantHue = avgHsl[0]
            dominantSat = avgHsl[1]
        }

        val backdropSatTop = if (dominantSat < 0.14f) dominantSat * 0.8f else dominantSat.coerceIn(0.32f, 0.58f)
        val backdropSatBot = (backdropSatTop * 0.82f).coerceIn(0.04f, 0.48f)
        val backdropTop = hslToArgb(dominantHue, backdropSatTop, 0.20f)
        val backdropBottom = hslToArgb((dominantHue + 12f) % 360f, backdropSatBot, 0.09f)

        val accentHue = if (bestVibrantScore > 0.18f) bestVibrantHue else dominantHue
        val accentSat = if (bestVibrantScore > 0.18f) bestVibrantSat.coerceIn(0.55f, 0.88f) else dominantSat.coerceIn(0.28f, 0.72f)
        val accentOnDark = hslToArgb(accentHue, accentSat, 0.67f)
        val accentOnLight = hslToArgb(accentHue, accentSat.coerceAtLeast(0.45f), 0.40f)

        return ExtractedCoverPalette(
            backdropTopArgb = backdropTop,
            backdropBottomArgb = backdropBottom,
            accentOnDarkArgb = accentOnDark,
            accentOnLightArgb = accentOnLight,
        )
    }

    fun getCached(thumbnailUrl: String?): ExtractedCoverPalette? {
        if (thumbnailUrl.isNullOrBlank()) return null
        return cache[thumbnailUrl]
    }

    suspend fun extractForUrl(context: Context, thumbnailUrl: String): ExtractedCoverPalette {
        cache[thumbnailUrl]?.let { return it }
        val extracted = withContext(Dispatchers.Default) {
            runCatching {
                val req = ImageRequest.Builder(context.applicationContext)
                    .data(thumbnailUrl)
                    .size(32, 32)
                    .allowHardware(false)
                    .build()
                val result = context.applicationContext.imageLoader.execute(req)
                val drawable = (result as? SuccessResult)?.drawable
                val rawBitmap = (drawable as? BitmapDrawable)?.bitmap ?: return@runCatching FALLBACK_PALETTE
                val bmp = if (rawBitmap.config == Bitmap.Config.ARGB_8888) {
                    rawBitmap
                } else {
                    rawBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@runCatching FALLBACK_PALETTE
                }
                val w = bmp.width
                val h = bmp.height
                if (w <= 0 || h <= 0) return@runCatching FALLBACK_PALETTE
                val pixels = IntArray(w * h)
                bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                if (bmp !== rawBitmap) bmp.recycle()
                extractPaletteFromArgbPixels(pixels)
            }.getOrDefault(FALLBACK_PALETTE)
        }
        if (cache.size >= MAX_CACHE_ENTRIES) {
            cache.clear()
        }
        cache[thumbnailUrl] = extracted
        return extracted
    }
}

@Composable
fun rememberAdaptiveCoverPalette(
    thumbnailUrl: String?,
    enabled: Boolean,
): ExtractedCoverPalette? {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    if (!enabled || isPreview || thumbnailUrl.isNullOrBlank()) return null

    val initial = remember(thumbnailUrl) { CoverColorExtractor.getCached(thumbnailUrl) }
    var palette by remember(thumbnailUrl) { mutableStateOf(initial) }

    LaunchedEffect(thumbnailUrl, enabled) {
        if (enabled && palette == null) {
            palette = CoverColorExtractor.extractForUrl(context, thumbnailUrl)
        }
    }
    return palette
}
