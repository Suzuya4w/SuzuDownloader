package com.suzu.downloader.ui.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.suzu.downloader.R
import com.suzu.downloader.adblock.BraveAdblockManager
import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.network.LocalDohProxyServer
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.preferences.BrowserSearchEngine
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.BrowserBookmarkRepository
import com.suzu.downloader.data.repository.SnifferCacheRepository
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.sniffer.SnifferMetadataResolver
import com.suzu.downloader.sniffer.WebMediaSniffer
import com.suzu.downloader.ui.browser.BrowserMediaUtils.isSameMediaUrl
import com.suzu.downloader.ui.browser.BrowserMediaUtils.isWafChallengeUrl
import com.suzu.downloader.ui.browser.BrowserMediaUtils.openInCustomTabsOrExternal
import com.suzu.downloader.ui.browser.BrowserMediaUtils.resolveDownloadFileName
import com.suzu.downloader.ui.browser.BrowserMediaUtils.selectBetterMediaTitle
import com.suzu.downloader.ui.components.AudioMixerBottomSheet
import com.suzu.downloader.ui.theme.SuzuActivityTheme
import com.suzu.downloader.ui.util.LocaleHelper
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayInputStream
import java.net.URLEncoder

class BrowserActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapBaseContext(newBase))
    }

    override fun applyOverrideConfiguration(overrideConfiguration: Configuration?) {
        LocaleHelper.applyOverrideLocale(this, overrideConfiguration)
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    companion object {
        const val EXTRA_INITIAL_URL = "extra_initial_url"
        const val DEFAULT_HOME_URL = "https://www.google.com"

        internal val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "avif")
        internal val MEDIA_EXTENSIONS = setOf("mp4", "m3u8", "mpd", "ts", "m4s", "webm", "mp3", "m4a", "aac", "ogg", "mkv")

        internal fun extractUrlExtension(lowerUrl: String): String {
            val clean = lowerUrl.substringBefore('?').substringBefore('#')
            val lastSlash = clean.lastIndexOf('/')
            val lastDot = clean.lastIndexOf('.')
            if (lastDot <= lastSlash || lastDot == clean.lastIndex) return ""
            return clean.substring(lastDot + 1)
        }

        fun createIntent(context: Context, initialUrl: String? = null): Intent {
            return Intent(context, BrowserActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (!initialUrl.isNullOrBlank()) {
                    putExtra(EXTRA_INITIAL_URL, initialUrl)
                }
            }
        }

        internal val activeBrowserScreens = java.util.concurrent.atomic.AtomicInteger(0)

        private fun normalizeInitialUrl(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return null
            return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }

    private var pendingExternalNavigation by mutableStateOf<Pair<Long, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val defaultHomeUrl = UserPreferencesRepository.getBrowserSearchEngineSync(this).homeUrl
        val initialUrl = normalizeInitialUrl(intent.getStringExtra(EXTRA_INITIAL_URL)) ?: defaultHomeUrl

        setContent {
            SuzuActivityTheme {
                BrowserScreen(
                    initialUrl = initialUrl,
                    pendingExternalNavigation = pendingExternalNavigation,
                    onExternalNavigationConsumed = { pendingExternalNavigation = null },
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val targetUrl = normalizeInitialUrl(intent.getStringExtra(EXTRA_INITIAL_URL))
        if (!targetUrl.isNullOrBlank()) {
            pendingExternalNavigation = System.nanoTime() to targetUrl
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    initialUrl: String,
    pendingExternalNavigation: Pair<Long, String>? = null,
    onExternalNavigationConsumed: () -> Unit = {},
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val sessionStartMs = remember { System.currentTimeMillis() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        SnifferCacheRepository.init(context.applicationContext)
        BrowserBookmarkRepository.init(context.applicationContext)
    }
    val cachedSnifferItems by SnifferCacheRepository.cachedItems.collectAsState()
    val browserBookmarks by BrowserBookmarkRepository.bookmarks.collectAsState()
    val searchEngine by remember { UserPreferencesRepository.observeBrowserSearchEngine(context) }.collectAsState()
    var showSearchEngineDialog by remember { mutableStateOf(false) }
    val adblockManager = remember {
        (context.applicationContext as? com.suzu.downloader.SuzuApplication)?.container?.adblockManager
            ?: BraveAdblockManager.getInstance(context)
    }
    val userAgentRef = remember { java.util.concurrent.atomic.AtomicReference("") }

    // Multi-Tab State
    val tabs = remember { mutableStateListOf(BrowserTab(initialUrl = initialUrl)) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    var rendererRecoveryVersion by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val resolvedTab = tabs.find { it.id == activeTabId } ?: tabs.firstOrNull()
    val activeTab = resolvedTab ?: remember { BrowserTab(initialUrl = searchEngine.homeUrl) }
    val activeTabRef = remember { java.util.concurrent.atomic.AtomicReference(activeTab) }
    androidx.compose.runtime.SideEffect {
        activeTabRef.set(activeTab)
    }

    // Batasi konkurensi probe & metadata sniffer agar tidak berebut bandwidth/decoder dengan stream aktif
    val probeSemaphore = remember { Semaphore(2) }
    val metadataSemaphore = remember { Semaphore(2) }
    val frameExtractSemaphore = remember { Semaphore(1) }
    val metadataResolveJobs = remember { mutableMapOf<String, kotlinx.coroutines.Job>() }
    val deletedSnifferIds = remember { java.util.Collections.synchronizedSet(mutableSetOf<String>()) }
    var shieldsEnabled by remember { mutableStateOf(true) }

    fun cancelMetadataJob(itemId: String) {
        metadataResolveJobs.remove(itemId)?.cancel()
    }

    fun cancelAllMetadataJobs() {
        metadataResolveJobs.values.forEach { it.cancel() }
        metadataResolveJobs.clear()
    }

    fun registerMetadataJob(itemId: String, job: kotlinx.coroutines.Job) {
        metadataResolveJobs.put(itemId, job)?.cancel()
        job.invokeOnCompletion {
            mainHandler.post {
                if (metadataResolveJobs[itemId] === job) {
                    metadataResolveJobs.remove(itemId)
                }
            }
        }
    }

    fun mergeResolvedMetadata(current: SniffedMediaItem, resolved: SniffedMediaItem): SniffedMediaItem {
        val mergedTitle = if (current.title.isNotBlank() && current.title != resolved.title) {
            selectBetterMediaTitle(current.title, resolved.title)
        } else {
            resolved.title.ifBlank { current.title }
        }
        return current.copy(
            title = mergedTitle,
            mimeType = resolved.mimeType ?: current.mimeType,
            isHls = resolved.isHls,
            isDash = resolved.isDash,
            isVideo = resolved.isVideo,
            sizeBytes = resolved.sizeBytes?.takeIf { it > 0L } ?: current.sizeBytes,
            quality = resolved.quality?.takeIf { it.isNotBlank() } ?: current.quality,
            durationMs = resolved.durationMs?.takeIf { it > 0L } ?: current.durationMs,
            thumbnailUri = resolved.thumbnailUri?.takeIf { it.isNotBlank() } ?: current.thumbnailUri,
            hlsVariants = resolved.hlsVariants.ifEmpty { current.hlsVariants },
            selectedVariantUrl = current.selectedVariantUrl ?: resolved.selectedVariantUrl,
            httpStatusCode = resolved.httpStatusCode ?: current.httpStatusCode,
            customGroup = current.customGroup ?: resolved.customGroup,
            isResolvingMetadata = false,
        )
    }

    fun applyResolvedMetadataIfAlive(
        targetTab: BrowserTab?,
        itemId: String,
        resolved: SniffedMediaItem,
    ): Boolean {
        if (itemId in deletedSnifferIds) return false
        var updatedInTabs = false
        var finalItem = resolved.copy(isResolvingMetadata = false)
        val candidateTabs = if (targetTab != null) listOf(targetTab) else tabs.toList()
        candidateTabs.forEach { tab ->
            val idx = tab.detectedMediaList.indexOfFirst { it.id == itemId }
            if (idx >= 0) {
                val merged = mergeResolvedMetadata(tab.detectedMediaList[idx], finalItem)
                tab.detectedMediaList[idx] = merged
                finalItem = merged
                updatedInTabs = true
            }
        }
        val updatedInCache = SnifferCacheRepository.updateIfPresent(finalItem)
        if (updatedInTabs || updatedInCache) {
            com.suzu.downloader.data.repository.StreamPlaylistRepository.updateItem(finalItem)
            return true
        }
        return false
    }
    val shieldsEnabledRef = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    androidx.compose.runtime.SideEffect {
        shieldsEnabledRef.set(shieldsEnabled)
    }

    fun buildBlockedWebResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        403,
        "Blocked",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0)),
    )

    fun incrementBlockedAds(tab: BrowserTab) {
        tab.pendingBlockedAds.incrementAndGet()
        if (tab.blockedAdsFlushScheduled.compareAndSet(false, true)) {
            mainHandler.postDelayed(
                {
                    tab.blockedAdsFlushScheduled.set(false)
                    val delta = tab.pendingBlockedAds.getAndSet(0)
                    if (delta > 0) {
                        tab.blockedAdsCount += delta
                    }
                },
                250L,
            )
        }
    }

    // Daftarkan ServiceWorkerClientCompat sekali saja di level BrowserScreen (singleton per proses)
    // agar tidak tertimpa saat tab baru dibuat dan tidak menahan referensi tab yang sudah ditutup.
    androidx.compose.runtime.DisposableEffect(adblockManager) {
        BrowserActivity.activeBrowserScreens.incrementAndGet()
        val swSupported = WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)
        if (swSupported) {
            try {
                ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(
                    object : ServiceWorkerClientCompat() {
                        override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                            val swUrl = request.url?.toString().orEmpty()
                            val swHeaders = request.requestHeaders.orEmpty()
                            val swRef = swHeaders["Referer"] ?: swHeaders["referer"] ?: ""
                            val fallbackTab = activeTabRef.get()
                            val sourceUrl = swRef.ifBlank { fallbackTab?.activeUrlRef?.get().orEmpty() }
                            val swMethod = request.method ?: "GET"
                            if (shieldsEnabledRef.get() &&
                                !swMethod.equals("OPTIONS", ignoreCase = true) &&
                                !BraveAdblockManager.isChallengeUrl(swUrl) &&
                                !BraveAdblockManager.isChallengeUrl(swRef) &&
                                adblockManager.shouldBlockRequest(
                                    url = swUrl,
                                    sourceUrl = sourceUrl,
                                    requestType = "other",
                                    method = swMethod,
                                )
                            ) {
                                mainHandler.post {
                                    val refHost = runCatching { java.net.URI(swRef).host?.lowercase() }.getOrNull()
                                    val matchedTab = if (!refHost.isNullOrBlank()) {
                                        tabs.firstOrNull { candidate ->
                                            val candidateHost = runCatching {
                                                java.net.URI(candidate.activeUrlRef.get().orEmpty()).host?.lowercase()
                                            }.getOrNull()
                                            candidateHost == refHost
                                        }
                                    } else {
                                        null
                                    }
                                    val targetTab = matchedTab
                                        ?: tabs.firstOrNull { it.id == activeTabId }
                                        ?: activeTabRef.get()
                                    targetTab?.let { incrementBlockedAds(it) }
                                }
                                return buildBlockedWebResponse()
                            }
                            return null
                        }
                    }
                )
            } catch (_: Throwable) {}
        }
        onDispose {
            val remainingOwners = BrowserActivity.activeBrowserScreens.decrementAndGet()
            if (swSupported && remainingOwners <= 0) {
                try {
                    ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(null)
                } catch (_: Throwable) {}
            }
        }
    }

    var inputUrlText by remember { mutableStateOf(activeTab.url) }
    var showSnifferSheet by remember { mutableStateOf(false) }
    var showTabSwitcherSheet by remember { mutableStateOf(false) }
    var showShieldsDialog by remember { mutableStateOf(false) }
    var showAudioMixerSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    val streamVolume by remember {
        com.suzu.downloader.data.preferences.UserPreferencesRepository.observeStreamVolume(context)
    }.collectAsState()
    val streamVolumeRef = remember { java.util.concurrent.atomic.AtomicReference(1f) }
    androidx.compose.runtime.SideEffect {
        streamVolumeRef.set(streamVolume)
    }
    var customFullscreenView by remember { mutableStateOf<Pair<View, WebChromeClient.CustomViewCallback>?>(null) }
    val musicVolume by remember {
        com.suzu.downloader.data.preferences.UserPreferencesRepository.observeMusicVolume(context)
    }.collectAsState()
    val backgroundMusicState by PlaybackService.playbackState.collectAsState()
    var isUpdatingAdblock by remember { mutableStateOf(false) }
    val lastAdblockUpdateTs by remember {
        com.suzu.downloader.data.preferences.UserPreferencesRepository.observeLastAdblockUpdateTimestamp(context)
    }.collectAsState()
    var pendingSslPrompt by remember { mutableStateOf<Pair<String, SslErrorHandler>?>(null) }
    var pendingLinkContext by remember { mutableStateOf<WebViewLinkContextTarget?>(null) }
    val trustedSslHosts = remember { mutableStateListOf<String>() }

    // Hybrid LRU Cache untuk maksimum 2 instance WebView aktif di memori
    val liveWebViews = remember { mutableMapOf<String, WebView>() }
    val liveTabLruList = remember { mutableListOf<String>() }
    val tabSniffers = remember { mutableMapOf<String, WebMediaSniffer>() }
    val pendingProbeWebViews = remember { mutableSetOf<WebView>() }

    val linkHrefHandler = remember {
        android.os.Handler(android.os.Looper.getMainLooper()) { msg ->
            val hitType = msg.arg1
            val fallbackExtra = msg.obj as? String
            val hrefUrl = msg.data?.getString("url")?.takeIf { it.isNotBlank() }
                ?: if (hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE) fallbackExtra else null
            val imageSrc = msg.data?.getString("src")?.takeIf { it.isNotBlank() }
                ?: if (hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) fallbackExtra else null
            val linkTitle = msg.data?.getString("title")?.takeIf { it.isNotBlank() }
            val validLink = hrefUrl?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
            val validImage = imageSrc?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
            if (validLink != null || validImage != null) {
                pendingLinkContext = WebViewLinkContextTarget(
                    linkUrl = validLink,
                    imageUrl = validImage,
                    title = linkTitle,
                )
            }
            true
        }
    }

    // Local DoH / Upstream Proxy Tunnel via ProxyController agar seluruh request GET & POST memakai TLS BoringSSL Chromium asli
    val netConfig = remember { NetworkClientProvider.currentConfig }
    val needsTunnel = remember(netConfig) {
        (netConfig.dohMode != DohMode.SYSTEM ||
            (netConfig.proxyType != AppProxyType.NONE && netConfig.proxyHost.isNotBlank())) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
    }
    var isProxyReady by remember { mutableStateOf(!needsTunnel) }

    androidx.compose.runtime.DisposableEffect(needsTunnel, netConfig) {
        var startedServer: LocalDohProxyServer? = null
        if (needsTunnel) {
            isProxyReady = false
            try {
                val server = LocalDohProxyServer(netConfig)
                val port = server.start()
                startedServer = server
                val proxyConfig = ProxyConfig.Builder()
                    .addProxyRule("http://127.0.0.1:$port")
                    .addBypassRule("localhost")
                    .addBypassRule("127.0.0.1")
                    .addBypassRule("[::1]")
                    .build()
                ProxyController.getInstance().setProxyOverride(
                    proxyConfig,
                    { runnable -> mainHandler.post(runnable) },
                    { isProxyReady = true },
                )
            } catch (_: Throwable) {
                startedServer?.stop()
                startedServer = null
                isProxyReady = true
            }
        } else {
            isProxyReady = true
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                try {
                    ProxyController.getInstance().clearProxyOverride(
                        { runnable -> mainHandler.post(runnable) },
                        {},
                    )
                } catch (_: Throwable) {}
            }
        }

        onDispose {
            val serverToStop = startedServer
            if (serverToStop != null) {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                    val stoppedOnce = java.util.concurrent.atomic.AtomicBoolean(false)
                    val stopRunnable = Runnable {
                        if (stoppedOnce.compareAndSet(false, true)) {
                            serverToStop.stop()
                        }
                    }
                    mainHandler.postDelayed(stopRunnable, 300L)
                    try {
                        ProxyController.getInstance().clearProxyOverride(
                            { runnable -> mainHandler.post(runnable) },
                            stopRunnable,
                        )
                    } catch (_: Throwable) {
                        stopRunnable.run()
                    }
                } else {
                    serverToStop.stop()
                }
            }
        }
    }

    // Sinkronisasi teks URL bar saat tab aktif berganti
    androidx.compose.runtime.LaunchedEffect(activeTabId) {
        inputUrlText = activeTab.url
    }

    // Jalankan ekstraksi frame & durasi (MediaMetadataRetriever) secara malas HANYA saat Sniffer dibuka
    // sambil menyalakan indikator loader (isResolvingMetadata = true) dan menjeda video WebView agar bandwidth tidak berebut.
    val attemptedFrameExtractionIds = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val pendingFrameIds = if (showSnifferSheet) {
        activeTab.detectedMediaList
            .filter { item ->
                item.isVideo && !item.isHls && !item.isDash &&
                    !item.isResolvingMetadata &&
                    attemptedFrameExtractionIds[item.id] != true &&
                    !com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(item.title) &&
                    !com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(item.url) &&
                    (item.durationMs == null || item.quality == null ||
                        item.thumbnailUri.isNullOrBlank() ||
                        item.thumbnailUri.startsWith("http://", ignoreCase = true) ||
                        item.thumbnailUri.startsWith("https://", ignoreCase = true))
            }
            .take(6)
            .map { it.id }
    } else {
        emptyList()
    }

    androidx.compose.runtime.LaunchedEffect(showSnifferSheet, activeTabId, pendingFrameIds) {
        if (!showSnifferSheet) return@LaunchedEffect
        val targetTab = activeTab
        liveWebViews[targetTab.id]?.evaluateJavascript(
            "(function(){document.querySelectorAll('video,audio').forEach(function(el){try{el.pause();}catch(e){}});})();",
            null,
        )
        if (pendingFrameIds.isEmpty()) return@LaunchedEffect

        val targets = targetTab.detectedMediaList.filter { it.id in pendingFrameIds }
        targets.forEach { target ->
            if (target.id in deletedSnifferIds) return@forEach
            attemptedFrameExtractionIds[target.id] = true
            val pendingIdx = targetTab.detectedMediaList.indexOfFirst { it.id == target.id }
            if (pendingIdx >= 0) {
                targetTab.detectedMediaList[pendingIdx] = targetTab.detectedMediaList[pendingIdx].copy(
                    isResolvingMetadata = true,
                )
            }
            val job = coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                frameExtractSemaphore.withPermit {
                    if (target.id in deletedSnifferIds) return@withPermit
                    val resolved = try {
                        SnifferMetadataResolver.resolveMetadata(
                            context = context,
                            item = target,
                            forceRefresh = false,
                            extractVideoFrame = true,
                        )
                    } catch (_: Throwable) {
                        target
                    }.copy(isResolvingMetadata = false)

                    if (target.id in deletedSnifferIds) return@withPermit
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        applyResolvedMetadataIfAlive(targetTab, target.id, resolved)
                    }
                }
            }
            registerMetadataJob(target.id, job)
        }
    }

    // Kontrol system bars saat pemutar video HTML5 masuk/keluar layar penuh
    androidx.compose.runtime.LaunchedEffect(customFullscreenView != null) {
        val window = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (customFullscreenView != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    fun captureThumbnail(wv: WebView): Bitmap? {
        return try {
            if (wv.width > 0 && wv.height > 0) {
                val targetWidth = 180
                val scale = targetWidth.toFloat() / wv.width.toFloat()
                val targetHeight = (wv.height * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565)
                val canvas = android.graphics.Canvas(bmp)
                canvas.scale(scale, scale)
                wv.draw(canvas)
                bmp
            } else null
        } catch (_: Throwable) { null }
    }

    fun updateTabThumbnail(tab: BrowserTab, wv: WebView?) {
        if (wv == null) return
        val currentUrl = wv.url.orEmpty()
        if (currentUrl.isBlank() || currentUrl == "about:blank") return
        if (tab.previewBitmap != null && tab.lastThumbnailUrl == currentUrl) return
        val thumb = captureThumbnail(wv) ?: return
        tab.previewBitmap = thumb
        tab.lastThumbnailUrl = currentUrl
    }

    fun evictOldestIfNeeded(excludeTabId: String) {
        val currentDisplayedId = activeTabId
        while (liveTabLruList.size > 2) {
            val oldestId = liveTabLruList.firstOrNull {
                it != excludeTabId && it != currentDisplayedId
            } ?: break
            liveTabLruList.remove(oldestId)
            tabSniffers.remove(oldestId)
            val oldWv = liveWebViews.remove(oldestId) ?: continue
            val oldTab = tabs.find { it.id == oldestId }
            if (oldTab != null) {
                updateTabThumbnail(oldTab, oldWv)
                val b = Bundle()
                oldWv.saveState(b)
                oldTab.savedState = b
            }
            (oldWv.parent as? ViewGroup)?.removeView(oldWv)
            oldWv.onPause()
            oldWv.stopLoading()
            oldWv.loadUrl("about:blank")
            oldWv.clearHistory()
            oldWv.removeAllViews()
            oldWv.destroy()
        }
    }

    fun openNewTab(
        url: String = searchEngine.homeUrl,
        switchToTab: Boolean = true,
        openerTabId: String? = null,
        openerUrl: String? = null,
        isAutoOpenedPopup: Boolean = false,
    ) {
        val newTab = BrowserTab(
            initialUrl = url,
            openerTabId = openerTabId,
            openerUrl = openerUrl,
            isAutoOpenedPopup = isAutoOpenedPopup,
        )
        if (switchToTab) {
            updateTabThumbnail(activeTab, liveWebViews[activeTab.id])
            tabs.add(newTab)
            activeTabId = newTab.id
            inputUrlText = url
        } else {
            val activeIdx = tabs.indexOfFirst { it.id == activeTabId }
            if (activeIdx >= 0 && activeIdx < tabs.size) {
                tabs.add(activeIdx + 1, newTab)
            } else {
                tabs.add(newTab)
            }
        }
    }

    fun isBlockedAdOrHijack(
        targetUrl: String,
        sourceUrl: String,
        requestType: String,
        method: String,
        checkPopupHijack: Boolean,
    ): Boolean {
        if (!shieldsEnabledRef.get()) return false
        if (adblockManager.shouldBlockRequest(url = targetUrl, sourceUrl = sourceUrl, requestType = requestType, method = method)) {
            return true
        }
        if (requestType == "popup" &&
            adblockManager.shouldBlockRequest(url = targetUrl, sourceUrl = sourceUrl, requestType = "main_frame", method = method)
        ) {
            return true
        }
        return checkPopupHijack && BraveAdblockManager.isPopupHijackUrl(targetUrl, sourceUrl)
    }

    fun scanDomForMedia(
        webView: WebView,
        tab: BrowserTab,
        tabSniffer: WebMediaSniffer,
        currentPageUrl: String,
    ) {
        webView.evaluateJavascript(
            """(function() {
                var poster = '';
                var og = document.querySelector('meta[property="og:image"]');
                if (og && og.content) poster = og.content;
                if (!poster) {
                    var v = document.querySelector('video');
                    if (v && v.poster) poster = v.poster;
                }
                var mediaUrls = [];
                var els = document.querySelectorAll('video, video source, audio, audio source');
                for (var i = 0; i < els.length; i++) {
                    var src = els[i].currentSrc || els[i].src || '';
                    if (src && (src.indexOf('http://') === 0 || src.indexOf('https://') === 0)) {
                        if (mediaUrls.indexOf(src) === -1) mediaUrls.push(src);
                    }
                }
                var links = document.querySelectorAll('a[href]');
                var extRe = /\.(mp4|m3u8|mpd|mkv|webm|mov|mp3|m4a|flac|aac)(?:[?#].*)?$/i;
                var subExtRe = /\.(vtt|srt|ass|ssa)(?:[?#].*)?$/i;
                var subTracks = [];
                var seenSubs = {};
                var tracks = document.querySelectorAll('video track[src], track[src]');
                for (var t = 0; t < tracks.length; t++) {
                    var tr = tracks[t];
                    var kind = (tr.kind || '').toLowerCase();
                    if (kind === 'thumbnails' || kind === 'metadata' || kind === 'chapters') continue;
                    var tSrc = tr.src || '';
                    if (tSrc && (tSrc.indexOf('http://') === 0 || tSrc.indexOf('https://') === 0) && !seenSubs[tSrc]) {
                        seenSubs[tSrc] = true;
                        subTracks.push({
                            url: tSrc,
                            label: tr.label || '',
                            srclang: tr.srclang || ''
                        });
                    }
                }
                for (var j = 0; j < links.length; j++) {
                    var href = links[j].href || '';
                    if (href && (href.indexOf('http://') === 0 || href.indexOf('https://') === 0)) {
                        if (extRe.test(href)) {
                            if (mediaUrls.indexOf(href) === -1) mediaUrls.push(href);
                        } else if (subExtRe.test(href) && !seenSubs[href]) {
                            seenSubs[href] = true;
                            subTracks.push({
                                url: href,
                                label: (links[j].textContent || '').trim().slice(0, 40),
                                srclang: ''
                            });
                        }
                    }
                }
                return JSON.stringify({ poster: poster, media: mediaUrls, subtitles: subTracks });
            })()"""
        ) { res ->
            try {
                val cleanJson = res?.trim()
                    ?.removeSurrounding("\"")
                    ?.replace("\\\"", "\"")
                    ?.replace("\\\\", "\\")
                    .orEmpty()
                if (cleanJson.startsWith("{")) {
                    val obj = org.json.JSONObject(cleanJson)
                    val cleanPoster = obj.optString("poster").trim()
                    if (cleanPoster.isNotBlank() && cleanPoster != "null" &&
                        (cleanPoster.startsWith("http://") || cleanPoster.startsWith("https://"))
                    ) {
                        tab.activePosterRef.set(cleanPoster)
                    }
                    val pageTitle = tab.activeTitleRef.get().takeIf { it.isNotBlank() }
                    val ua = userAgentRef.get()
                    val mediaArr = obj.optJSONArray("media")
                    if (mediaArr != null) {
                        val posterUri = tab.activePosterRef.get().takeIf { it.isNotBlank() }
                        for (i in 0 until mediaArr.length()) {
                            val mUrl = mediaArr.optString(i).trim()
                            if (mUrl.isNotBlank()) {
                                tabSniffer.reportDirectMediaUrl(
                                    url = mUrl,
                                    pageUrl = currentPageUrl,
                                    pageTitle = pageTitle,
                                    customUserAgent = ua,
                                    initialThumbnailUri = posterUri,
                                )
                            }
                        }
                    }
                    val subArr = obj.optJSONArray("subtitles")
                    if (subArr != null) {
                        for (i in 0 until subArr.length()) {
                            val sObj = subArr.optJSONObject(i) ?: continue
                            val sUrl = sObj.optString("url").trim()
                            if (sUrl.isNotBlank()) {
                                tabSniffer.reportDirectSubtitleUrl(
                                    url = sUrl,
                                    pageUrl = currentPageUrl,
                                    pageTitle = pageTitle,
                                    htmlLabel = sObj.optString("label").takeIf { it.isNotBlank() },
                                    htmlSrcLang = sObj.optString("srclang").takeIf { it.isNotBlank() },
                                    customUserAgent = ua,
                                )
                            }
                        }
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    fun selectTab(tab: BrowserTab) {
        if (tab.id != activeTabId) {
            updateTabThumbnail(activeTab, liveWebViews[activeTab.id])
            activeTabId = tab.id
            inputUrlText = tab.url
        }
    }

    androidx.compose.runtime.LaunchedEffect(pendingExternalNavigation) {
        val targetUrl = pendingExternalNavigation?.second ?: return@LaunchedEffect
        val existingTab = tabs.firstOrNull { it.url == targetUrl }
        if (existingTab != null) {
            selectTab(existingTab)
        } else {
            openNewTab(targetUrl)
        }
        onExternalNavigationConsumed()
    }

    fun closeTab(tabToClose: BrowserTab) {
        liveTabLruList.remove(tabToClose.id)
        tabSniffers.remove(tabToClose.id)
        val wv = liveWebViews.remove(tabToClose.id)
        if (wv != null) {
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.clearHistory()
            wv.removeAllViews()
            wv.destroy()
        }
        tabToClose.previewBitmap = null

        val closedIdx = tabs.indexOfFirst { it.id == tabToClose.id }
        tabs.remove(tabToClose)

        if (tabs.isEmpty()) {
            onClose()
            return
        }

        if (activeTabId == tabToClose.id) {
            val nextTab = if (closedIdx < tabs.size) tabs[closedIdx] else tabs.last()
            activeTabId = nextTab.id
            inputUrlText = nextTab.url
        }
    }

    fun closePopupTabAndReturn(popupTab: BrowserTab) {
        val opener = popupTab.openerTabId?.let { id -> tabs.firstOrNull { it.id == id } }
        if (opener != null) {
            opener.blockedAdsCount++
        } else {
            popupTab.blockedAdsCount++
        }
        if (tabs.size > 1 && tabs.any { it.id == popupTab.id }) {
            closeTab(popupTab)
            if (opener != null && tabs.any { it.id == opener.id }) {
                activeTabId = opener.id
                inputUrlText = opener.url
            }
        }
        Toast.makeText(context, context.getString(R.string.browser_ad_redirect_blocked), Toast.LENGTH_SHORT).show()
    }
fun attachTabToWebView(wv: WebView, tab: BrowserTab) {
        wv.apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(android.graphics.Color.TRANSPARENT)

            @SuppressLint("SetJavaScriptEnabled")
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = false
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                userAgentRef.set(userAgentString)
            }

            @SuppressLint("RestrictedApi")
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                try {
                    WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
                } catch (_: Throwable) {}
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                try {
                    WebViewCompat.addDocumentStartJavaScript(
                        this,
                        BraveAdblockManager.DOCUMENT_START_BOOTSTRAP_JS,
                        setOf("*"),
                    )
                } catch (_: Throwable) {}
            }

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, contentLength ->
                val guessedFileName = resolveDownloadFileName(
                    downloadUrl = downloadUrl,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                    pageTitle = tab.activeTitleRef.get(),
                )
                val lowerMime = mimeType?.lowercase().orEmpty()
                val isAudio = lowerMime.startsWith("audio/") ||
                    guessedFileName.endsWith(".mp3", ignoreCase = true) ||
                    guessedFileName.endsWith(".m4a", ignoreCase = true) ||
                    guessedFileName.endsWith(".aac", ignoreCase = true) ||
                    guessedFileName.endsWith(".flac", ignoreCase = true) ||
                    guessedFileName.endsWith(".ogg", ignoreCase = true)
                val isArchiveOrBinary = com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(guessedFileName) ||
                    com.suzu.downloader.scraper.FileHosterResolver.isArchiveNameOrUrl(downloadUrl) ||
                    guessedFileName.endsWith(".bin", ignoreCase = true) ||
                    lowerMime.contains("rar") || lowerMime.contains("zip") || lowerMime.contains("7z") ||
                    lowerMime.contains("pdf") || lowerMime.contains("android.package-archive") ||
                    (lowerMime == "application/octet-stream" && !com.suzu.downloader.scraper.FileHosterResolver.inferIsVideo(guessedFileName))
                val isVideoMedia = !isAudio && !isArchiveOrBinary
                val pageUrl = tab.activeUrlRef.get().orEmpty()
                val refererUrl = pageUrl.takeIf { it.isNotBlank() && !it.equals(downloadUrl, ignoreCase = true) }
                    ?: tab.openerUrl?.takeIf { it.isNotBlank() }
                    ?: pageUrl
                val headersMap = mutableMapOf<String, String>()
                val ua = userAgent ?: userAgentRef.get()
                if (!ua.isNullOrBlank()) headersMap["User-Agent"] = ua
                if (refererUrl.isNotBlank()) headersMap["Referer"] = refererUrl
                try {
                    val dlCookies = cookieManager.getCookie(downloadUrl)
                        ?: refererUrl.takeIf { it.isNotBlank() }?.let { cookieManager.getCookie(it) }
                        ?: tab.openerUrl?.takeIf { it.isNotBlank() }?.let { cookieManager.getCookie(it) }
                    if (!dlCookies.isNullOrBlank()) {
                        headersMap["Cookie"] = dlCookies
                    }
                } catch (_: Exception) {}

                val quality = if (isVideoMedia) {
                    SnifferMetadataResolver.extractQualityFromText("$guessedFileName $downloadUrl")
                } else null
                val posterUri = if (isVideoMedia) tab.activePosterRef.get().takeIf { it.isNotBlank() } else null
                val initialSize = contentLength.takeIf { it > 0L }

                val detectedItem = SniffedMediaItem(
                    url = downloadUrl,
                    mimeType = mimeType,
                    title = guessedFileName,
                    pageUrl = refererUrl.ifBlank { pageUrl },
                    headers = headersMap,
                    isVideo = isVideoMedia,
                    sizeBytes = initialSize,
                    quality = quality,
                    thumbnailUri = posterUri,
                    isResolvingMetadata = isVideoMedia,
                )
                mainHandler.post {
                    val isBlankDownloadTab = tabs.size > 1 &&
                        tab.openerTabId != null &&
                        !this@apply.canGoBack() &&
                        (this@apply.url.isNullOrBlank() ||
                            this@apply.url == "about:blank" ||
                            tab.activeTitleRef.get().isBlank() ||
                            tab.title == "Tab Baru")
                    val openerTab = if (isBlankDownloadTab) {
                        tabs.firstOrNull { it.id == tab.openerTabId }
                    } else null
                    val targetTab = openerTab ?: tab

                    val existingIdx = targetTab.detectedMediaList.indexOfFirst {
                        isSameMediaUrl(it.url, downloadUrl)
                    }
                    val targetItem = if (existingIdx >= 0) {
                        val existing = targetTab.detectedMediaList[existingIdx]
                        val updated = existing.copy(
                            title = selectBetterMediaTitle(existing.title, guessedFileName),
                            mimeType = mimeType ?: existing.mimeType,
                            headers = if (headersMap.isNotEmpty()) headersMap else existing.headers,
                            isVideo = isVideoMedia,
                            sizeBytes = initialSize ?: existing.sizeBytes,
                            quality = quality ?: existing.quality,
                            thumbnailUri = posterUri ?: existing.thumbnailUri,
                            isResolvingMetadata = isVideoMedia,
                        )
                        targetTab.detectedMediaList[existingIdx] = updated
                        updated
                    } else {
                        targetTab.detectedMediaList.add(0, detectedItem)
                        detectedItem
                    }
                    SnifferCacheRepository.upsertItem(targetItem)
                    if (openerTab != null && tabs.any { it.id == tab.id }) {
                        closeTab(tab)
                        selectTab(openerTab)
                    }
                    showSnifferSheet = true

                    if (isVideoMedia || initialSize == null) {
                        deletedSnifferIds.remove(targetItem.id)
                        val job = coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            val resolved = metadataSemaphore.withPermit {
                                if (targetItem.id in deletedSnifferIds) return@launch
                                try {
                                    SnifferMetadataResolver.resolveMetadata(
                                        context = context,
                                        item = targetItem,
                                        extractVideoFrame = false,
                                    )
                                } catch (_: Throwable) {
                                    targetItem
                                }
                            }.copy(isResolvingMetadata = false)

                            if (targetItem.id in deletedSnifferIds) return@launch
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                applyResolvedMetadataIfAlive(targetTab, targetItem.id, resolved)
                            }
                        }
                        registerMetadataJob(targetItem.id, job)
                    }
                }
            }

            lateinit var tabSniffer: WebMediaSniffer
            tabSniffer = WebMediaSniffer(
                onMediaDetected = { item ->
                    mainHandler.post {
                        if (tabSniffer.isRecentlyDeleted(item.url)) return@post
                        val existingIdx = tab.detectedMediaList.indexOfFirst {
                            isSameMediaUrl(it.url, item.url)
                        }
                        val targetItem = if (existingIdx >= 0) {
                            val existing = tab.detectedMediaList[existingIdx]
                            val merged = existing.copy(
                                title = selectBetterMediaTitle(existing.title, item.title),
                                thumbnailUri = existing.thumbnailUri ?: item.thumbnailUri,
                                quality = existing.quality ?: item.quality,
                                sizeBytes = existing.sizeBytes ?: item.sizeBytes,
                            )
                            tab.detectedMediaList[existingIdx] = merged
                            merged
                        } else {
                            val initial = item.copy(isResolvingMetadata = true)
                            tab.detectedMediaList.add(0, initial)
                            initial
                        }
                        SnifferCacheRepository.upsertItem(targetItem)

                        if (existingIdx < 0) {
                            deletedSnifferIds.remove(targetItem.id)
                            val job = coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                val resolved = metadataSemaphore.withPermit {
                                    if (targetItem.id in deletedSnifferIds) return@launch
                                    try {
                                        SnifferMetadataResolver.resolveMetadata(
                                            context = context,
                                            item = targetItem,
                                            extractVideoFrame = false,
                                        )
                                    } catch (_: Throwable) {
                                        targetItem
                                    }
                                }.copy(isResolvingMetadata = false)

                                if (targetItem.id in deletedSnifferIds) return@launch
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    applyResolvedMetadataIfAlive(tab, targetItem.id, resolved)
                                }
                            }
                            registerMetadataJob(targetItem.id, job)
                        }
                    }
                }
            )
            tabSniffers[tab.id] = tabSniffer

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    tab.progress = newProgress / 100f
                    tab.isLoading = newProgress < 100
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    super.onReceivedTitle(view, title)
                    if (!title.isNullOrBlank()) {
                        tab.title = title
                        tab.activeTitleRef.set(title)
                    }
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null || callback == null) {
                        super.onShowCustomView(view, callback)
                        return
                    }
                    mainHandler.post {
                        customFullscreenView?.second?.onCustomViewHidden()
                        customFullscreenView = view to callback
                    }
                }

                override fun onHideCustomView() {
                    mainHandler.post {
                        val active = customFullscreenView
                        customFullscreenView = null
                        active?.second?.onCustomViewHidden()
                    }
                    super.onHideCustomView()
                }

                override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                    if (request == null) return
                    val protectedMedia = request.resources.filter {
                        it == android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                    }.toTypedArray()
                    if (protectedMedia.isNotEmpty()) {
                        request.grant(protectedMedia)
                    } else {
                        request.deny()
                    }
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?
                ): Boolean {
                    if (!isUserGesture) {
                        incrementBlockedAds(tab)
                        return false
                    }

                    val hitTest = view?.hitTestResult
                    val targetUrl = hitTest?.extra
                    val isRealAnchor = hitTest?.type == WebView.HitTestResult.SRC_ANCHOR_TYPE

                    if (isRealAnchor && !targetUrl.isNullOrBlank() &&
                        (targetUrl.startsWith("http://", ignoreCase = true) || targetUrl.startsWith("https://", ignoreCase = true))
                    ) {
                        val sourcePage = tab.activeUrlRef.get().orEmpty()
                        val isAd = isBlockedAdOrHijack(
                            targetUrl = targetUrl,
                            sourceUrl = sourcePage,
                            requestType = "popup",
                            method = "GET",
                            checkPopupHijack = true,
                        )
                        if (!isAd) {
                            mainHandler.post {
                                openNewTab(
                                    url = targetUrl,
                                    openerTabId = tab.id,
                                    openerUrl = sourcePage,
                                    isAutoOpenedPopup = false,
                                )
                            }
                        } else {
                            incrementBlockedAds(tab)
                        }
                        return false
                    }

                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: run {
                        incrementBlockedAds(tab)
                        return false
                    }

                    val sourcePageUrl = tab.activeUrlRef.get().orEmpty()
                    val handled = java.util.concurrent.atomic.AtomicBoolean(false)
                    val probeWebView = WebView(context)
                    lateinit var cleanupProbe: () -> Unit

                    val timeoutRunnable = Runnable {
                        if (handled.compareAndSet(false, true)) {
                            cleanupProbe()
                        }
                    }

                    cleanupProbe = {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        pendingProbeWebViews.remove(probeWebView)
                        try {
                            probeWebView.stopLoading()
                            probeWebView.loadUrl("about:blank")
                            probeWebView.destroy()
                        } catch (_: Throwable) {}
                    }

                    fun handleProbeUrl(navUrl: String, method: String) {
                        if (navUrl.isBlank() || navUrl == "about:blank") return
                        if (!handled.compareAndSet(false, true)) return

                        val isExternalScheme = !navUrl.startsWith("http://", ignoreCase = true) &&
                            !navUrl.startsWith("https://", ignoreCase = true)
                        val isBlocked = isExternalScheme || isBlockedAdOrHijack(
                            targetUrl = navUrl,
                            sourceUrl = sourcePageUrl,
                            requestType = "popup",
                            method = method,
                            checkPopupHijack = true,
                        )

                        mainHandler.post {
                            cleanupProbe()
                            if (tabs.none { it.id == tab.id }) return@post
                            if (isBlocked) {
                                incrementBlockedAds(tab)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.browser_ad_redirect_blocked),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                openNewTab(
                                    url = navUrl,
                                    switchToTab = true,
                                    openerTabId = tab.id,
                                    openerUrl = sourcePageUrl,
                                    isAutoOpenedPopup = true,
                                )
                            }
                        }
                    }

                    probeWebView.apply {
                        @SuppressLint("SetJavaScriptEnabled")
                        settings.javaScriptEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                pView: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                if (request?.isForMainFrame == false) return true
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (reqUrl.isBlank() || reqUrl == "about:blank") return false
                                handleProbeUrl(reqUrl, request?.method ?: "GET")
                                return true
                            }

                            override fun shouldInterceptRequest(
                                pView: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                if (request == null) return null
                                val reqUrl = request.url?.toString().orEmpty()
                                if (reqUrl.isBlank() || reqUrl == "about:blank") return null
                                if (!request.isForMainFrame) return buildBlockedWebResponse()
                                handleProbeUrl(reqUrl, request.method ?: "GET")
                                return buildBlockedWebResponse()
                            }

                            override fun onPageStarted(
                                pView: WebView?,
                                url: String?,
                                favicon: Bitmap?,
                            ) {
                                val startedUrl = url.orEmpty()
                                if (startedUrl.isNotBlank() && startedUrl != "about:blank") {
                                    pView?.stopLoading()
                                    handleProbeUrl(startedUrl, "GET")
                                }
                            }

                            override fun onReceivedError(
                                pView: WebView?,
                                request: WebResourceRequest?,
                                error: android.webkit.WebResourceError?,
                            ) {
                                if (request?.isForMainFrame == true && handled.compareAndSet(false, true)) {
                                    mainHandler.post { cleanupProbe() }
                                }
                            }

                            override fun onRenderProcessGone(
                                pView: WebView?,
                                detail: RenderProcessGoneDetail?,
                            ): Boolean {
                                if (handled.compareAndSet(false, true)) {
                                    mainHandler.post { cleanupProbe() }
                                }
                                return true
                            }
                        }
                    }

                    pendingProbeWebViews.add(probeWebView)
                    mainHandler.postDelayed(timeoutRunnable, 8_000L)

                    transport.webView = probeWebView
                    resultMsg.sendToTarget()
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    val isRecentPopup = tab.isAutoOpenedPopup && (System.currentTimeMillis() - tab.openedAtMs) <= 15_000L

                    if (url.startsWith("intent://", ignoreCase = true) ||
                        url.startsWith("market://", ignoreCase = true) ||
                        (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true))
                    ) {
                        mainHandler.post {
                            if (isRecentPopup) {
                                closePopupTabAndReturn(tab)
                            } else {
                                tab.blockedAdsCount++
                            }
                        }
                        return true
                    }

                    val sourcePage = tab.openerUrl?.takeIf { isRecentPopup } ?: tab.activeUrlRef.get().orEmpty()
                    val reqType = when {
                        isRecentPopup && request.isForMainFrame -> "popup"
                        request.isForMainFrame -> "main_frame"
                        else -> "sub_frame"
                    }
                    val shouldCheckHijack = true
                    if (isBlockedAdOrHijack(
                            targetUrl = url,
                            sourceUrl = sourcePage,
                            requestType = reqType,
                            method = request.method ?: "GET",
                            checkPopupHijack = shouldCheckHijack,
                        )
                    ) {
                        val isCurrentlyBlank = view?.url.isNullOrBlank() || view?.url == "about:blank"
                        if (request.isForMainFrame && (isRecentPopup || (isCurrentlyBlank && tabs.size > 1))) {
                            mainHandler.post { closePopupTabAndReturn(tab) }
                        } else if (request.isForMainFrame && isCurrentlyBlank) {
                            incrementBlockedAds(tab)
                            mainHandler.post {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.browser_ad_redirect_blocked),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        } else {
                            incrementBlockedAds(tab)
                        }
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank() &&
                        tab.isAutoOpenedPopup &&
                        (System.currentTimeMillis() - tab.openedAtMs) <= 15_000L
                    ) {
                        val origin = tab.openerUrl ?: tab.activeUrlRef.get().orEmpty()
                        if (isBlockedAdOrHijack(
                                targetUrl = url,
                                sourceUrl = origin,
                                requestType = "popup",
                                method = "GET",
                                checkPopupHijack = true,
                            )
                        ) {
                            view?.stopLoading()
                            mainHandler.post { closePopupTabAndReturn(tab) }
                            return
                        }
                    }
                    tab.isLoading = true
                    if (!url.isNullOrBlank()) {
                        tab.url = url
                        tab.activeUrlRef.set(url)
                        if (tab.id == activeTabId) {
                            inputUrlText = url
                        }
                    }
                    tab.canGoBack = view?.canGoBack() ?: false
                    tab.canGoForward = view?.canGoForward() ?: false
                }

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    super.onPageCommitVisible(view, url)
                    if (shieldsEnabledRef.get() && !url.isNullOrBlank() && !isWafChallengeUrl(url)) {
                        coroutineScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                            try {
                                if (tab.activeUrlRef.get() != url) return@launch
                                val cosmetic = adblockManager.awaitAndGetCosmeticResources(url)
                                val cosmeticScript = adblockManager.generateCosmeticScript(cosmetic)
                                if (cosmeticScript.isNotBlank()) {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                        if (tab.activeUrlRef.get() == url) {
                                            view?.evaluateJavascript(cosmeticScript, null)
                                        }
                                    }
                                }
                            } catch (_: Throwable) {}
                        }
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    tab.isLoading = false
                    if (!url.isNullOrBlank()) {
                        tab.url = url
                        tab.activeUrlRef.set(url)
                        if (tab.id == activeTabId) {
                            inputUrlText = url
                        }

                        if (view != null) {
                            scanDomForMedia(view, tab, tabSniffer, url)
                            val curStreamVol = streamVolumeRef.get()
                            if (curStreamVol < 0.999f) {
                                val mutedJs = if (curStreamVol <= 0.001f) "true" else "false"
                                val volJs = String.format(java.util.Locale.US, "%.3f", curStreamVol)
                                view.evaluateJavascript(
                                    "(function(){document.querySelectorAll('video,audio').forEach(function(el){try{el.volume=$volJs;el.muted=$mutedJs;}catch(e){}});})();",
                                    null,
                                )
                            }
                        }

                        if (shieldsEnabledRef.get() && !isWafChallengeUrl(url)) {
                            coroutineScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                                try {
                                    kotlinx.coroutines.delay(1000L)
                                    if (tab.activeUrlRef.get() != url) return@launch
                                    val cosmetic = adblockManager.awaitAndGetCosmeticResources(url)
                                    val cosmeticScript = adblockManager.generateCosmeticScript(cosmetic)
                                    if (cosmeticScript.isNotBlank()) {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            if (tab.activeUrlRef.get() == url) {
                                                view?.evaluateJavascript(cosmeticScript, null)
                                            }
                                        }
                                    }
                                } catch (_: Throwable) {}
                            }
                        }
                    }
                    tab.canGoBack = view?.canGoBack() ?: false
                    tab.canGoForward = view?.canGoForward() ?: false
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: android.webkit.WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame != true) return
                    val failedUrl = request.url?.toString().orEmpty()
                    val desc = error?.description?.toString().orEmpty()
                    if (failedUrl.isBlank() || failedUrl == "about:blank" || desc.contains("ERR_ABORTED", ignoreCase = true)) {
                        return
                    }
                    tab.isLoading = false
                    val safeUrl = android.text.TextUtils.htmlEncode(failedUrl)
                    val safeErr = android.text.TextUtils.htmlEncode(desc.ifBlank { "Network Error" })
                    val errorHtml = """
                        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                        <style>body{font-family:sans-serif;padding:24px;color:#222;background:#fafafa}
                        code{display:block;word-break:break-all;background:#eee;padding:8px;border-radius:6px;margin:12px 0;font-size:12px}
                        button{padding:10px 18px;border:none;border-radius:8px;background:#1a73e8;color:#fff;font-size:14px}</style>
                        </head><body><h3>Halaman Gagal Dimuat</h3>
                        <p>Penyebab: <b>$safeErr</b></p>
                        <code>$safeUrl</code>
                        <button onclick="location.replace('$safeUrl')">Coba Lagi</button></body></html>
                    """.trimIndent()
                    view?.loadDataWithBaseURL(failedUrl, errorHtml, "text/html", "UTF-8", failedUrl)
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    if (request != null) {
                        val reqUrl = request.url?.toString().orEmpty()
                        if (request.isForMainFrame && reqUrl.isNotBlank()) {
                            tab.activeUrlRef.set(reqUrl)
                        }
                        val headers = request.requestHeaders.orEmpty()
                        val referer = headers["Referer"] ?: headers["referer"]
                        val page = when {
                            request.isForMainFrame -> reqUrl
                            !referer.isNullOrBlank() -> referer
                            else -> tab.activeUrlRef.get().orEmpty()
                        }
                        val method = request.method ?: "GET"

                        val secFetchDest = headers["Sec-Fetch-Dest"] ?: headers["sec-fetch-dest"]
                        val acceptHeader = headers["Accept"] ?: headers["accept"] ?: ""
                        val lower = reqUrl.lowercase()
                        val ext = BrowserActivity.extractUrlExtension(lower)

                        val reqType = when {
                            request.isForMainFrame -> "main_frame"
                            secFetchDest == "iframe" || secFetchDest == "frame" -> "sub_frame"
                            secFetchDest == "script" || ext == "js" || ext == "mjs" -> "script"
                            secFetchDest == "style" || acceptHeader.contains("text/css") || ext == "css" -> "stylesheet"
                            secFetchDest == "image" || acceptHeader.contains("image/") || ext in BrowserActivity.IMAGE_EXTENSIONS -> "image"
                            secFetchDest == "video" || secFetchDest == "audio" || ext in BrowserActivity.MEDIA_EXTENSIONS -> "media"
                            secFetchDest == "empty" || acceptHeader.contains("application/json") -> "xmlhttprequest"
                            else -> "other"
                        }

                        val isChallengePath = isWafChallengeUrl(reqUrl) || isWafChallengeUrl(page)

                        if (shieldsEnabledRef.get() &&
                            !request.isForMainFrame &&
                            !method.equals("OPTIONS", ignoreCase = true) &&
                            !isChallengePath &&
                            adblockManager.shouldBlockRequest(url = reqUrl, sourceUrl = page, requestType = reqType, method = method)
                        ) {
                            incrementBlockedAds(tab)
                            return buildBlockedWebResponse()
                        }

                        val title = tab.activeTitleRef.get().takeIf { it.isNotBlank() }
                        val ua = headers["User-Agent"]
                            ?: headers["user-agent"]
                            ?: userAgentRef.get()
                        val poster = tab.activePosterRef.get().takeIf { it.isNotBlank() }
                        val userPageUrl = tab.activeUrlRef.get().takeIf { it.isNotBlank() } ?: page
                        val directDetected = tabSniffer.interceptRequest(request, userPageUrl, title, ua, poster)
                        if (directDetected == null && !isChallengePath && !tabSniffer.isAlreadyTrackedOrProbed(reqUrl)) {
                            val hasRangeHeader = headers.keys.any { it.equals("Range", ignoreCase = true) }
                            val isMainFrameReq = request.isForMainFrame
                            if (WebMediaSniffer.shouldProbeForMediaContentType(
                                    url = reqUrl,
                                    method = method,
                                    isForMainFrame = isMainFrameReq,
                                    secFetchDest = secFetchDest,
                                    acceptHeader = acceptHeader,
                                    hasRangeHeader = hasRangeHeader,
                                )
                            ) {
                                if (hasRangeHeader || probeSemaphore.availablePermits > 0) {
                                    val snapshotHeaders = HashMap(headers)
                                    coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                        probeSemaphore.withPermit {
                                            tabSniffer.probeCandidateInBackground(
                                                url = reqUrl,
                                                method = method,
                                                isForMainFrame = isMainFrameReq,
                                                rawHeaders = snapshotHeaders,
                                                pageUrl = userPageUrl,
                                                pageTitle = title,
                                                customUserAgent = ua,
                                                initialThumbnailUri = poster,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                    if (handler == null) return
                    val host = try {
                        android.net.Uri.parse(error?.url.orEmpty()).host.orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    mainHandler.post {
                        if (host.isNotBlank() && trustedSslHosts.contains(host)) {
                            handler.proceed()
                        } else if (pendingSslPrompt == null) {
                            val displayHost = host.ifBlank { error?.url.orEmpty().ifBlank { "unknown" } }
                            pendingSslPrompt = displayHost to handler
                        } else {
                            handler.cancel()
                        }
                    }
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    val recoveryUrl = tab.activeUrlRef.get()
                        ?.takeIf { it.isNotBlank() }
                        ?: tab.url.ifBlank { searchEngine.homeUrl }

                    fun cleanupCrashedWebView() {
                        if (liveWebViews[tab.id] === view) {
                            liveWebViews.remove(tab.id)
                            liveTabLruList.remove(tab.id)
                        }
                        try {
                            (view?.parent as? ViewGroup)?.removeView(view)
                            view?.destroy()
                        } catch (_: Exception) {}
                        tab.savedState = null
                        tab.url = recoveryUrl
                        tab.activeUrlRef.set(recoveryUrl)
                        rendererRecoveryVersion++
                        Toast.makeText(
                            context,
                            context.getString(R.string.browser_renderer_reloaded),
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                        cleanupCrashedWebView()
                    } else {
                        mainHandler.post { cleanupCrashedWebView() }
                    }
                    return true
                }
            }

            setOnLongClickListener {
                val hitTest = hitTestResult
                val hitType = hitTest.type
                val extra = hitTest.extra
                when (hitType) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                        if (!extra.isNullOrBlank() &&
                            (extra.startsWith("http://", ignoreCase = true) || extra.startsWith("https://", ignoreCase = true))
                        ) {
                            val msg = android.os.Message.obtain(linkHrefHandler, hitType, hitType, 0, extra)
                            requestFocusNodeHref(msg)
                            true
                        } else {
                            false
                        }
                    }
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        val msg = android.os.Message.obtain(linkHrefHandler, hitType, hitType, 0, extra)
                        requestFocusNodeHref(msg)
                        true
                    }
                    WebView.HitTestResult.IMAGE_TYPE -> {
                        val validImage = extra?.takeIf {
                            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                        }
                        if (validImage != null) {
                            pendingLinkContext = WebViewLinkContextTarget(
                                linkUrl = null,
                                imageUrl = validImage,
                                title = null,
                            )
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
        }
    }

    fun getOrCreateLiveWebView(tab: BrowserTab): WebView {
        val existing = liveWebViews[tab.id]
        if (existing != null) {
            liveTabLruList.remove(tab.id)
            liveTabLruList.add(tab.id)
            return existing
        }

        val wv = WebView(context)
        attachTabToWebView(wv, tab)

        val restoredList = tab.savedState?.let { wv.restoreState(it) }
        if (restoredList == null || restoredList.size == 0) {
            val referer = tab.openerUrl?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
            if (referer != null) {
                wv.loadUrl(tab.url, mapOf("Referer" to referer))
            } else {
                wv.loadUrl(tab.url)
            }
        }

        liveWebViews[tab.id] = wv
        liveTabLruList.remove(tab.id)
        liveTabLruList.add(tab.id)
        evictOldestIfNeeded(tab.id)
        return wv
    }

    BackHandler {
        val activeFullscreen = customFullscreenView
        if (activeFullscreen != null) {
            customFullscreenView = null
            activeFullscreen.second.onCustomViewHidden()
        } else if (showBookmarksSheet) {
            showBookmarksSheet = false
        } else if (showAudioMixerSheet) {
            showAudioMixerSheet = false
        } else if (showTabSwitcherSheet) {
            showTabSwitcherSheet = false
        } else if (showSnifferSheet) {
            showSnifferSheet = false
        } else {
            val activeWv = liveWebViews[activeTab.id]
            if (activeWv?.canGoBack() == true) {
                activeWv.goBack()
            } else if (tabs.size > 1) {
                closeTab(activeTab)
            } else {
                onClose()
            }
        }
    }

    val browserLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(browserLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            val currentWv = activeTabRef.get()?.id?.let { liveWebViews[it] }
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> currentWv?.onPause()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> currentWv?.onResume()
                else -> Unit
            }
        }
        browserLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            browserLifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            cancelAllMetadataJobs()
            mainHandler.removeCallbacksAndMessages(null)
            linkHrefHandler.removeCallbacksAndMessages(null)
            customFullscreenView?.second?.onCustomViewHidden()
            customFullscreenView = null
            pendingSslPrompt?.second?.cancel()
            pendingSslPrompt = null
            liveWebViews.values.forEach { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.removeAllViews()
                wv.destroy()
            }
            liveWebViews.clear()
            liveTabLruList.clear()
            tabSniffers.clear()
            pendingProbeWebViews.toList().forEach { pv ->
                try {
                    pv.stopLoading()
                    pv.loadUrl("about:blank")
                    pv.destroy()
                } catch (_: Throwable) {}
            }
            pendingProbeWebViews.clear()
            tabs.forEach { tab ->
                tab.previewBitmap = null
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onClose) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.close),
                            )
                        }

                        // URL / Search Bar
                        OutlinedTextField(
                            value = inputUrlText,
                            onValueChange = { inputUrlText = it },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            shape = RoundedCornerShape(25.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go,
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = {
                                    focusManager.clearFocus()
                                    val trimmed = inputUrlText.trim()
                                    val targetUrl = when {
                                        trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                                        trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
                                        else -> searchEngine.buildSearchUrl(trimmed)
                                    }
                                    activeTab.isAutoOpenedPopup = false
                                    activeTab.url = targetUrl
                                    liveWebViews[activeTab.id]?.loadUrl(targetUrl)
                                }
                            ),
                            leadingIcon = {
                                IconButton(
                                    onClick = { showSearchEngineDialog = true },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = androidx.compose.material.icons.Icons.Default.Search,
                                        contentDescription = stringResource(R.string.browser_search_engine_title),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            },
                            trailingIcon = {
                                if (inputUrlText.isNotBlank()) {
                                    IconButton(onClick = { inputUrlText = "" }) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = stringResource(R.string.clear),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                            ),
                            textStyle = MaterialTheme.typography.bodyMedium,
                        )

                        Spacer(modifier = Modifier.width(4.dp))

                        // Brave Shields Indicator & Quick Filter Update
                        IconButton(onClick = {
                            com.suzu.downloader.data.preferences.UserPreferencesRepository.getLastAdblockUpdateTimestampSync(context)
                            showShieldsDialog = true
                        }) {
                            BadgedBox(
                                badge = {
                                    if (shieldsEnabled && activeTab.blockedAdsCount > 0) {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        ) {
                                            Text(
                                                text = activeTab.blockedAdsCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = stringResource(R.string.brave_shields_title),
                                    tint = when {
                                        !shieldsEnabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                        activeTab.blockedAdsCount > 0 -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = { liveWebViews[activeTab.id]?.reload() },
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.browser_refresh),
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        IconButton(
                            onClick = {
                                val targetUrl = activeTab.url.ifBlank { inputUrlText.trim() }
                                if (targetUrl.startsWith("http://", ignoreCase = true) || targetUrl.startsWith("https://", ignoreCase = true)) {
                                    openInCustomTabsOrExternal(context, targetUrl)
                                }
                            },
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = stringResource(R.string.action_open_in_browser),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    if (activeTab.isLoading) {
                        LinearProgressIndicator(
                            progress = { activeTab.progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { liveWebViews[activeTab.id]?.goBack() },
                        enabled = activeTab.canGoBack,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.browser_back),
                            tint = if (activeTab.canGoBack) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                        )
                    }

                    IconButton(
                        onClick = { liveWebViews[activeTab.id]?.goForward() },
                        enabled = activeTab.canGoForward,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = stringResource(R.string.browser_forward),
                            tint = if (activeTab.canGoForward) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                        )
                    }

                    IconButton(
                        onClick = {
                            val home = searchEngine.homeUrl
                            inputUrlText = home
                            activeTab.url = home
                            liveWebViews[activeTab.id]?.loadUrl(home)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = stringResource(R.string.browser_home),
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Tab Switcher Button (Square Box dengan jumlah tab aktif)
                    Surface(
                        onClick = {
                            updateTabThumbnail(activeTab, liveWebViews[activeTab.id])
                            showTabSwitcherSheet = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)),
                        color = Color.Transparent,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = tabs.size.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    val activeBookmarkUrl = activeTab.url.ifBlank { inputUrlText.trim() }
                    val isActiveBookmarked = browserBookmarks.any {
                        BrowserBookmarkRepository.normalizeUrlKey(it.url) ==
                            BrowserBookmarkRepository.normalizeUrlKey(activeBookmarkUrl)
                    }
                    IconButton(onClick = { showBookmarksSheet = true }) {
                        Icon(
                            imageVector = if (isActiveBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = stringResource(R.string.browser_bookmarks_title),
                            tint = if (isActiveBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    IconButton(onClick = { showAudioMixerSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = stringResource(R.string.audio_mixer_title),
                            tint = if (backgroundMusicState.isActive || streamVolume < 0.99f || musicVolume < 0.99f) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // Media Sniffer Pill / Trigger Button (Universal: Tab Ini + Tab Lain & Cache)
                    val currentTabUrls = activeTab.detectedMediaList.map { it.url }.toSet()
                    val otherTabsMedia = tabs
                        .asSequence()
                        .filter { it.id != activeTab.id }
                        .flatMap { it.detectedMediaList.asSequence() }
                        .toList()
                    val savedPreviousItems = (otherTabsMedia + cachedSnifferItems)
                        .asSequence()
                        .filter { item ->
                            item.url !in currentTabUrls &&
                                activeTab.detectedMediaList.none { isSameMediaUrl(it.url, item.url) }
                        }
                        .distinctBy { it.url }
                        .sortedByDescending { it.timestamp }
                        .toList()
                    val hasCurrentMedia = activeTab.detectedMediaList.isNotEmpty()
                    val badgeCount = if (hasCurrentMedia) activeTab.detectedMediaList.size else savedPreviousItems.size
                    BadgedBox(
                        badge = {
                            if (badgeCount > 0) {
                                Badge(
                                    containerColor = if (hasCurrentMedia) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                    contentColor = if (hasCurrentMedia) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary,
                                ) {
                                    Text(
                                        text = badgeCount.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                }
                            }
                        }
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { showSnifferSheet = true },
                            containerColor = when {
                                hasCurrentMedia -> MaterialTheme.colorScheme.primaryContainer
                                savedPreviousItems.isNotEmpty() -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = when {
                                hasCurrentMedia -> MaterialTheme.colorScheme.onPrimaryContainer
                                savedPreviousItems.isNotEmpty() -> MaterialTheme.colorScheme.onSecondaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.height(44.dp),
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            text = {
                                Text(
                                    text = when {
                                        hasCurrentMedia -> stringResource(R.string.sniffer_media_found, activeTab.detectedMediaList.size)
                                        savedPreviousItems.isNotEmpty() -> stringResource(R.string.sniffer_pill_saved)
                                        else -> stringResource(R.string.sniffer_sniff)
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            if (isProxyReady && resolvedTab != null) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        }
                    },
                    update = { container ->
                        // Baca versi recovery agar AndroidView membuat ulang WebView bila renderer crash
                        if (rendererRecoveryVersion >= 0 && tabs.any { it.id == resolvedTab.id }) {
                            val activeWv = getOrCreateLiveWebView(resolvedTab)
                            val prevChild = if (container.childCount > 0) container.getChildAt(0) as? WebView else null
                            if (prevChild != activeWv) {
                                prevChild?.onPause()
                                (activeWv.parent as? ViewGroup)?.removeView(activeWv)
                                container.removeAllViews()
                                container.addView(
                                    activeWv,
                                    ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                )
                                activeWv.onResume()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        }

        // Overlay video layar penuh HTML5 (onShowCustomView)
        customFullscreenView?.let { (fsView, _) ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            ) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            setBackgroundColor(android.graphics.Color.BLACK)
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        }
                    },
                    update = { fsContainer ->
                        if (fsContainer.childCount == 0 || fsContainer.getChildAt(0) != fsView) {
                            (fsView.parent as? ViewGroup)?.removeView(fsView)
                            fsContainer.removeAllViews()
                            fsContainer.addView(
                                fsView,
                                ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                ),
                            )
                        }
                    },
                    onRelease = { fsContainer ->
                        fsContainer.removeAllViews()
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (showBookmarksSheet) {
        val currentUrl = activeTab.url.ifBlank { inputUrlText.trim() }
        val currentTitle = activeTab.title.ifBlank { activeTab.activeTitleRef.get().orEmpty() }
        val isCurrentBookmarked = browserBookmarks.any {
            BrowserBookmarkRepository.normalizeUrlKey(it.url) ==
                BrowserBookmarkRepository.normalizeUrlKey(currentUrl)
        }
        BrowserBookmarksSheet(
            bookmarks = browserBookmarks,
            currentUrl = currentUrl,
            currentTitle = currentTitle,
            isCurrentBookmarked = isCurrentBookmarked,
            onToggleCurrentBookmark = {
                val pinned = BrowserBookmarkRepository.toggleBookmark(currentTitle, currentUrl)
                Toast.makeText(
                    context,
                    context.getString(
                        if (pinned) R.string.browser_bookmark_added else R.string.browser_bookmark_removed
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onOpenBookmark = { bookmark ->
                showBookmarksSheet = false
                inputUrlText = bookmark.url
                activeTab.isAutoOpenedPopup = false
                activeTab.url = bookmark.url
                liveWebViews[activeTab.id]?.loadUrl(bookmark.url)
            },
            onRenameBookmark = { bookmark, newTitle ->
                BrowserBookmarkRepository.renameBookmark(bookmark.id, newTitle)
            },
            onDeleteBookmark = { bookmark ->
                BrowserBookmarkRepository.removeBookmark(bookmark.id)
                Toast.makeText(
                    context,
                    context.getString(R.string.browser_bookmark_removed),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onDismiss = { showBookmarksSheet = false },
        )
    }

    if (showAudioMixerSheet) {
        AudioMixerBottomSheet(
            onDismiss = { showAudioMixerSheet = false },
            onStreamVolumeChanged = { vol ->
                val mutedJs = if (vol <= 0.001f) "true" else "false"
                val volJs = String.format(java.util.Locale.US, "%.3f", vol)
                liveWebViews[activeTab.id]?.evaluateJavascript(
                    "(function(){document.querySelectorAll('video,audio').forEach(function(el){try{el.volume=$volJs;el.muted=$mutedJs;}catch(e){}});})();",
                    null,
                )
            },
        )
    }

    if (showTabSwitcherSheet) {
        TabSwitcherBottomSheet(
            tabs = tabs,
            activeTabId = activeTabId,
            onSelectTab = { selected ->
                selectTab(selected)
                showTabSwitcherSheet = false
            },
            onCloseTab = { toClose ->
                closeTab(toClose)
            },
            onNewTab = {
                openNewTab()
                showTabSwitcherSheet = false
            },
            onDismiss = { showTabSwitcherSheet = false },
        )
    }

    suspend fun enqueueSniffedItem(
        item: SniffedMediaItem,
        saveToVault: Boolean,
        scheduledTime: Long? = null,
        networkRequirement: String = "ANY",
    ) {
        val isAudioItem = !item.isVideo && (
            item.mimeType?.startsWith("audio/", ignoreCase = true) == true ||
                item.displayExt in setOf("MP3", "M4A", "Audio")
            )
        QueueOrchestrator.enqueue(
            context = context,
            url = item.pageUrl.ifBlank { item.effectiveMediaUrl },
            isAudioOnly = isAudioItem,
            customTitle = item.title,
            directMediaUrl = item.effectiveMediaUrl,
            thumbnailUri = item.thumbnailUri,
            preferredQuality = item.effectiveQuality,
            scheduledTime = scheduledTime,
            networkRequirement = networkRequirement,
            isVault = saveToVault,
            headersJson = item.headersJson,
        )
    }

    if (showSnifferSheet) {
        val currentTabUrls = activeTab.detectedMediaList.map { it.url }.toSet()
        val otherTabsMedia = tabs
            .asSequence()
            .filter { it.id != activeTab.id }
            .flatMap { it.detectedMediaList.asSequence() }
            .toList()
        val savedPreviousItems = (otherTabsMedia + cachedSnifferItems)
            .asSequence()
            .filter { item ->
                item.url !in currentTabUrls &&
                    activeTab.detectedMediaList.none { isSameMediaUrl(it.url, item.url) }
            }
            .distinctBy { it.url }
            .sortedByDescending { it.timestamp }
            .toList()

        fun removeFromAllTabsAndCache(target: SniffedMediaItem) {
            val matchingIds = mutableSetOf(target.id)
            tabs.forEach { tab ->
                tab.detectedMediaList.forEach { candidate ->
                    if (candidate.id == target.id || isSameMediaUrl(candidate.url, target.url)) {
                        matchingIds.add(candidate.id)
                    }
                }
                tab.detectedMediaList.removeAll { it.id == target.id || isSameMediaUrl(it.url, target.url) }
            }
            matchingIds.forEach { id ->
                deletedSnifferIds.add(id)
                cancelMetadataJob(id)
            }
            tabSniffers.values.forEach { it.removeItem(target) }
            SnifferCacheRepository.removeItem(target.id, target.url)
        }

        SnifferBottomSheet(
            items = activeTab.detectedMediaList.toList(),
            savedItems = savedPreviousItems,
            onDismiss = { showSnifferSheet = false },
            onBeforeLaunchStream = {
                liveWebViews[activeTab.id]?.evaluateJavascript(
                    "(function(){document.querySelectorAll('video,audio').forEach(function(el){try{el.pause();}catch(e){}});})();",
                    null,
                )
            },
            onClearAll = {
                tabs.forEach { tab ->
                    tab.detectedMediaList.forEach { deletedSnifferIds.add(it.id) }
                    tab.detectedMediaList.clear()
                }
                cachedSnifferItems.forEach { deletedSnifferIds.add(it.id) }
                cancelAllMetadataJobs()
                tabSniffers.values.forEach { it.clear() }
                SnifferCacheRepository.clearAll()
            },
            onClearSaved = {
                tabs.filter { it.id != activeTab.id }.forEach { otherTab ->
                    otherTab.detectedMediaList.forEach { item ->
                        deletedSnifferIds.add(item.id)
                        cancelMetadataJob(item.id)
                    }
                    otherTab.detectedMediaList.clear()
                    tabSniffers[otherTab.id]?.clear()
                }
                cachedSnifferItems
                    .filter { it.url !in currentTabUrls }
                    .forEach { item ->
                        deletedSnifferIds.add(item.id)
                        cancelMetadataJob(item.id)
                    }
                SnifferCacheRepository.clearExceptUrls(currentTabUrls)
            },
            onDeleteItem = { item ->
                removeFromAllTabsAndCache(item)
            },
            onDeleteSavedItem = { item ->
                removeFromAllTabsAndCache(item)
            },
            onRestoreItem = { index, item ->
                val cleanRestored = item.copy(isResolvingMetadata = false)
                deletedSnifferIds.remove(cleanRestored.id)
                attemptedFrameExtractionIds.remove(cleanRestored.id)
                tabSniffers.values.forEach { it.unmarkDeleted(cleanRestored.url) }
                if (activeTab.detectedMediaList.none { it.id == cleanRestored.id || isSameMediaUrl(it.url, cleanRestored.url) }) {
                    val target = index.coerceIn(0, activeTab.detectedMediaList.size)
                    activeTab.detectedMediaList.add(target, cleanRestored)
                }
                SnifferCacheRepository.upsertItem(cleanRestored)
            },
            onRestoreSavedItem = { item ->
                val cleanRestored = item.copy(isResolvingMetadata = false)
                deletedSnifferIds.remove(cleanRestored.id)
                attemptedFrameExtractionIds.remove(cleanRestored.id)
                tabSniffers.values.forEach { it.unmarkDeleted(cleanRestored.url) }
                SnifferCacheRepository.upsertItem(cleanRestored)
            },
            onMoveItem = { fromIndex, toIndex ->
                val list = activeTab.detectedMediaList
                if (fromIndex in list.indices && toIndex in list.indices && fromIndex != toIndex) {
                    val moved = list.removeAt(fromIndex)
                    list.add(toIndex, moved)
                }
            },
            onUpdateItem = { updated ->
                tabs.forEach { tab ->
                    val idx = tab.detectedMediaList.indexOfFirst { it.id == updated.id }
                    if (idx >= 0) {
                        tab.detectedMediaList[idx] = updated
                    }
                }
                SnifferCacheRepository.upsertItem(updated)
                com.suzu.downloader.data.repository.StreamPlaylistRepository.updateItem(updated)
            },
            onUpdateItemsCustomGroup = { updatesById ->
                val urlsById = mutableMapOf<String, String>()
                tabs.forEach { tab ->
                    for (i in tab.detectedMediaList.indices) {
                        val cur = tab.detectedMediaList[i]
                        if (updatesById.containsKey(cur.id)) {
                            val nextGroup = updatesById[cur.id]?.trim()?.takeIf { it.isNotBlank() }
                            urlsById[cur.id] = cur.url
                            val updated = cur.copy(customGroup = nextGroup)
                            tab.detectedMediaList[i] = updated
                            com.suzu.downloader.data.repository.StreamPlaylistRepository.updateItem(updated)
                        }
                    }
                }
                SnifferCacheRepository.updateCustomGroups(updatesById, urlsById)
            },
            onRefreshItemMetadata = { targetItem ->
                deletedSnifferIds.remove(targetItem.id)
                tabs.forEach { tab ->
                    val idx = tab.detectedMediaList.indexOfFirst { it.id == targetItem.id }
                    if (idx >= 0) {
                        tab.detectedMediaList[idx] = targetItem.copy(isResolvingMetadata = true)
                    }
                }
                val job = coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    if (targetItem.id in deletedSnifferIds) return@launch
                    val refreshed = try {
                        SnifferMetadataResolver.resolveMetadata(context, targetItem, forceRefresh = true)
                    } catch (_: Throwable) {
                        targetItem
                    }.copy(isResolvingMetadata = false)

                    if (targetItem.id in deletedSnifferIds) return@launch
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        val stillAlive = applyResolvedMetadataIfAlive(null, targetItem.id, refreshed)
                        if (stillAlive) {
                            val msg = if (refreshed.isLinkExpired && refreshed.httpStatusCode != null) {
                                context.getString(R.string.sniffer_link_expired_toast, refreshed.httpStatusCode)
                            } else {
                                val sizePart = refreshed.formattedSize ?: refreshed.effectiveQuality ?: "OK"
                                context.getString(R.string.sniffer_link_active_toast, sizePart)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                registerMetadataJob(targetItem.id, job)
            },
            onRescanPage = {
                val activeWv = liveWebViews[activeTab.id]
                val sniffer = tabSniffers[activeTab.id]
                val currentUrl = activeTab.activeUrlRef.get().orEmpty().ifBlank { activeTab.url }
                if (activeWv != null && sniffer != null && currentUrl.isNotBlank()) {
                    sniffer.clearDeletedCooldown()
                    scanDomForMedia(activeWv, activeTab, sniffer, currentUrl)
                }
            },
            onDeleteBatch = { targets ->
                targets.forEach { target ->
                    removeFromAllTabsAndCache(target)
                }
            },
            onDownload = { item, saveToVault ->
                coroutineScope.launch {
                    try {
                        enqueueSniffedItem(item, saveToVault)
                        val msg = if (saveToVault) {
                            context.getString(R.string.sniffer_download_enqueued_vault)
                        } else {
                            context.getString(R.string.sniffer_download_enqueued)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.error_add_failed, e.message ?: ""),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
                showSnifferSheet = false
            },
            onDownloadToPc = { item ->
                coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val relay = com.suzu.downloader.sniffer.RarRelayClient.resolveActiveRelayForContext(context)
                    val res = if (relay != null) {
                        com.suzu.downloader.sniffer.RarRelayClient.startDirectDownloadOnPc(
                            relay = relay,
                            url = item.effectiveMediaUrl,
                            filename = item.title,
                            headers = item.headers,
                            isHls = item.isHls,
                        )
                    } else {
                        null
                    }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        val msg = when {
                            relay == null -> context.getString(R.string.pc_transfer_not_found)
                            res != null && res.ok -> context.getString(
                                R.string.sniffer_download_to_pc_started,
                                relay.hostName,
                                res.filename.ifBlank { item.title },
                            )
                            else -> context.getString(
                                R.string.sniffer_download_to_pc_failed,
                                res?.error ?: "Error",
                            )
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
            },
            onBatchDownload = { targets, saveToVault ->
                coroutineScope.launch {
                    var enqueuedCount = 0
                    targets.forEach { target ->
                        try {
                            enqueueSniffedItem(target, saveToVault)
                            enqueuedCount++
                        } catch (_: Exception) {}
                    }
                    if (enqueuedCount > 0) {
                        val msg = if (saveToVault) {
                            context.getString(R.string.sniffer_batch_downloaded_vault, enqueuedCount)
                        } else {
                            context.getString(R.string.sniffer_batch_downloaded, enqueuedCount)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onScheduleDownload = { targets, saveToVault, targetTimestamp, networkReq ->
                coroutineScope.launch {
                    var scheduledCount = 0
                    targets.forEach { target ->
                        try {
                            enqueueSniffedItem(
                                item = target,
                                saveToVault = saveToVault,
                                scheduledTime = targetTimestamp,
                                networkRequirement = networkReq,
                            )
                            scheduledCount++
                        } catch (_: Exception) {}
                    }
                    if (scheduledCount > 0) {
                        val msg = if (scheduledCount == 1) {
                            context.getString(R.string.sniffer_schedule_enqueued)
                        } else {
                            context.getString(R.string.sniffer_batch_scheduled, scheduledCount)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    pendingLinkContext?.let { target ->
        fun enqueueWebLinkDownload(
            url: String,
            customTitle: String?,
            directMediaUrl: String? = null,
        ) {
            val pageUrl = activeTab.activeUrlRef.get().orEmpty()
            val headers = BrowserMediaUtils.collectSessionHeaders(
                targetUrl = url,
                pageUrl = pageUrl,
                userAgent = userAgentRef.get(),
            )
            val headersJson = BrowserMediaUtils.headersToJson(headers)
            coroutineScope.launch {
                try {
                    QueueOrchestrator.enqueue(
                        context = context,
                        url = url,
                        customTitle = customTitle,
                        directMediaUrl = directMediaUrl,
                        headersJson = headersJson,
                    )
                    Toast.makeText(context, context.getString(R.string.sniffer_download_enqueued), Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.error_add_failed, e.message ?: ""),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }

        WebViewLinkContextSheet(
            target = target,
            onOpenInNewTab = { url ->
                openNewTab(
                    url = url,
                    switchToTab = true,
                    openerTabId = activeTab.id,
                    openerUrl = activeTab.activeUrlRef.get().orEmpty().ifBlank { activeTab.url },
                )
            },
            onOpenInBackgroundTab = { url ->
                openNewTab(
                    url = url,
                    switchToTab = false,
                    openerTabId = activeTab.id,
                    openerUrl = activeTab.activeUrlRef.get().orEmpty().ifBlank { activeTab.url },
                )
                Toast.makeText(context, context.getString(R.string.browser_tab_opened_bg), Toast.LENGTH_SHORT).show()
            },
            onCopyUrl = { url ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Link URL", url))
                Toast.makeText(context, context.getString(R.string.browser_link_copied), Toast.LENGTH_SHORT).show()
            },
            onDownloadUrl = { url, suggestedTitle ->
                val cleanTitle = suggestedTitle?.takeIf { it.isNotBlank() }?.let { raw ->
                    com.suzu.downloader.scraper.DirectLinkScraper.sanitizeFileName(raw).takeIf { it.isNotBlank() }
                }
                enqueueWebLinkDownload(url = url, customTitle = cleanTitle)
            },
            onSaveHtmlUrl = { url, suggestedTitle ->
                val rawStem = (suggestedTitle?.takeIf { it.isNotBlank() }
                    ?: android.net.Uri.parse(url).lastPathSegment?.substringBeforeLast('.')
                    ?: android.net.Uri.parse(url).host
                    ?: "page")
                val cleanStem = com.suzu.downloader.scraper.DirectLinkScraper.sanitizeFileName(rawStem)
                    .ifBlank { "page_${System.currentTimeMillis()}" }
                    .take(80)
                val htmlTitle = if (cleanStem.endsWith(".html", ignoreCase = true) || cleanStem.endsWith(".htm", ignoreCase = true)) {
                    cleanStem
                } else {
                    "$cleanStem.html"
                }
                enqueueWebLinkDownload(
                    url = url,
                    customTitle = htmlTitle,
                    directMediaUrl = url,
                )
            },
            onDismiss = { pendingLinkContext = null },
        )
    }

    if (showShieldsDialog) {
        BraveShieldsDialog(
            blockedCount = activeTab.blockedAdsCount,
            shieldsEnabled = shieldsEnabled,
            onToggleShields = { enabled ->
                shieldsEnabled = enabled
                shieldsEnabledRef.set(enabled)
                liveWebViews[activeTab.id]?.reload()
            },
            lastUpdatedTimestamp = lastAdblockUpdateTs,
            isUpdating = isUpdatingAdblock,
            onUpdateFilters = {
                if (!isUpdatingAdblock) {
                    isUpdatingAdblock = true
                    coroutineScope.launch {
                        try {
                            val result = adblockManager.updateFilterLists(context)
                            if (result.isSuccess) {
                                val count = result.getOrNull() ?: 0
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.adblock_update_success, count),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                val err = result.exceptionOrNull()?.message
                                val msg = if (err.isNullOrBlank()) {
                                    context.getString(R.string.adblock_update_failed_generic)
                                } else {
                                    context.getString(R.string.adblock_update_failed, err)
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            isUpdatingAdblock = false
                        }
                    }
                }
            },
            onDismiss = { showShieldsDialog = false },
        )
    }

    if (showSearchEngineDialog) {
        val engineDescriptions = mapOf(
            BrowserSearchEngine.DUCKDUCKGO to R.string.browser_search_engine_ddg_desc,
            BrowserSearchEngine.BRAVE to R.string.browser_search_engine_brave_desc,
            BrowserSearchEngine.STARTPAGE to R.string.browser_search_engine_startpage_desc,
            BrowserSearchEngine.BING to R.string.browser_search_engine_bing_desc,
            BrowserSearchEngine.GOOGLE to R.string.browser_search_engine_google_desc,
        )
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSearchEngineDialog = false },
            title = { Text(stringResource(R.string.browser_search_engine_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BrowserSearchEngine.entries.forEach { engine ->
                        val selectEngine = {
                            UserPreferencesRepository.saveBrowserSearchEngineSync(context, engine)
                            showSearchEngineDialog = false
                            val curUrl = activeTab.url.lowercase()
                            val isOnSearchPage = curUrl.isBlank() ||
                                curUrl.contains("google.") ||
                                curUrl.contains("duckduckgo.com") ||
                                curUrl.contains("search.brave.com") ||
                                curUrl.contains("startpage.com") ||
                                curUrl.contains("bing.com")
                            if (isOnSearchPage) {
                                inputUrlText = engine.homeUrl
                                activeTab.url = engine.homeUrl
                                liveWebViews[activeTab.id]?.loadUrl(engine.homeUrl)
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectEngine() }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            androidx.compose.material3.RadioButton(
                                selected = searchEngine == engine,
                                onClick = { selectEngine() },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = engine.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                engineDescriptions[engine]?.let { descRes ->
                                    Text(
                                        text = stringResource(descRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showSearchEngineDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingSslPrompt?.let { (host, handler) ->
        SslErrorWarningDialog(
            host = host,
            onProceed = {
                if (host.isNotBlank() && !trustedSslHosts.contains(host)) {
                    trustedSslHosts.add(host)
                }
                handler.proceed()
                pendingSslPrompt = null
            },
            onCancel = {
                handler.cancel()
                pendingSslPrompt = null
            },
        )
    }
}
