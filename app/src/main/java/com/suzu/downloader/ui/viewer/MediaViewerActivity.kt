package com.suzu.downloader.ui.viewer

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.ui.theme.SuzuActivityTheme
import com.suzu.downloader.ui.util.LocaleHelper
import kotlinx.coroutines.launch

class MediaViewerActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapBaseContext(newBase))
    }

    override fun applyOverrideConfiguration(overrideConfiguration: Configuration?) {
        LocaleHelper.applyOverrideLocale(this, overrideConfiguration)
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    private var isInPiPMode by mutableStateOf(false)
    private var isVideoSlide by mutableStateOf(false)
    private var allowAutoEnterPiP by mutableStateOf(false)
    private var pipAspectRatio by mutableStateOf(Rational(16, 9))
    private var pipSourceRect by mutableStateOf<Rect?>(null)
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
        const val EXTRA_EPHEMERAL_STREAM_PLAYLIST_MODE = "extra_ephemeral_stream_playlist_mode"
        const val EXTRA_LOCAL_PLAYLIST_MODE = "extra_local_playlist_mode"
        const val EXTRA_INITIAL_PLAYLIST_INDEX = "extra_initial_playlist_index"
        const val EXTRA_IS_VAULT = "extra_is_vault"

        private val fallbackPlaylistStore = LocalPlaylistStore()

        private fun resolvePlaylistStore(context: Context): LocalPlaylistStore {
            val app = context.applicationContext as? com.suzu.downloader.SuzuApplication
            return app?.container?.localPlaylistStore ?: fallbackPlaylistStore
        }

        fun start(context: Context, item: DownloadHistoryItem) {
            val mainActivity = context.findMainActivity()
            if (mainActivity != null) {
                mainActivity.openHistoryItemInViewer(item)
                return
            }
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
                putExtra(EXTRA_IS_VAULT, item.isVault)
                if (context.findActivity() == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }

        fun startOnlineStream(context: Context, item: com.suzu.downloader.sniffer.SniffedMediaItem) {
            val mainActivity = context.findMainActivity()
            if (mainActivity != null) {
                mainActivity.openOnlineStreamInViewer(item)
                return
            }
            val streamPlatform = when {
                item.isHls -> "HLS"
                item.isDash -> "DASH"
                else -> item.displayExt
            }
            val intent = Intent(context, MediaViewerActivity::class.java).apply {
                putExtra(EXTRA_ITEM_ID, item.id.hashCode().toLong())
                putExtra(EXTRA_FILE_NAME, item.title)
                putExtra(EXTRA_MEDIA_URI, item.effectiveMediaUrl)
                putExtra(EXTRA_IS_VIDEO, item.isVideo)
                putExtra(EXTRA_SOURCE_PLATFORM, streamPlatform)
                putExtra(EXTRA_SOURCE_URL, item.pageUrl)
                putExtra(EXTRA_THUMBNAIL_URI, item.thumbnailUri)
                putExtra(EXTRA_TIMESTAMP, item.timestamp)
                putExtra(EXTRA_FILE_SIZE, item.sizeBytes ?: 0L)
                putExtra(EXTRA_IS_STREAMING, true)
                putExtra(EXTRA_STREAM_HEADERS_JSON, item.headersJson)
                if (context.findActivity() == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }

        fun startOnlineStreamPlaylist(
            context: Context,
            items: List<com.suzu.downloader.sniffer.SniffedMediaItem>,
            initialIndex: Int = 0,
        ) {
            if (items.isEmpty()) return
            if (items.size == 1) {
                startOnlineStream(context, items.first())
                return
            }
            val safeIdx = initialIndex.coerceIn(0, items.lastIndex)
            val mainActivity = context.findMainActivity()
            if (mainActivity != null) {
                mainActivity.openOnlineStreamPlaylistInViewer(items, safeIdx)
                return
            }
            resolvePlaylistStore(context).setPendingStreamPlaylist(items)
            val initialItem = items[safeIdx]
            val intent = Intent(context, MediaViewerActivity::class.java).apply {
                putExtra(EXTRA_ITEM_ID, initialItem.id.hashCode().toLong())
                putExtra(EXTRA_FILE_NAME, initialItem.title)
                putExtra(EXTRA_MEDIA_URI, initialItem.effectiveMediaUrl)
                putExtra(EXTRA_IS_VIDEO, initialItem.isVideo)
                putExtra(EXTRA_SOURCE_PLATFORM, initialItem.displayExt)
                putExtra(EXTRA_SOURCE_URL, initialItem.pageUrl)
                putExtra(EXTRA_THUMBNAIL_URI, initialItem.thumbnailUri)
                putExtra(EXTRA_TIMESTAMP, initialItem.timestamp)
                putExtra(EXTRA_FILE_SIZE, initialItem.sizeBytes ?: 0L)
                putExtra(EXTRA_IS_STREAMING, true)
                putExtra(EXTRA_EPHEMERAL_STREAM_PLAYLIST_MODE, true)
                putExtra(EXTRA_INITIAL_PLAYLIST_INDEX, safeIdx)
                if (context.findActivity() == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }

        fun startPlaylist(context: Context, initialIndex: Int = 0) {
            val mainActivity = context.findMainActivity()
            if (mainActivity != null) {
                mainActivity.openPlaylistInViewer(initialIndex)
                return
            }
            val playlist = com.suzu.downloader.data.repository.StreamPlaylistRepository.getPlaylist()
            if (playlist.isEmpty()) return
            val initialItem = playlist.getOrNull(initialIndex) ?: playlist.first()
            val intent = Intent(context, MediaViewerActivity::class.java).apply {
                putExtra(EXTRA_ITEM_ID, initialItem.id.hashCode().toLong())
                putExtra(EXTRA_FILE_NAME, initialItem.title)
                putExtra(EXTRA_MEDIA_URI, initialItem.effectiveMediaUrl)
                putExtra(EXTRA_IS_VIDEO, initialItem.isVideo)
                putExtra(EXTRA_SOURCE_PLATFORM, initialItem.displayExt)
                putExtra(EXTRA_SOURCE_URL, initialItem.pageUrl)
                putExtra(EXTRA_THUMBNAIL_URI, initialItem.thumbnailUri)
                putExtra(EXTRA_TIMESTAMP, initialItem.timestamp)
                putExtra(EXTRA_FILE_SIZE, initialItem.sizeBytes ?: 0L)
                putExtra(EXTRA_IS_STREAMING, true)
                putExtra(EXTRA_PLAYLIST_MODE, true)
                putExtra(EXTRA_INITIAL_PLAYLIST_INDEX, initialIndex)
                if (context.findActivity() == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }

        fun startLocalPlaylist(context: Context, slides: List<MediaSlide>, initialIndex: Int = 0) {
            if (slides.isEmpty()) return
            val mainActivity = context.findMainActivity()
            if (mainActivity != null) {
                mainActivity.openLocalPlaylistInViewer(slides, initialIndex)
                return
            }
            resolvePlaylistStore(context).setPendingPlaylist(slides)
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
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context.findActivity() == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }

        fun startExternal(context: Context, uri: Uri) {
            val mainActivity = context.findMainActivity()
            if (mainActivity != null) {
                mainActivity.openExternalInViewer(uri)
                return
            }
            val mimeType = try {
                context.contentResolver.getType(uri) ?: "video/*"
            } catch (_: Exception) {
                "video/*"
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                setClass(context, MediaViewerActivity::class.java)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context.findActivity() == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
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
        MediaViewerHelper.configureDisplayCutout(this)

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
            val (builtSlide, builtStreaming) = MediaViewerHelper.buildExternalSlide(this, incomingUri, intent.type)
            itemId = builtSlide.id
            fileName = builtSlide.fileName
            mediaUri = builtSlide.mediaUri
            isVideo = builtSlide.isVideo
            sourcePlatform = builtSlide.platform.orEmpty()
            sourceUrl = builtSlide.sourceUrl
            timestamp = builtSlide.timestamp
            fileSize = builtSlide.fileSize
            isStreaming = builtStreaming
        }

        isStreamingActive = isStreaming
        val isPlaylistMode = intent.getBooleanExtra(EXTRA_PLAYLIST_MODE, false)
        val isEphemeralStreamPlaylistMode = intent.getBooleanExtra(EXTRA_EPHEMERAL_STREAM_PLAYLIST_MODE, false)
        val isLocalPlaylistMode = intent.getBooleanExtra(EXTRA_LOCAL_PLAYLIST_MODE, false)
        val streamHeadersJson = intent.getStringExtra(EXTRA_STREAM_HEADERS_JSON)
        val initialPlaylistIndex = intent.getIntExtra(EXTRA_INITIAL_PLAYLIST_INDEX, 0)
        val extraIsVault = intent.getBooleanExtra(EXTRA_IS_VAULT, false)
        streamHeadersMap.clear()

        isVideoSlide = isVideo || isStreaming

        val isVaultDirect = extraIsVault || MediaViewerHelper.isVaultUri(this, mediaUri)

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
            isVault = isVaultDirect,
        )

        slidesState = listOf(fallbackSlide)
        initialIndexState = 0

        if (isLocalPlaylistMode) {
            val localSlides = resolvePlaylistStore(this).consumePendingPlaylist()
            if (localSlides.isNotEmpty()) {
                slidesState = localSlides
                initialIndexState = initialPlaylistIndex.coerceIn(0, (localSlides.size - 1).coerceAtLeast(0))
                isVideoSlide = localSlides[initialIndexState].isVideo
            }
        } else if (isEphemeralStreamPlaylistMode) {
            val playlist = resolvePlaylistStore(this).consumePendingStreamPlaylist()
            if (playlist.isNotEmpty()) {
                val slideList = playlist.map { sniffed ->
                    val streamUrl = sniffed.effectiveMediaUrl
                    val hMap = com.suzu.downloader.data.network.DualNetworkDataSourceFactory
                        .parseHeadersJson(sniffed.headersJson)
                        .toMutableMap()
                    if (!hMap.containsKey("Cookie")) {
                        val liveCookie = runCatching {
                            android.webkit.CookieManager.getInstance().getCookie(streamUrl)
                                ?: sniffed.pageUrl.takeIf { it.isNotBlank() }?.let {
                                    android.webkit.CookieManager.getInstance().getCookie(it)
                                }
                        }.getOrNull()
                        if (!liveCookie.isNullOrBlank()) hMap["Cookie"] = liveCookie
                    }
                    if (hMap.isNotEmpty()) {
                        streamHeadersMap[streamUrl] = hMap
                    }
                    val platformTag = when {
                        sniffed.isHls -> "HLS"
                        sniffed.isDash -> "DASH"
                        else -> sniffed.displayExt
                    }
                    MediaSlide(
                        id = sniffed.id.hashCode().toLong(),
                        fileName = sniffed.title,
                        mediaUri = streamUrl,
                        isVideo = sniffed.isVideo,
                        thumbnailUri = sniffed.thumbnailUri,
                        platform = platformTag,
                        sourceUrl = sniffed.pageUrl,
                        timestamp = sniffed.timestamp,
                        fileSize = sniffed.sizeBytes ?: 0L,
                    )
                }
                slidesState = slideList
                initialIndexState = initialPlaylistIndex.coerceIn(0, (slideList.size - 1).coerceAtLeast(0))
                isVideoSlide = slideList[initialIndexState].isVideo
            }
        } else if (isPlaylistMode) {
            val playlist = com.suzu.downloader.data.repository.StreamPlaylistRepository.getPlaylist()
            if (playlist.isNotEmpty()) {
                val slideList = playlist.map { sniffed ->
                    val streamUrl = sniffed.effectiveMediaUrl
                    val hMap = com.suzu.downloader.data.network.DualNetworkDataSourceFactory
                        .parseHeadersJson(sniffed.headersJson)
                        .toMutableMap()
                    if (!hMap.containsKey("Cookie")) {
                        val liveCookie = runCatching {
                            android.webkit.CookieManager.getInstance().getCookie(streamUrl)
                                ?: sniffed.pageUrl.takeIf { it.isNotBlank() }?.let {
                                    android.webkit.CookieManager.getInstance().getCookie(it)
                                }
                        }.getOrNull()
                        if (!liveCookie.isNullOrBlank()) hMap["Cookie"] = liveCookie
                    }
                    if (hMap.isNotEmpty()) {
                        streamHeadersMap[streamUrl] = hMap
                    }
                    val platformTag = when {
                        sniffed.isHls -> "HLS"
                        sniffed.isDash -> "DASH"
                        else -> sniffed.displayExt
                    }
                    MediaSlide(
                        id = sniffed.id.hashCode().toLong(),
                        fileName = sniffed.title,
                        mediaUri = streamUrl,
                        isVideo = sniffed.isVideo,
                        thumbnailUri = sniffed.thumbnailUri,
                        platform = platformTag,
                        sourceUrl = sniffed.pageUrl,
                        timestamp = sniffed.timestamp,
                        fileSize = sniffed.sizeBytes ?: 0L,
                    )
                }
                slidesState = slideList
                initialIndexState = initialPlaylistIndex.coerceIn(0, (slideList.size - 1).coerceAtLeast(0))
            }
        } else if (isStreaming) {
            val hMap = com.suzu.downloader.data.network.DualNetworkDataSourceFactory
                .parseHeadersJson(streamHeadersJson)
                .toMutableMap()
            if (!hMap.containsKey("Cookie")) {
                val liveCookie = runCatching {
                    android.webkit.CookieManager.getInstance().getCookie(mediaUri)
                        ?: sourceUrl?.takeIf { it.isNotBlank() }?.let {
                            android.webkit.CookieManager.getInstance().getCookie(it)
                        }
                }.getOrNull()
                if (!liveCookie.isNullOrBlank()) hMap["Cookie"] = liveCookie
            }
            if (hMap.isNotEmpty()) {
                streamHeadersMap[mediaUri] = hMap
            }
        } else {
            lifecycleScope.launch {
                val resolved = MediaViewerHelper.resolveSiblingSlidesForHistoryItem(
                    appContext = applicationContext,
                    itemId = itemId,
                    fileName = fileName,
                    isVideo = isVideo,
                    sourceUrl = sourceUrl,
                    isVault = isVaultDirect,
                )
                if (resolved != null) {
                    slidesState = resolved.first
                    initialIndexState = resolved.second
                }
            }
        }

        val isVaultMedia = isVaultDirect || slidesState.any { it.isVault }
        MediaViewerHelper.setSecureWindow(window, isVaultMedia)

        MediaViewerHelper.applyImmersiveSystemBars(this, isVideoSlide && !isInPiPMode)

        setContent {
            SuzuActivityTheme(syncSystemBars = false) {
                MediaViewerScreen(
                    slides = slidesState,
                    initialIndex = initialIndexState,
                    isInPiP = isInPiPMode,
                    onBackPressed = { finish() },
                    onPipRequested = {
                        MediaViewerHelper.enterPiP(
                            activity = this,
                            aspectRatio = pipAspectRatio,
                            sourceRectHint = pipSourceRect,
                            autoEnterEnabled = allowAutoEnterPiP,
                        )
                    },
                    onOpenExternal = { slide ->
                        MediaViewerHelper.openInExternalApp(
                            activity = this,
                            slide = slide,
                            isStreamingActive = isStreamingActive,
                            streamHeadersMap = streamHeadersMap,
                            onNavigatingAway = { isNavigatingAway = it },
                        )
                    },
                    onShare = { slide ->
                        MediaViewerHelper.shareMedia(
                            activity = this,
                            slide = slide,
                            isStreamingActive = isStreamingActive,
                            onNavigatingAway = { isNavigatingAway = it },
                        )
                    },
                    onOpenSourceUrl = { url ->
                        MediaViewerHelper.openSourceUrl(this, url) { isNavigatingAway = it }
                    },
                    onOpenExternalUrl = { url ->
                        MediaViewerHelper.openExternalUrl(this, url) { isNavigatingAway = it }
                    },
                    isStreaming = isStreaming,
                    headersMap = streamHeadersMap,
                    onActiveSlideIsVideoChanged = { activeIsVideo ->
                        isVideoSlide = activeIsVideo
                        MediaViewerHelper.applyImmersiveSystemBars(this, activeIsVideo && !isInPiPMode)
                    },
                    onPiPConfigChanged = { autoEnter, aspectRatio, sourceRect ->
                        allowAutoEnterPiP = autoEnter
                        pipAspectRatio = aspectRatio
                        pipSourceRect = sourceRect
                        MediaViewerHelper.updatePiPParams(
                            activity = this,
                            autoEnterEnabled = autoEnter && !isInPiPMode,
                            aspectRatio = aspectRatio,
                            sourceRectHint = sourceRect,
                        )
                    },
                    onNavigatingAway = { isNavigatingAway = it },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isNavigatingAway = false
        com.suzu.downloader.util.MusicSearchHelper.stopActiveSession()
        com.suzu.downloader.service.PlaybackService.setSearchingMusicMode(false)
        MediaViewerHelper.applyImmersiveSystemBars(this, isVideoSlide && !isInPiPMode)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            MediaViewerHelper.applyImmersiveSystemBars(this, isVideoSlide && !isInPiPMode)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Pada Android 12+ (API 31+), setAutoEnterEnabled(true) menangani swipe-home ke PiP secara langsung
        // tanpa jeda transisi gestur; onUserLeaveHint dipakai sebagai fallback pada Android 8-11.
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
            isVideoSlide &&
            allowAutoEnterPiP &&
            !isNavigatingAway
        ) {
            MediaViewerHelper.enterPiP(
                activity = this,
                aspectRatio = pipAspectRatio,
                sourceRectHint = pipSourceRect,
            )
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPiPMode = isInPictureInPictureMode
        MediaViewerHelper.applyImmersiveSystemBars(this, isVideoSlide && !isInPictureInPictureMode)
        MediaViewerHelper.updatePiPParams(
            activity = this,
            autoEnterEnabled = allowAutoEnterPiP && !isInPictureInPictureMode,
            aspectRatio = pipAspectRatio,
            sourceRectHint = pipSourceRect,
        )
    }
}