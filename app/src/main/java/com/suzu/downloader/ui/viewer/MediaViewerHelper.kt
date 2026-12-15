package com.suzu.downloader.ui.viewer

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.suzu.downloader.MainActivity
import com.suzu.downloader.R
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.browser.BrowserActivity
import com.suzu.downloader.ui.util.LocaleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ViewerSession(
    val slides: List<MediaSlide>,
    val initialIndex: Int = 0,
    val initialPositionMs: Long = 0L,
    val initialPlayWhenReady: Boolean = true,
    val isStreaming: Boolean = false,
    val headersMap: Map<String, Map<String, String>> = emptyMap(),
    val isVault: Boolean = false,
) {
    val activeSlide: MediaSlide?
        get() = slides.getOrNull(initialIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0)))

    val isSecureSession: Boolean
        get() = isVault || slides.any { it.isVault }
}

/**
 * Cadangan sesi pemutaran terakhir saat masuk ke mode PiP, untuk berjaga-jaga
 * bila OS/ROM menghancurkan Activity ketika jendela PiP ditutup (X).
 */
object PiPResumeStore {
    @Volatile
    var pendingRestoreSession: ViewerSession? = null
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

tailrec fun Context.findMainActivity(): MainActivity? = when (this) {
    is MainActivity -> this
    is ContextWrapper -> baseContext.findMainActivity()
    else -> null
}

object MediaViewerHelper {

