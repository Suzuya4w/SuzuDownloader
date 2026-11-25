package com.suzu.downloader.ui.viewer

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.suzu.downloader.R
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.MediaTypeCategory
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import com.suzu.downloader.ui.util.LocaleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MediaViewerActivity : ComponentActivity() {

    private var isInPiPMode by mutableStateOf(false)
    private var isVideoSlide by mutableStateOf(false)
    private var isNavigatingAway = false
    private var slidesState by mutableStateOf<List<MediaSlide>>(emptyList())
    private var initialIndexState by mutableStateOf(0)
    private var isStreamingActive = false
    private val streamHeadersMap = mutableMapOf<String, Map<String, String>>()

    companion object {
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_FILE_NAME = "extra_file_name"
        const val EXTRA_MEDIA_URI = "extra_media_uri"
        const val EXTRA_IS_VIDEO = "extra_is_video"
        const val EXTRA_SOURCE_PLATFORM = "extra_source_platform"
        const val EXTRA_SOURCE_URL = "extra_source_url"
        const val EXTRA_THUMBNAIL_URI = "extra_thumbnail_uri"
        const val EXTRA_TIMESTAMP = "extra_timestamp"
        const val EXTRA_FILE_SIZE = "extra_file_size"
        const val EXTRA_IS_STREAMING = "extra_is_streaming"
        const val EXTRA_STREAM_HEADERS_JSON = "extra_stream_headers_json"
        const val EXTRA_PLAYLIST_MODE = "extra_playlist_mode"
        const val EXTRA_LOCAL_PLAYLIST_MODE = "extra_local_playlist_mode"
        const val EXTRA_INITIAL_PLAYLIST_INDEX = "extra_initial_playlist_index"

        private val pendingLocalPlaylistRef = java.util.concurrent.atomic.AtomicReference<List<MediaSlide>>(emptyList())

        fun start(context: Context, item: DownloadHistoryItem) {
            val intent = Intent(context, MediaViewerActivity::class.java).apply {
                putExtra(EXTRA_ITEM_ID, item.id)
                putExtra(EXTRA_FILE_NAME, item.fileName)
                putExtra(EXTRA_MEDIA_URI, item.mediaUri.orEmpty())
                putExtra(EXTRA_IS_VIDEO, item.isVideo)
                putExtra(EXTRA_SOURCE_PLATFORM, item.platform.displayName)
                putExtra(EXTRA_SOURCE_URL, item.sourceUrl)
                putExtra(EXTRA_THUMBNAIL_URI, item.thumbnailUri)
                putExtra(EXTRA_TIMESTAMP, item.timestamp)
                putExtra(EXTRA_FILE_SIZE, item.totalBytes)
                putExtra(EXTRA_IS_STREAMING, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        fun startOnlineStream(context: Context, item: com.suzu.downloader.sniffer.SniffedMediaItem) {
            val intent = Intent(context, MediaViewerActivity::class.java).apply {
                putExtra(EXTRA_ITEM_ID, item.id.hashCode().toLong())
                putExtra(EXTRA_FILE_NAME, item.title)
                putExtra(EXTRA_MEDIA_URI, item.url)
                putExtra(EXTRA_IS_VIDEO, item.isVideo)
                putExtra(EXTRA_SOURCE_PLATFORM, item.displayExt)
                putExtra(EXTRA_SOURCE_URL, item.pageUrl)
                putExtra(EXTRA_THUMBNAIL_URI, item.thumbnailUri)
                putExtra(EXTRA_TIMESTAMP, item.timestamp)
                putExtra(EXTRA_FILE_SIZE, item.sizeBytes ?: 0L)
                putExtra(EXTRA_IS_STREAMING, true)
                putExtra(EXTRA_STREAM_HEADERS_JSON, item.headersJson)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        fun startPlaylist(context: Context, initialIndex: Int = 0) {
            val playlist = com.suzu.downloader.data.repository.StreamPlaylistRepository.getPlaylist()
            if (playlist.isEmpty()) return
            val initialItem = playlist.getOrNull(initialIndex) ?: playlist.first()
            val intent = Intent(context, MediaViewerActivity::class.java).apply {
                putExtra(EXTRA_ITEM_ID, initialItem.id.hashCode().toLong())
                putExtra(EXTRA_FILE_NAME, initialItem.title)
                putExtra(EXTRA_MEDIA_URI, initialItem.url)
                putExtra(EXTRA_IS_VIDEO, initialItem.isVideo)
                putExtra(EXTRA_SOURCE_PLATFORM, initialItem.displayExt)
                putExtra(EXTRA_SOURCE_URL, initialItem.pageUrl)
                putExtra(EXTRA_THUMBNAIL_URI, initialItem.thumbnailUri)
                putExtra(EXTRA_TIMESTAMP, initialItem.timestamp)
                putExtra(EXTRA_FILE_SIZE, initialItem.sizeBytes ?: 0L)
                putExtra(EXTRA_IS_STREAMING, true)
                putExtra(EXTRA_PLAYLIST_MODE, true)
                putExtra(EXTRA_INITIAL_PLAYLIST_INDEX, initialIndex)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        fun startLocalPlaylist(context: Context, slides: List<MediaSlide>, initialIndex: Int = 0) {
            if (slides.isEmpty()) return
            pendingLocalPlaylistRef.set(slides)
            val safeIdx = initialIndex.coerceIn(0, slides.lastIndex)
            val initialSlide = slides[safeIdx]
            val intent = Intent(context, MediaViewerActivity::class.java).apply {
                putExtra(EXTRA_ITEM_ID, initialSlide.id)
                putExtra(EXTRA_FILE_NAME, initialSlide.fileName)
                putExtra(EXTRA_MEDIA_URI, initialSlide.mediaUri)
                putExtra(EXTRA_IS_VIDEO, initialSlide.isVideo)
                putExtra(EXTRA_SOURCE_PLATFORM, initialSlide.platform ?: "Lokal")
                putExtra(EXTRA_SOURCE_URL, initialSlide.sourceUrl)
                putExtra(EXTRA_THUMBNAIL_URI, initialSlide.thumbnailUri)
                putExtra(EXTRA_TIMESTAMP, initialSlide.timestamp)
                putExtra(EXTRA_FILE_SIZE, initialSlide.fileSize)
                putExtra(EXTRA_IS_STREAMING, false)
                putExtra(EXTRA_LOCAL_PLAYLIST_MODE, true)
                putExtra(EXTRA_INITIAL_PLAYLIST_INDEX, safeIdx)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }

        fun startExternal(context: Context, uri: Uri) {
            val mimeType = try {
                context.contentResolver.getType(uri) ?: "video/*"
            } catch (_: Exception) {
                "video/*"
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                setClass(context, MediaViewerActivity::class.java)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        var itemId = intent.getLongExtra(EXTRA_ITEM_ID, 0L)
        var fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()
        var mediaUri = intent.getStringExtra(EXTRA_MEDIA_URI).orEmpty()
        var isVideo = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)
        var sourcePlatform = intent.getStringExtra(EXTRA_SOURCE_PLATFORM).orEmpty()
        var sourceUrl = intent.getStringExtra(EXTRA_SOURCE_URL)
        val thumbnailUri = intent.getStringExtra(EXTRA_THUMBNAIL_URI)
        var timestamp = intent.getLongExtra(EXTRA_TIMESTAMP, 0L)
        var fileSize = intent.getLongExtra(EXTRA_FILE_SIZE, 0L)
        var isStreaming = intent.getBooleanExtra(EXTRA_IS_STREAMING, false)

        val incomingUri: Uri? = intent.data
        if (mediaUri.isBlank() && incomingUri != null) {
            mediaUri = incomingUri.toString()
            val scheme = incomingUri.scheme.orEmpty().lowercase()
            isStreaming = scheme == "http" || scheme == "https"
            if (itemId == 0L) {
                itemId = incomingUri.hashCode().toLong()
            }
            if (timestamp == 0L) {
                timestamp = System.currentTimeMillis()
            }
            if (sourcePlatform.isBlank()) {
                sourcePlatform = if (isStreaming) "Online" else "Lokal"
            }

            val mimeType = intent.type ?: try {
                contentResolver.getType(incomingUri)
            } catch (_: Exception) {
                null
            }
            val isAudioMime = mimeType?.startsWith("audio", ignoreCase = true) == true
            val isVideoMime = mimeType?.startsWith("video", ignoreCase = true) == true

            if (scheme == "content") {
                try {
                    contentResolver.query(incomingUri, null, null, null, null)?.use { cursor ->
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            if (nameIndex != -1 && fileName.isBlank()) {
                                fileName = cursor.getString(nameIndex).orEmpty()
                            }
                            if (sizeIndex != -1 && fileSize == 0L) {
                                fileSize = cursor.getLong(sizeIndex)
                            }
                        }
                    }
                } catch (_: Exception) {}
            }

            if (fileName.isBlank()) {
                fileName = incomingUri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: if (isAudioMime) "Audio_Lokal" else "Video_Lokal"
            }

            if (isVideoMime) {
                isVideo = true
            } else if (isAudioMime) {
                isVideo = false
            } else {
                val ext = fileName.substringAfterLast('.', "").lowercase()
                val audioExts = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus")
                isVideo = ext !in audioExts
            }
        }

        isStreamingActive = isStreaming
        val isPlaylistMode = intent.getBooleanExtra(EXTRA_PLAYLIST_MODE, false)
        val isLocalPlaylistMode = intent.getBooleanExtra(EXTRA_LOCAL_PLAYLIST_MODE, false)
        val streamHeadersJson = intent.getStringExtra(EXTRA_STREAM_HEADERS_JSON)
        val initialPlaylistIndex = intent.getIntExtra(EXTRA_INITIAL_PLAYLIST_INDEX, 0)
        streamHeadersMap.clear()

        isVideoSlide = isVideo

        val fallbackSlide = MediaSlide(
            id = itemId,
            fileName = fileName,
            mediaUri = mediaUri,
            isVideo = isVideo,
            thumbnailUri = thumbnailUri,
            platform = sourcePlatform,
            sourceUrl = sourceUrl,
            timestamp = timestamp,
            fileSize = fileSize,
        )

        slidesState = listOf(fallbackSlide)
        initialIndexState = 0

        if (isLocalPlaylistMode) {
            val localSlides = pendingLocalPlaylistRef.getAndSet(emptyList())
            if (localSlides.isNotEmpty()) {
                slidesState = localSlides
                initialIndexState = initialPlaylistIndex.coerceIn(0, (localSlides.size - 1).coerceAtLeast(0))
                isVideoSlide = localSlides[initialIndexState].isVideo
            }
        } else if (isPlaylistMode) {
            val playlist = com.suzu.downloader.data.repository.StreamPlaylistRepository.getPlaylist()
            if (playlist.isNotEmpty()) {
                val slideList = playlist.map { sniffed ->
                    val hMap = com.suzu.downloader.data.network.DualNetworkDataSourceFactory.parseHeadersJson(sniffed.headersJson)
                    if (hMap.isNotEmpty()) {
                        streamHeadersMap[sniffed.url] = hMap
                    }
                    MediaSlide(
                        id = sniffed.id.hashCode().toLong(),
                        fileName = sniffed.title,
                        mediaUri = sniffed.url,
                        isVideo = sniffed.isVideo,
                        thumbnailUri = sniffed.thumbnailUri,
                        platform = sniffed.displayExt,
                        sourceUrl = sniffed.pageUrl,
                        timestamp = sniffed.timestamp,
                        fileSize = sniffed.sizeBytes ?: 0L,
                    )
                }
                slidesState = slideList
                initialIndexState = initialPlaylistIndex.coerceIn(0, (slideList.size - 1).coerceAtLeast(0))
            }
        } else if (isStreaming) {
            val hMap = com.suzu.downloader.data.network.DualNetworkDataSourceFactory.parseHeadersJson(streamHeadersJson)
            if (hMap.isNotEmpty()) {
                streamHeadersMap[mediaUri] = hMap
            }
        } else {
            val clickedMime = DownloadFormatUtils.resolveMimeType(fileName, isVideo)
            val isClickedAudio = !isVideo && clickedMime.startsWith("audio")

            // Ambil slide saudara jika berasal dari postingan carousel yang sama.
            // HANYA kelompokkan file yang sejenis (gambar dengan gambar, atau video dengan video).
            // File audio TIDAK BOLEH dicampur ke dalam carousel slide gambar/video!
            if (!isClickedAudio) {
                lifecycleScope.launch {
                    val siblings = withContext(Dispatchers.IO) {
                        try {
                            val dao = AppDatabase.getInstance(applicationContext).downloadHistoryDao()
                            val fromUrl = if (!sourceUrl.isNullOrBlank()) {
                                dao.getCompletedBySourceUrl(sourceUrl)
                            } else emptyList()

                            if (fromUrl.size > 1) {
                                fromUrl
                            } else {
                                // Cek pola nama file carousel jika sourceUrl null (misal pasca reinstall)
                                val nameWithoutExt = fileName.substringBeforeLast('.')
                                val carouselRegex = Regex("""^(.*)_(?:slide_)?\d+$""", RegexOption.IGNORE_CASE)
                                val match = carouselRegex.find(nameWithoutExt)
                                if (match != null) {
                                    val basePrefix = match.groupValues[1]
                                    dao.getAllHistoryList().filter { entity ->
                                        entity.status == "COMPLETED" &&
                                        entity.fileName.substringBeforeLast('.').startsWith(basePrefix, ignoreCase = true)
                                    }
                                } else {
                                    fromUrl
                                }
                            }
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }

                    // Filter agar hanya menyertakan jenis media yang sama persis dengan yang sedang dibuka
                    val matchingSiblings = siblings.filter { entity ->
                        val entityMime = DownloadFormatUtils.resolveMimeType(entity.fileName, entity.isVideo)
                        val isEntityAudio = !entity.isVideo && entityMime.startsWith("audio")
                        if (isVideo) {
                            entity.isVideo
                        } else {
                            // Gambar: bukan video dan bukan file audio
                            !entity.isVideo && !isEntityAudio
                        }
                    }.sortedWith(compareBy { entity ->
                        val nameWithoutExt = entity.fileName.substringBeforeLast('.')
                        val regex = Regex("""\d+$""")
                        regex.find(nameWithoutExt)?.value?.toIntOrNull() ?: 0
                    })

                    if (matchingSiblings.size > 1) {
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
                            )
                        }
                        val foundIndex = slideList.indexOfFirst {
                            it.id == itemId || it.fileName.equals(fileName, ignoreCase = true)
                        }.coerceAtLeast(0)
                        slidesState = slideList
                        initialIndexState = foundIndex
                    }
                }
            }
        }

        applyImmersiveSystemBars(isVideoSlide && !isInPiPMode)

        setContent {
            SuzuDownloaderTheme {
                MediaViewerScreen(
                    slides = slidesState,
                    initialIndex = initialIndexState,
                    isInPiP = isInPiPMode,
                    onBackPressed = { finish() },
                    onPipRequested = { enterPiP() },
                    onOpenExternal = { slide -> openInExternalApp(slide) },
                    onShare = { slide -> shareMedia(slide) },
                    onOpenSourceUrl = { url -> openSourceUrl(url) },
                    isStreaming = isStreaming,
                    headersMap = streamHeadersMap,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isNavigatingAway = false
        applyImmersiveSystemBars(isVideoSlide && !isInPiPMode)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveSystemBars(isVideoSlide && !isInPiPMode)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isVideoSlide && !isNavigatingAway && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            enterPiP()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPiPMode = isInPictureInPictureMode
        applyImmersiveSystemBars(isVideoSlide && !isInPictureInPictureMode)
    }

    private fun applyImmersiveSystemBars(immersive: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (immersive) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun openSourceUrl(url: String) {
        if (url.isBlank()) return
        try {
            isNavigatingAway = true
            val intent = com.suzu.downloader.ui.browser.BrowserActivity.createIntent(this, url).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
            isNavigatingAway = false
            val locContext = LocaleHelper.getLocalizedContext(this)
            Toast.makeText(this, locContext.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
        }
    }

    private fun enterPiP() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val pipParams = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(pipParams)
            } catch (e: Exception) {
                // Fallback rasio default jika aspek rasio ditolak oleh OS
                try {
                    enterPictureInPictureMode(PictureInPictureParams.Builder().build())
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun openInExternalApp(slide: MediaSlide) {
        val locContext = LocaleHelper.getLocalizedContext(this)
        if (slide.mediaUri.isBlank()) {
            Toast.makeText(this, locContext.getString(R.string.viewer_error_load), Toast.LENGTH_SHORT).show()
            return
        }

        val isHttp = slide.mediaUri.startsWith("http://", ignoreCase = true) ||
                slide.mediaUri.startsWith("https://", ignoreCase = true)

        // Pengaman: Tautan streaming bertoken/anti-hotlink CDN tidak dapat diputar di pemutar eksternal
        if (isStreamingActive || isHttp) {
            val lower = slide.mediaUri.lowercase()
            val hasTokenOrCdn = lower.contains("token=") || lower.contains("expiry=") ||
                    lower.contains("cloudatacdn") || lower.contains("nekopoi") ||
                    streamHeadersMap.isNotEmpty()
            if (hasTokenOrCdn) {
                Toast.makeText(this, locContext.getString(R.string.stream_external_unsupported_warning), Toast.LENGTH_LONG).show()
                return
            }
        }

        try {
            isNavigatingAway = true
            val rawUri = Uri.parse(slide.mediaUri)
            val uri = if (rawUri.scheme.equals("file", ignoreCase = true)) {
                val file = File(rawUri.path.orEmpty())
                if (file.exists()) {
                    FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                } else rawUri
            } else rawUri

            val mimeType = DownloadFormatUtils.resolveMimeType(slide.fileName, slide.isVideo)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
            isNavigatingAway = false
            Toast.makeText(this, locContext.getString(R.string.opening_file, slide.fileName), Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareMedia(slide: MediaSlide) {
        val locContext = LocaleHelper.getLocalizedContext(this)
        if (slide.mediaUri.isBlank()) return

        val isHttp = slide.mediaUri.startsWith("http://", ignoreCase = true) ||
                slide.mediaUri.startsWith("https://", ignoreCase = true)

        try {
            isNavigatingAway = true
            if (isHttp || isStreamingActive) {
                // Pengaman mode streaming: bagikan sebagai URL teks agar tidak crash / ditolak intent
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
                startActivity(
                    Intent.createChooser(shareIntent, locContext.getString(R.string.stream_share_link))
                )
            } else {
                val rawUri = Uri.parse(slide.mediaUri)
                val uri = if (rawUri.scheme.equals("file", ignoreCase = true)) {
                    val file = File(rawUri.path.orEmpty())
                    if (file.exists()) {
                        FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                    } else rawUri
                } else rawUri

                val mimeType = DownloadFormatUtils.resolveMimeType(slide.fileName, slide.isVideo)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(
                    Intent.createChooser(shareIntent, locContext.getString(R.string.share_media))
                )
            }
        } catch (_: Exception) {
            isNavigatingAway = false
            Toast.makeText(this, locContext.getString(R.string.opening_file, slide.fileName), Toast.LENGTH_SHORT).show()
        }
    }
}
