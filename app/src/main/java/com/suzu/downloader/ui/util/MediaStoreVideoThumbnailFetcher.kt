package com.suzu.downloader.ui.util

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import java.io.File

/**
 * Fetcher Coil khusus untuk memuat thumbnail video secara instan dan efisien:
 * 1. Menggunakan ContentResolver.loadThumbnail (Android 10+ / API 29+) yang mengambil thumbnail dari
 *    cache sistem MediaStore tanpa membebani decoder native MediaMetadataRetriever.
 * 2. Menggunakan MediaStore.Video.Thumbnails.getThumbnail untuk Android 9 kebawah (API < 29).
 * 3. Menggunakan ThumbnailUtils untuk file lokal (file://).
 * 4. Menghindari crash/kegagalan konkurensi hardware codec (0x80000000) saat banyak item dimuat serentak.
 */
class MediaStoreVideoThumbnailFetcher(
    private val context: Context,
    private val data: Uri,
    private val options: Options,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val bitmap = loadThumbnailBitmap(context, data) ?: return null
        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bitmap),
            isSampled = false,
            dataSource = DataSource.DISK,
        )
    }

    private fun loadThumbnailBitmap(context: Context, uri: Uri): Bitmap? {
        val scheme = uri.scheme

        // 1. Prioritaskan ContentResolver.loadThumbnail pada Android 10+ (API 29+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && scheme == "content") {
            try {
                val size = Size(512, 512)
                return context.contentResolver.loadThumbnail(uri, size, null)
            } catch (_: Throwable) {
                // Fallback ke metode lain jika loadThumbnail gagal
            }
        }

        // 2. Fallback MediaStore.Video.Thumbnails untuk Android 9 kebawah (API < 29)
        if (scheme == "content") {
            try {
                val id = ContentUris.parseId(uri)
                val isVideoUri = uri.toString().contains("video", ignoreCase = true) ||
                        context.contentResolver.getType(uri)?.startsWith("video/") == true

                if (isVideoUri) {
                    @Suppress("DEPRECATION")
                    val bm = MediaStore.Video.Thumbnails.getThumbnail(
                        context.contentResolver,
                        id,
                        MediaStore.Video.Thumbnails.MINI_KIND,
                        null,
                    )
                    if (bm != null) return bm
                }
            } catch (_: Throwable) {}
        }

        // 3. Fallback jika URI mengarah ke File lokal (file:// atau path langsung)
        try {
            val path = when (scheme) {
                "file" -> uri.path
                null -> uri.path
                else -> null
            }

            if (!path.isNullOrBlank()) {
                val file = File(path)
                if (file.exists() && file.isFile) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        return ThumbnailUtils.createVideoThumbnail(file, Size(512, 512), null)
                    } else {
                        @Suppress("DEPRECATION")
                        return ThumbnailUtils.createVideoThumbnail(
                            file.absolutePath,
                            MediaStore.Images.Thumbnails.MINI_KIND,
                        )
                    }
                }
            }
        } catch (_: Throwable) {}

        return null
    }

    companion object {
        internal fun isVideoUriPathOrMime(
            scheme: String?,
            uriText: String,
            path: String?,
            mimeType: String?,
        ): Boolean {
            if (scheme == "content") {
                if (uriText.contains("/video/", ignoreCase = true)) return true
                if (uriText.contains("/images/", ignoreCase = true) ||
                    uriText.contains("/audio/", ignoreCase = true)
                ) {
                    return false
                }
                return mimeType?.startsWith("video/", ignoreCase = true) == true
            }
            if (scheme == "file" || scheme == null) {
                val lowerPath = path?.lowercase() ?: ""
                return lowerPath.endsWith(".mp4") ||
                    lowerPath.endsWith(".mkv") ||
                    lowerPath.endsWith(".webm") ||
                    lowerPath.endsWith(".mov") ||
                    lowerPath.endsWith(".3gp") ||
                    lowerPath.endsWith(".avi")
            }
            return false
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val scheme = data.scheme
            val uriText = data.toString()
            val needsMimeProbe = scheme == "content" &&
                !uriText.contains("/video/", ignoreCase = true) &&
                !uriText.contains("/images/", ignoreCase = true) &&
                !uriText.contains("/audio/", ignoreCase = true)
            val mimeType = if (needsMimeProbe) {
                runCatching { context.contentResolver.getType(data) }.getOrNull()
            } else {
                null
            }

            if (isVideoUriPathOrMime(scheme, uriText, data.path, mimeType)) {
                return MediaStoreVideoThumbnailFetcher(context, data, options)
            }
            return null
        }
    }
}