    fun setSecureWindow(window: android.view.Window?, secure: Boolean) {
        if (window == null) return
        if (secure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    fun isVaultUri(context: Context, uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        return try {
            val vaultDirPath = com.suzu.downloader.data.vault.VaultManager.getVaultDir(context).canonicalPath
            val parsed = Uri.parse(uriString)
            if (parsed.scheme.equals("file", ignoreCase = true)) {
                val path = parsed.path.orEmpty()
                if (path.isBlank()) return false
                val canonical = File(path).canonicalPath
                canonical == vaultDirPath || canonical.startsWith("$vaultDirPath${File.separator}")
            } else {
                uriString.contains("/vault/", ignoreCase = true)
            }
        } catch (_: Exception) {
            uriString.contains("/vault/", ignoreCase = true)
        }
    }

    fun configureDisplayCutout(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activity.window.attributes = activity.window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    fun applyImmersiveSystemBars(activity: Activity, immersive: Boolean, lightSystemIconsWhenShown: Boolean = false) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (immersive) {
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.isAppearanceLightStatusBars = lightSystemIconsWhenShown
            controller.isAppearanceLightNavigationBars = lightSystemIconsWhenShown
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    fun clampPiPRational(width: Int, height: Int): Rational {
        if (width <= 0 || height <= 0) return Rational(16, 9)
        val ratio = width.toFloat() / height.toFloat()
        if (ratio in 0.42f..2.38f) {
            return Rational(width, height)
        }
        val clamped = ratio.coerceIn(0.42f, 2.38f)
        return Rational((clamped * 1000f).toInt(), 1000)
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    fun buildPiPParams(
        aspectRatio: Rational = Rational(16, 9),
        autoEnterEnabled: Boolean = false,
        sourceRectHint: Rect? = null,
    ): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(aspectRatio)
        if (sourceRectHint != null && sourceRectHint.width() > 0 && sourceRectHint.height() > 0) {
            builder.setSourceRectHint(sourceRectHint)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnterEnabled)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    fun updatePiPParams(
        activity: Activity,
        autoEnterEnabled: Boolean,
        aspectRatio: Rational = Rational(16, 9),
        sourceRectHint: Rect? = null,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.isFinishing && !activity.isDestroyed) {
            try {
                activity.setPictureInPictureParams(
                    buildPiPParams(
                        aspectRatio = aspectRatio,
                        autoEnterEnabled = autoEnterEnabled,
                        sourceRectHint = sourceRectHint,
                    )
                )
            } catch (_: Exception) {}
        }
    }

    fun enterPiP(
        activity: Activity,
        aspectRatio: Rational = Rational(16, 9),
        sourceRectHint: Rect? = null,
        autoEnterEnabled: Boolean = false,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                activity.enterPictureInPictureMode(
                    buildPiPParams(
                        aspectRatio = aspectRatio,
                        autoEnterEnabled = autoEnterEnabled,
                        sourceRectHint = sourceRectHint,
                    )
                )
            } catch (_: Exception) {
                try {
                    activity.enterPictureInPictureMode(PictureInPictureParams.Builder().build())
                } catch (_: Exception) {
                }
            }
        }
    }

    fun buildExternalSlide(context: Context, uri: Uri, explicitMimeType: String? = null): Pair<MediaSlide, Boolean> {
        val mediaUri = uri.toString()
        val scheme = uri.scheme.orEmpty().lowercase()
        val isStreaming = scheme == "http" || scheme == "https"
        val itemId = uri.hashCode().toLong()
        val timestamp = System.currentTimeMillis()
        val sourcePlatform = if (isStreaming) "Online" else "Lokal"

        val mimeType = explicitMimeType ?: try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }
        val isAudioMime = mimeType?.startsWith("audio", ignoreCase = true) == true
        val isVideoMime = mimeType?.startsWith("video", ignoreCase = true) == true

        var fileName = ""
        var fileSize = 0L
        if (scheme == "content") {
            try {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIndex != -1) {
                            fileName = cursor.getString(nameIndex).orEmpty()
                        }
                        if (sizeIndex != -1) {
                            fileSize = cursor.getLong(sizeIndex)
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        val kind = com.suzu.downloader.util.LocalMediaScanner.classifyMediaKind(fileName, mimeType)

        if (fileName.isBlank()) {
            fileName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: when (kind) {
                    com.suzu.downloader.util.LocalMediaKind.AUDIO -> "Audio_Lokal"
                    com.suzu.downloader.util.LocalMediaKind.IMAGE -> "Foto_Lokal.jpg"
                    else -> "Video_Lokal"
                }
        }

        val resolvedKind = com.suzu.downloader.util.LocalMediaScanner.classifyMediaKind(fileName, mimeType)
        val isVideo = when (resolvedKind) {
            com.suzu.downloader.util.LocalMediaKind.VIDEO -> true
            com.suzu.downloader.util.LocalMediaKind.AUDIO,
            com.suzu.downloader.util.LocalMediaKind.IMAGE -> false
            com.suzu.downloader.util.LocalMediaKind.UNKNOWN -> !isAudioMime && !mimeType.orEmpty().startsWith("image", ignoreCase = true)
        }

        val slide = MediaSlide(
            id = itemId,
            fileName = fileName,
            mediaUri = mediaUri,
            isVideo = isVideo,
            thumbnailUri = if (resolvedKind == com.suzu.downloader.util.LocalMediaKind.IMAGE) mediaUri else null,
            platform = sourcePlatform,
            sourceUrl = null,
            timestamp = timestamp,
            fileSize = fileSize,
        )
        return slide to isStreaming
    }

    suspend fun resolveSiblingSlidesForHistoryItem(
        appContext: Context,
        itemId: Long,
        fileName: String,
        isVideo: Boolean,
        sourceUrl: String?,
        isVault: Boolean = false,
    ): Pair<List<MediaSlide>, Int>? = withContext(Dispatchers.IO) {
        val clickedMime = DownloadFormatUtils.resolveMimeType(fileName, isVideo)
        val isClickedAudio = !isVideo && clickedMime.startsWith("audio")
        if (isClickedAudio) return@withContext null

        val siblings = try {
            val dao = AppDatabase.getInstance(appContext).downloadHistoryDao()
            val fromUrl = if (!sourceUrl.isNullOrBlank()) {
                dao.getCompletedBySourceUrl(sourceUrl).filter { it.isVault == isVault }
            } else emptyList()

            if (fromUrl.size > 1) {
                fromUrl
            } else {
                val nameWithoutExt = fileName.substringBeforeLast('.')
                val carouselRegex = Regex("""^(.*)_(?:slide_)?\d+$""", RegexOption.IGNORE_CASE)
                val match = carouselRegex.find(nameWithoutExt)
                if (match != null) {
                    val basePrefix = match.groupValues[1]
                    val candidates = if (isVault) dao.getVaultHistoryList() else dao.getAllHistoryList()
                    candidates.filter { entity ->
                        entity.status == "COMPLETED" &&
                            entity.isVault == isVault &&
                            entity.fileName.substringBeforeLast('.').startsWith(basePrefix, ignoreCase = true)
                    }
                } else {
                    fromUrl
                }
            }
        } catch (_: Exception) {
            emptyList()
        }

        val matchingSiblings = siblings.filter { entity ->
            val entityMime = DownloadFormatUtils.resolveMimeType(entity.fileName, entity.isVideo)
            val isEntityAudio = !entity.isVideo && entityMime.startsWith("audio")
            if (isVideo) {
                entity.isVideo
            } else {
                !entity.isVideo && !isEntityAudio
            }
        }.sortedWith(compareBy { entity ->
            val nameWithoutExt = entity.fileName.substringBeforeLast('.')
            val regex = Regex("""\d+$""")
            regex.find(nameWithoutExt)?.value?.toIntOrNull() ?: 0
        })

        if (matchingSiblings.size <= 1) return@withContext null

        val slideList = matchingSiblings.map { entity ->
            MediaSlide(
                id = entity.id,
                fileName = entity.fileName,
                mediaUri = entity.mediaUri,
                isVideo = entity.isVideo,
                thumbnailUri = entity.thumbnailUri,
                platform = entity.platform,
                sourceUrl = entity.sourceUrl,
                timestamp = entity.timestamp,
                fileSize = entity.totalBytes,
                isVault = entity.isVault,
            )
        }
        val foundIndex = slideList.indexOfFirst {
            it.id == itemId || it.fileName.equals(fileName, ignoreCase = true)
        }.coerceAtLeast(0)

        slideList to foundIndex
    }

    fun openSourceUrl(
        activity: Activity,
        url: String,
        onNavigatingAway: (Boolean) -> Unit,
    ) {
        if (url.isBlank()) return
        try {
            onNavigatingAway(true)
            val intent = BrowserActivity.createIntent(activity, url).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            onNavigatingAway(false)
            val locContext = LocaleHelper.getLocalizedContext(activity)
            Toast.makeText(activity, locContext.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
        }
    }

    fun openExternalUrl(
        activity: Activity,
        url: String,
        onNavigatingAway: (Boolean) -> Unit,
    ) {
        if (url.isBlank()) return
        try {
            onNavigatingAway(true)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            onNavigatingAway(false)
            val locContext = LocaleHelper.getLocalizedContext(activity)
            Toast.makeText(activity, locContext.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
        }
    }

    fun openInExternalApp(
        activity: Activity,
        slide: MediaSlide,
        isStreamingActive: Boolean,
        streamHeadersMap: Map<String, Map<String, String>>,
        onNavigatingAway: (Boolean) -> Unit,
    ) {
        val locContext = LocaleHelper.getLocalizedContext(activity)
        if (slide.mediaUri.isBlank()) {
            Toast.makeText(activity, locContext.getString(R.string.viewer_error_load), Toast.LENGTH_SHORT).show()
            return
        }

        val isHttp = slide.mediaUri.startsWith("http://", ignoreCase = true) ||
            slide.mediaUri.startsWith("https://", ignoreCase = true)

        if (isStreamingActive || isHttp) {
            val lower = slide.mediaUri.lowercase()
            val hasTokenOrCdn = lower.contains("token=") || lower.contains("expiry=") ||
                lower.contains("cloudatacdn") || lower.contains("nekopoi") ||
                streamHeadersMap.isNotEmpty()
            if (hasTokenOrCdn) {
                Toast.makeText(activity, locContext.getString(R.string.stream_external_unsupported_warning), Toast.LENGTH_LONG).show()
                return
            }
        }

        try {
            onNavigatingAway(true)
            val rawUri = Uri.parse(slide.mediaUri)
            val uri = if (rawUri.scheme.equals("file", ignoreCase = true)) {
                val file = File(rawUri.path.orEmpty())
                if (file.exists()) {
                    FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
                } else rawUri
            } else rawUri

            val mimeType = DownloadFormatUtils.resolveMimeType(slide.fileName, slide.isVideo)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            onNavigatingAway(false)
            Toast.makeText(activity, locContext.getString(R.string.opening_file, slide.fileName), Toast.LENGTH_SHORT).show()
        }
    }

    fun shareMedia(
        activity: Activity,
        slide: MediaSlide,
        isStreamingActive: Boolean,
        onNavigatingAway: (Boolean) -> Unit,
    ) {
        val locContext = LocaleHelper.getLocalizedContext(activity)
        if (slide.mediaUri.isBlank()) return

        val isHttp = slide.mediaUri.startsWith("http://", ignoreCase = true) ||
            slide.mediaUri.startsWith("https://", ignoreCase = true)

        try {
            onNavigatingAway(true)
            if (isHttp || isStreamingActive) {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, slide.fileName)
                    val shareText = if (slide.fileName.isNotBlank()) {
                        "${slide.fileName}\n${slide.mediaUri}"
                    } else {
                        slide.mediaUri
                    }
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                activity.startActivity(
                    Intent.createChooser(shareIntent, locContext.getString(R.string.stream_share_link))
                )
            } else {
                val rawUri = Uri.parse(slide.mediaUri)
                val uri = if (rawUri.scheme.equals("file", ignoreCase = true)) {
                    val file = File(rawUri.path.orEmpty())
                    if (file.exists()) {
                        FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
                    } else rawUri
                } else rawUri

                val mimeType = DownloadFormatUtils.resolveMimeType(slide.fileName, slide.isVideo)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                activity.startActivity(
                    Intent.createChooser(shareIntent, locContext.getString(R.string.share_media))
                )
            }
        } catch (_: Exception) {
            onNavigatingAway(false)
            Toast.makeText(activity, locContext.getString(R.string.opening_file, slide.fileName), Toast.LENGTH_SHORT).show()
        }
    }
}
