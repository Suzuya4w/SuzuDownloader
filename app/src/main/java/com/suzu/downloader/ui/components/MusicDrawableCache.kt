package com.suzu.downloader.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import com.suzu.downloader.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Cache in-memory ringan untuk aset bitmap pemutar musik (CD deck, sheen, jewel case overlay)
 * yang di-decode secara asinkron di luar Main Thread dengan downsampling (`inSampleSize`)
 * sesuai dimensi tampilan aktual agar perpindahan ke tema CD Jewel Case bebas frame-drop.
 */
object MusicDrawableCache {
    private data class CacheKey(
        @param:DrawableRes val resId: Int,
        val bucketWidthPx: Int,
        val bucketHeightPx: Int,
    )

    private val cache = ConcurrentHashMap<CacheKey, ImageBitmap>()

    private fun bucketize(px: Int): Int {
        val safe = px.coerceAtLeast(64)
        return when {
            safe <= 96 -> 96
            safe <= 192 -> 192
            safe <= 320 -> 320
            safe <= 480 -> 480
            safe <= 640 -> 640
            else -> 900
        }
    }

    private fun computeInSampleSize(srcW: Int, srcH: Int, reqW: Int, reqH: Int): Int {
        var sample = 1
        if (srcW > reqW || srcH > reqH) {
            val halfW = srcW / 2
            val halfH = srcH / 2
            while ((halfW / sample) >= reqW && (halfH / sample) >= reqH) {
                sample *= 2
            }
        }
        return sample.coerceAtLeast(1)
    }

    fun getCached(
        @DrawableRes resId: Int,
        reqWidthPx: Int,
        reqHeightPx: Int,
    ): ImageBitmap? {
        val key = CacheKey(resId, bucketize(reqWidthPx), bucketize(reqHeightPx))
        return cache[key]
    }

    suspend fun getOrDecode(
        context: Context,
        @DrawableRes resId: Int,
        reqWidthPx: Int,
        reqHeightPx: Int,
    ): ImageBitmap? {
        val bw = bucketize(reqWidthPx)
        val bh = bucketize(reqHeightPx)
        val key = CacheKey(resId, bw, bh)
        cache[key]?.let { return it }

        val appCtx = context.applicationContext
        return withContext(Dispatchers.Default) {
            cache[key]?.let { return@withContext it }
            val decoded = runCatching {
                val res = appCtx.resources
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeResource(res, resId, bounds)
                val sampleSize = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    computeInSampleSize(bounds.outWidth, bounds.outHeight, bw, bh)
                } else {
                    1
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bmp = BitmapFactory.decodeResource(res, resId, decodeOpts) ?: return@runCatching null
                val finalBmp = if (bmp.width > bw * 1.25f || bmp.height > bh * 1.25f) {
                    val scale = minOf(bw.toFloat() / bmp.width, bh.toFloat() / bmp.height)
                    val dstW = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val dstH = (bmp.height * scale).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bmp, dstW, dstH, true)
                    if (scaled !== bmp) bmp.recycle()
                    scaled
                } else {
                    bmp
                }
                finalBmp.asImageBitmap()
            }.getOrNull()

            if (decoded != null) {
                cache.putIfAbsent(key, decoded) ?: decoded
            } else {
                null
            }
        }
    }

    /**
     * Pre-decode aset CD di background ketika Music Hub dibuka agar saat pengguna beralih ke
     * gaya CD Jewel Case tidak terjadi lonjakan decode PNG 500+ KB di Main Thread.
     */
    suspend fun prewarmCdAssets(context: Context, density: Float) {
        val cardCasePx = (96f * density).toInt().coerceAtLeast(160)
        val cardCaseWPx = (cardCasePx * 1.15f).toInt()
        val discPx = (cardCasePx * 0.9f).toInt()
        val miniDiscPx = (40f * density).toInt().coerceAtLeast(64)
        val deckW = (360f * density).toInt().coerceIn(320, 640)
        val deckH = (210f * density).toInt().coerceIn(180, 480)

        getOrDecode(context, R.drawable.cd_deck_bg, deckW, deckH)
        getOrDecode(context, R.drawable.cd_jewel_case_overlay, cardCaseWPx, cardCasePx)
        getOrDecode(context, R.drawable.cd_disc_sheen, discPx, discPx)
        getOrDecode(context, R.drawable.cd_disc_sheen, miniDiscPx, miniDiscPx)
    }
}

@Composable
fun rememberCachedDrawableImageBitmap(
    @DrawableRes resId: Int,
    reqWidthPx: Int,
    reqHeightPx: Int,
): ImageBitmap? {
    val context = LocalContext.current
    val isPreview = LocalInspectionMode.current
    if (isPreview) return null

    val initial = remember(resId, reqWidthPx, reqHeightPx) {
        MusicDrawableCache.getCached(resId, reqWidthPx, reqHeightPx)
    }
    var bitmap by remember(resId, reqWidthPx, reqHeightPx) { mutableStateOf(initial) }

    LaunchedEffect(resId, reqWidthPx, reqHeightPx) {
        if (bitmap == null) {
            bitmap = MusicDrawableCache.getOrDecode(context, resId, reqWidthPx, reqHeightPx)
        }
    }
    return bitmap
}
