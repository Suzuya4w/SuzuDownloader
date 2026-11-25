package com.suzu.downloader.ui.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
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
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.suzu.downloader.R
import com.suzu.downloader.adblock.BraveAdblockManager
import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.sniffer.SniffedMediaItem
import com.suzu.downloader.sniffer.SnifferMetadataResolver
import com.suzu.downloader.sniffer.WebMediaSniffer
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.net.URLEncoder

class BrowserActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INITIAL_URL = "extra_initial_url"
        const val DEFAULT_HOME_URL = "https://www.google.com"

        fun createIntent(context: Context, initialUrl: String? = null): Intent {
            return Intent(context, BrowserActivity::class.java).apply {
                if (!initialUrl.isNullOrBlank()) {
                    putExtra(EXTRA_INITIAL_URL, initialUrl)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val rawUrl = intent.getStringExtra(EXTRA_INITIAL_URL)?.trim()
        val initialUrl = if (!rawUrl.isNullOrBlank()) {
            if (rawUrl.startsWith("http://", ignoreCase = true) || rawUrl.startsWith("https://", ignoreCase = true)) {
                rawUrl
            } else {
                "https://$rawUrl"
            }
        } else {
            DEFAULT_HOME_URL
        }

        setContent {
            SuzuDownloaderTheme {
                BrowserScreen(
                    initialUrl = initialUrl,
                    onClose = { finish() },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    initialUrl: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val adblockManager = remember { BraveAdblockManager.getInstance(context) }
    val userAgentRef = remember { java.util.concurrent.atomic.AtomicReference("") }

    // Multi-Tab State
    val tabs = remember { mutableStateListOf(BrowserTab(initialUrl = initialUrl)) }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.firstOrNull() ?: BrowserTab(initialUrl = BrowserActivity.DEFAULT_HOME_URL)

    var inputUrlText by remember { mutableStateOf(activeTab.url) }
    var showSnifferSheet by remember { mutableStateOf(false) }
    var showTabSwitcherSheet by remember { mutableStateOf(false) }

    // Hybrid LRU Cache untuk maksimum 2 instance WebView aktif di memori
    val liveWebViews = remember { mutableMapOf<String, WebView>() }
    val liveTabLruList = remember { mutableListOf<String>() }

    // Sinkronisasi teks URL bar saat tab aktif berganti
    androidx.compose.runtime.LaunchedEffect(activeTabId) {
        inputUrlText = activeTab.url
    }

    fun captureThumbnail(wv: WebView): Bitmap? {
        return try {
            if (wv.width > 0 && wv.height > 0) {
                val bmp = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                wv.draw(canvas)
                val targetWidth = 180
                val targetHeight = (wv.height * (180f / wv.width)).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(bmp, targetWidth, targetHeight, true)
                if (scaled != bmp) bmp.recycle()
                scaled
            } else null
        } catch (_: Throwable) { null }
    }

    fun evictOldestIfNeeded(excludeTabId: String) {
        while (liveTabLruList.size > 2) {
            val oldestId = liveTabLruList.firstOrNull { it != excludeTabId } ?: break
            liveTabLruList.remove(oldestId)
            val oldWv = liveWebViews.remove(oldestId) ?: continue
            val oldTab = tabs.find { it.id == oldestId }
            if (oldTab != null) {
                val thumb = captureThumbnail(oldWv)
                if (thumb != null) {
                    oldTab.previewBitmap?.recycle()
                    oldTab.previewBitmap = thumb
                }
                val b = Bundle()
                oldWv.saveState(b)
                oldTab.savedState = b
            }
            (oldWv.parent as? ViewGroup)?.removeView(oldWv)
            oldWv.stopLoading()
            oldWv.loadUrl("about:blank")
            oldWv.clearHistory()
            oldWv.removeAllViews()
            oldWv.destroy()
        }
    }

    fun openNewTab(url: String = BrowserActivity.DEFAULT_HOME_URL) {
        val curWv = liveWebViews[activeTab.id]
        if (curWv != null) {
            val thumb = captureThumbnail(curWv)
            if (thumb != null) {
                activeTab.previewBitmap?.recycle()
                activeTab.previewBitmap = thumb
            }
        }
        val newTab = BrowserTab(initialUrl = url)
        tabs.add(newTab)
        activeTabId = newTab.id
        inputUrlText = url
    }

    fun selectTab(tab: BrowserTab) {
        if (tab.id != activeTabId) {
            val curWv = liveWebViews[activeTab.id]
            if (curWv != null) {
                val thumb = captureThumbnail(curWv)
                if (thumb != null) {
                    activeTab.previewBitmap?.recycle()
                    activeTab.previewBitmap = thumb
                }
            }
            activeTabId = tab.id
            inputUrlText = tab.url
        }
    }

    fun closeTab(tabToClose: BrowserTab) {
        liveTabLruList.remove(tabToClose.id)
        val wv = liveWebViews.remove(tabToClose.id)
        if (wv != null) {
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.clearHistory()
            wv.removeAllViews()
            wv.destroy()
        }
        tabToClose.previewBitmap?.recycle()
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

    fun getOrCreateLiveWebView(tab: BrowserTab): WebView {
        val existing = liveWebViews[tab.id]
        if (existing != null) {
            liveTabLruList.remove(tab.id)
            liveTabLruList.add(tab.id)
            return existing
        }

        val wv = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(android.graphics.Color.WHITE)

            @SuppressLint("SetJavaScriptEnabled")
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                // Pertahankan User-Agent bawaan WebView agar konsisten dengan header Sec-CH-UA ("Android WebView")
                userAgentRef.set(userAgentString)
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                try {
                    WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
                } catch (_: Throwable) {}
            }

            // Jika Proxy aktif tanpa DoH, gunakan ProxyController native agar TLS handshake tetap memakai BoringSSL Chromium
            val netConfig = NetworkClientProvider.currentConfig
            if (netConfig.dohMode == DohMode.SYSTEM &&
                netConfig.proxyType != AppProxyType.NONE &&
                netConfig.proxyHost.isNotBlank() &&
                WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
            ) {
                try {
                    val scheme = if (netConfig.proxyType == AppProxyType.SOCKS5) "socks5" else "http"
                    val proxyConfig = ProxyConfig.Builder()
                        .addProxyRule("$scheme://${netConfig.proxyHost}:${netConfig.proxyPort}")
                        .build()
                    ProxyController.getInstance().setProxyOverride(proxyConfig, { it.run() }, {})
                } catch (_: Throwable) {}
            } else if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                try {
                    ProxyController.getInstance().clearProxyOverride({ it.run() }, {})
                } catch (_: Throwable) {}
            }

            addJavascriptInterface(
                object {
                    @android.webkit.JavascriptInterface
                    fun getCosmeticPayload(url: String): String {
                        if (isWafChallengeUrl(url)) return ""
                        val cosmetic = adblockManager.getCosmeticResources(url)
                        return adblockManager.generateCosmeticScript(cosmetic)
                    }
                },
                "SuzuShieldBridge"
            )

            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(
                    this,
                    BraveAdblockManager.DOCUMENT_START_BOOTSTRAP_JS,
                    setOf("*")
                )
            }

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
                val guessedFileName = URLUtil.guessFileName(downloadUrl, contentDisposition, mimeType)
                val isAudio = mimeType?.startsWith("audio/", ignoreCase = true) == true
                val pageUrl = tab.activeUrlRef.get().orEmpty()
                val headersMap = mutableMapOf<String, String>()
                val ua = userAgent ?: userAgentRef.get()
                if (!ua.isNullOrBlank()) headersMap["User-Agent"] = ua
                if (pageUrl.isNotBlank()) headersMap["Referer"] = pageUrl

                val quality = SnifferMetadataResolver.extractQualityFromText("$guessedFileName $downloadUrl")
                val posterUri = tab.activePosterRef.get().takeIf { it.isNotBlank() }

                val detectedItem = SniffedMediaItem(
                    url = downloadUrl,
                    mimeType = mimeType,
                    title = guessedFileName,
                    pageUrl = pageUrl,
                    headers = headersMap,
                    isVideo = !isAudio,
                    quality = quality,
                    thumbnailUri = posterUri,
                )
                mainHandler.post {
                    val existingIdx = tab.detectedMediaList.indexOfFirst {
                        isSameMediaUrl(it.url, downloadUrl)
                    }
                    val targetItem = if (existingIdx >= 0) {
                        val existing = tab.detectedMediaList[existingIdx]
                        val updated = existing.copy(
                            title = selectBetterMediaTitle(existing.title, guessedFileName),
                            mimeType = mimeType ?: existing.mimeType,
                            headers = if (headersMap.isNotEmpty()) headersMap else existing.headers,
                            isVideo = !isAudio,
                            quality = quality ?: existing.quality,
                            thumbnailUri = posterUri ?: existing.thumbnailUri,
                        )
                        tab.detectedMediaList[existingIdx] = updated
                        updated
                    } else {
                        tab.detectedMediaList.add(0, detectedItem)
                        detectedItem
                    }
                    showSnifferSheet = true

                    coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        val resolved = SnifferMetadataResolver.resolveMetadata(context, targetItem)
                        if (resolved != targetItem) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                val idx = tab.detectedMediaList.indexOfFirst { it.id == targetItem.id }
                                if (idx >= 0) {
                                    tab.detectedMediaList[idx] = resolved
                                }
                            }
                        }
                    }
                }
            }

            val tabSniffer = WebMediaSniffer(
                onMediaDetected = { item ->
                    mainHandler.post {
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
                            tab.detectedMediaList.add(0, item)
                            item
                        }

                        coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            val resolved = SnifferMetadataResolver.resolveMetadata(context, targetItem)
                            if (resolved != targetItem) {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    val idx = tab.detectedMediaList.indexOfFirst { it.id == targetItem.id }
                                    if (idx >= 0) {
                                        tab.detectedMediaList[idx] = resolved
                                    }
                                }
                            }
                        }
                    }
                }
            )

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

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?
                ): Boolean {
                    // Tolak popup otomatis yang tidak berasal dari sentuhan user
                    if (!isUserGesture) {
                        mainHandler.post { tab.blockedAdsCount++ }
                        return false
                    }

                    val hitTest = view?.hitTestResult
                    val targetUrl = hitTest?.extra
                    val isRealLink = hitTest?.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                        hitTest?.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE

                    // Jika user menyentuh tautan asli dan bukan iklan, buka di Tab Baru
                    if (isRealLink && !targetUrl.isNullOrBlank() &&
                        (targetUrl.startsWith("http://", ignoreCase = true) || targetUrl.startsWith("https://", ignoreCase = true))
                    ) {
                        val isAd = adblockManager.shouldBlockRequest(
                            url = targetUrl,
                            sourceUrl = tab.activeUrlRef.get().orEmpty(),
                            requestType = "main_frame",
                            method = "GET"
                        )
                        if (!isAd) {
                            mainHandler.post { openNewTab(targetUrl) }
                            return false
                        }
                    }

                    // Pop-under / click-hijack diblokir
                    mainHandler.post { tab.blockedAdsCount++ }
                    return false
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false

                    // Blokir skema eksternal/iklan
                    if (url.startsWith("intent://") || url.startsWith("market://") ||
                        (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true))
                    ) {
                        return true
                    }

                    // Cegat redirect iklan/tracker pada frame utama
                    if (request.isForMainFrame) {
                        val sourcePage = tab.activeUrlRef.get().orEmpty()
                        if (adblockManager.shouldBlockRequest(url = url, sourceUrl = sourcePage, requestType = "main_frame", method = request.method ?: "GET")) {
                            mainHandler.post { tab.blockedAdsCount++ }
                            return true
                        }
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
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

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    tab.isLoading = false
                    if (!url.isNullOrBlank()) {
                        tab.url = url
                        tab.activeUrlRef.set(url)
                        if (tab.id == activeTabId) {
                            inputUrlText = url
                        }

                        // Ekstrak poster video atau OpenGraph image
                        view?.evaluateJavascript(
                            """(function() {
                                var og = document.querySelector('meta[property="og:image"]');
                                if (og && og.content) return og.content;
                                var v = document.querySelector('video');
                                if (v && v.poster) return v.poster;
                                return '';
                            })()"""
                        ) { res ->
                            val clean = res?.trim('"', ' ', '\'').orEmpty()
                            if (clean.isNotBlank() && clean != "null" && (clean.startsWith("http://") || clean.startsWith("https://"))) {
                                tab.activePosterRef.set(clean)
                            }
                        }

                        if (!isWafChallengeUrl(url)) {
                            coroutineScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                                try {
                                    val cosmetic = adblockManager.getCosmeticResources(url)
                                    val cosmeticScript = adblockManager.generateCosmeticScript(cosmetic)
                                    if (cosmeticScript.isNotBlank()) {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            view?.evaluateJavascript(cosmeticScript, null)
                                        }
                                    }
                                } catch (_: Throwable) {}
                            }
                        }
                    }
                    tab.canGoBack = view?.canGoBack() ?: false
                    tab.canGoForward = view?.canGoForward() ?: false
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

                        val reqType = when {
                            request.isForMainFrame -> "main_frame"
                            secFetchDest == "iframe" || secFetchDest == "frame" -> "sub_frame"
                            secFetchDest == "script" || lower.endsWith(".js") || lower.contains(".js?") -> "script"
                            secFetchDest == "style" || acceptHeader.contains("text/css") || lower.endsWith(".css") || lower.contains(".css?") -> "stylesheet"
                            secFetchDest == "image" || acceptHeader.contains("image/") || lower.matches(Regex(".*\\.(jpg|jpeg|png|gif|webp|svg|ico)(\\?.*)?$")) -> "image"
                            secFetchDest == "video" || secFetchDest == "audio" || lower.matches(Regex(".*\\.(mp4|m3u8|mpd|ts|webm|mp3)(\\?.*)?$")) -> "media"
                            secFetchDest == "empty" || acceptHeader.contains("application/json") -> "xmlhttprequest"
                            else -> "other"
                        }

                        val isChallengePath = isWafChallengeUrl(reqUrl) || isWafChallengeUrl(page)

                        // 1. Cek apakah request diblokir oleh Brave Adblock Engine (kecualikan jalur verifikasi WAF/Cloudflare)
                        if (!isChallengePath &&
                            adblockManager.shouldBlockRequest(url = reqUrl, sourceUrl = page, requestType = reqType, method = method)
                        ) {
                            mainHandler.post { tab.blockedAdsCount++ }
                            return WebResourceResponse(
                                "text/plain",
                                "UTF-8",
                                ByteArrayInputStream(ByteArray(0)),
                            )
                        }

                        // 2. Teruskan request non-iklan ke Video Sniffer
                        val title = tab.activeTitleRef.get().takeIf { it.isNotBlank() }
                        val ua = headers["User-Agent"]
                            ?: headers["user-agent"]
                            ?: userAgentRef.get()
                        val poster = tab.activePosterRef.get().takeIf { it.isNotBlank() }
                        // Utamakan URL halaman utama tab yang sedang dikunjungi user (misal halaman episode streaming)
                        val userPageUrl = tab.activeUrlRef.get().takeIf { it.isNotBlank() } ?: page
                        tabSniffer.interceptRequest(request, userPageUrl, title, ua, poster)

                        // 3. Gunakan OkHttp hanya jika DoH aktif (jika SYSTEM tanpa proxy, atau Proxy via ProxyController, biarkan Chromium native)
                        val netConfig = NetworkClientProvider.currentConfig
                        val shouldUseOkHttp = netConfig.dohMode != DohMode.SYSTEM
                        if (shouldUseOkHttp &&
                            method.equals("GET", ignoreCase = true) &&
                            (reqUrl.startsWith("http://", ignoreCase = true) || reqUrl.startsWith("https://", ignoreCase = true))
                        ) {
                            val dohResponse = executeWithOkHttp(
                                url = reqUrl,
                                request = request,
                                sniffer = tabSniffer,
                                pageUrl = userPageUrl,
                                pageTitle = title,
                                customUserAgent = ua,
                                posterUri = poster,
                            )
                            if (dohResponse != null) {
                                return dohResponse
                            }
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                    handler?.proceed()
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    Toast.makeText(
                        context,
                        "Halaman dimuat ulang karena memori renderer penuh",
                        Toast.LENGTH_SHORT
                    ).show()
                    view?.reload()
                    return true
                }
            }

            if (tab.savedState != null) {
                restoreState(tab.savedState!!)
            } else {
                loadUrl(tab.url)
            }
        }

        liveWebViews[tab.id] = wv
        liveTabLruList.remove(tab.id)
        liveTabLruList.add(tab.id)
        evictOldestIfNeeded(tab.id)
        return wv
    }

    BackHandler {
        if (showTabSwitcherSheet) {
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

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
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
            tabs.forEach { tab ->
                tab.previewBitmap?.recycle()
                tab.previewBitmap = null
            }
        }
    }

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
                                        else -> "https://www.google.com/search?q=${URLEncoder.encode(trimmed, "UTF-8")}"
                                    }
                                    activeTab.url = targetUrl
                                    liveWebViews[activeTab.id]?.loadUrl(targetUrl)
                                }
                            ),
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

                        // Brave Shields Indicator
                        IconButton(onClick = {
                            Toast.makeText(
                                context,
                                context.getString(R.string.brave_shields_status, activeTab.blockedAdsCount),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }) {
                            BadgedBox(
                                badge = {
                                    if (activeTab.blockedAdsCount > 0) {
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
                                    tint = if (activeTab.blockedAdsCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    try {
                                        val externalIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(targetUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(externalIntent)
                                    } catch (_: Exception) {
                                        Toast.makeText(context, context.getString(R.string.error_invalid_url), Toast.LENGTH_SHORT).show()
                                    }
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
                            inputUrlText = BrowserActivity.DEFAULT_HOME_URL
                            activeTab.url = BrowserActivity.DEFAULT_HOME_URL
                            liveWebViews[activeTab.id]?.loadUrl(BrowserActivity.DEFAULT_HOME_URL)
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
                            val curWv = liveWebViews[activeTab.id]
                            if (curWv != null) {
                                val thumb = captureThumbnail(curWv)
                                if (thumb != null) {
                                    activeTab.previewBitmap?.recycle()
                                    activeTab.previewBitmap = thumb
                                }
                            }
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

                    Spacer(modifier = Modifier.weight(1f))

                    // Media Sniffer Pill / Trigger Button
                    BadgedBox(
                        badge = {
                            if (activeTab.detectedMediaList.isNotEmpty()) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ) {
                                    Text(
                                        text = activeTab.detectedMediaList.size.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                }
                            }
                        }
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { showSnifferSheet = true },
                            containerColor = if (activeTab.detectedMediaList.isNotEmpty()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (activeTab.detectedMediaList.isNotEmpty()) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    text = if (activeTab.detectedMediaList.isNotEmpty()) {
                                        stringResource(R.string.sniffer_media_found, activeTab.detectedMediaList.size)
                                    } else {
                                        stringResource(R.string.sniffer_sniff)
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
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
                    val activeWv = getOrCreateLiveWebView(activeTab)
                    if (container.childCount == 0 || container.getChildAt(0) != activeWv) {
                        (activeWv.parent as? ViewGroup)?.removeView(activeWv)
                        container.removeAllViews()
                        container.addView(
                            activeWv,
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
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

    if (showSnifferSheet) {
        SnifferBottomSheet(
            items = activeTab.detectedMediaList,
            onDismiss = { showSnifferSheet = false },
            onClearAll = {
                activeTab.detectedMediaList.clear()
            },
            onDeleteItem = { item ->
                activeTab.detectedMediaList.remove(item)
            },
            onRestoreItem = { index, item ->
                val target = index.coerceIn(0, activeTab.detectedMediaList.size)
                activeTab.detectedMediaList.add(target, item)
            },
            onMoveItem = { fromIndex, toIndex ->
                val list = activeTab.detectedMediaList
                if (fromIndex in list.indices && toIndex in list.indices && fromIndex != toIndex) {
                    val moved = list.removeAt(fromIndex)
                    list.add(toIndex, moved)
                }
            },
            onDownload = { item, saveToVault ->
                coroutineScope.launch {
                    try {
                        QueueOrchestrator.enqueue(
                            context = context,
                            url = item.pageUrl.ifBlank { item.url },
                            isAudioOnly = !item.isVideo,
                            customTitle = item.title,
                            directMediaUrl = item.url,
                            thumbnailUri = item.thumbnailUri,
                            preferredQuality = item.quality,
                            isVault = saveToVault,
                            headersJson = item.headersJson,
                        )
                        val msg = if (saveToVault) {
                            context.getString(R.string.sniffer_download_enqueued_vault)
                        } else {
                            context.getString(R.string.sniffer_download_enqueued)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(context, "Gagal menambahkan: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
                showSnifferSheet = false
            },
        )
    }
}

/**
 * Menjalankan request GET via NetworkClientProvider (OkHttp dengan DoH/Proxy)
 * untuk menembus sensor ISP dan DNS hijacking langsung dari aplikasi tanpa perlu konfigurasi HP.
 */
private fun executeWithOkHttp(
    url: String,
    request: WebResourceRequest,
    sniffer: com.suzu.downloader.sniffer.WebMediaSniffer? = null,
    pageUrl: String = "",
    pageTitle: String? = null,
    customUserAgent: String? = null,
    posterUri: String? = null,
): WebResourceResponse? {
    return try {
        val reqBuilder = Request.Builder()
            .url(url)
            .get()

        request.requestHeaders?.forEach { (key, value) ->
            if (!key.equals("Accept-Encoding", ignoreCase = true) &&
                !key.equals("If-None-Match", ignoreCase = true) &&
                !key.equals("If-Modified-Since", ignoreCase = true) &&
                !key.equals("X-Requested-With", ignoreCase = true)
            ) {
                reqBuilder.header(key, value)
            }
        }

        // Lengkapi header standar browser pada main_frame/sub_frame agar tidak ditolak WAF/HAProxy
        if (request.isForMainFrame) {
            val hasAccept = request.requestHeaders?.keys?.any { it.equals("Accept", ignoreCase = true) } == true
            if (!hasAccept) {
                reqBuilder.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            }
            val hasUpgrade = request.requestHeaders?.keys?.any { it.equals("Upgrade-Insecure-Requests", ignoreCase = true) } == true
            if (!hasUpgrade) {
                reqBuilder.header("Upgrade-Insecure-Requests", "1")
            }
            val hasFetchDest = request.requestHeaders?.keys?.any { it.equals("Sec-Fetch-Dest", ignoreCase = true) } == true
            if (!hasFetchDest) {
                reqBuilder.header("Sec-Fetch-Dest", "document")
                reqBuilder.header("Sec-Fetch-Mode", "navigate")
                reqBuilder.header("Sec-Fetch-Site", "none")
                reqBuilder.header("Sec-Fetch-User", "?1")
            }
        }

        // Pertahankan User-Agent WebView agar konsisten dengan sesi browser (cegah rotasi acak WAF/503)
        val hasUaHeader = request.requestHeaders?.keys?.any { it.equals("User-Agent", ignoreCase = true) } == true
        if (!hasUaHeader && !customUserAgent.isNullOrBlank()) {
            reqBuilder.header("User-Agent", customUserAgent)
        }

        // Sertakan Accept-Language standar browser jika belum ada agar tidak ditolak reverse proxy/WAF
        val hasAcceptLang = request.requestHeaders?.keys?.any { it.equals("Accept-Language", ignoreCase = true) } == true
        if (!hasAcceptLang) {
            reqBuilder.header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
        }

        // Teruskan cookies aktif dari CookieManager jika belum ada
        val hasCookieHeader = request.requestHeaders?.keys?.any { it.equals("Cookie", ignoreCase = true) } == true
        if (!hasCookieHeader) {
            val cookies = CookieManager.getInstance().getCookie(url)
            if (!cookies.isNullOrBlank()) {
                reqBuilder.header("Cookie", cookies)
            }
        }

        val response = NetworkClientProvider.browserClient.newCall(reqBuilder.build()).execute()
        val code = response.code

        val serverHeader = response.header("Server").orEmpty().lowercase()
        val isWafChallenge503 = code == 503 && (
            !response.header("cf-mitigated").isNullOrBlank() ||
                !response.header("cf-ray").isNullOrBlank() ||
                serverHeader.contains("cloudflare") ||
                serverHeader.contains("ddos-guard")
            )

        // KRUSIAL: Jangan pernah kembalikan 204, 304, atau 3xx dengan body stream ke WebResourceResponse
        // karena menyebabkan Chromium native crash (SIGABRT).
        // Untuk 503, teruskan hanya jika merupakan JS Challenge Cloudflare/DDoS-Guard agar DoH tetap bekerja;
        // untuk 503 lain (misal HAProxy menolak TLS OkHttp), kembalikan null agar Chromium native mencoba ulang.
        if (code == 204 || code == 304 || code in 300..399 ||
            (!response.isSuccessful && code >= 400 && code != 403 && code != 404 && !isWafChallenge503)
        ) {
            response.close()
            return null
        }

        // Jika terjadi redirect di OkHttp sehingga URL akhir berbeda (hanya untuk main_frame),
        // serahkan ke WebView native agar relative path dan URL bar terupdate
        if (request.isForMainFrame && !response.request.url.toString().equals(url, ignoreCase = true)) {
            response.close()
            return null
        }

        // Sinkronisasi Set-Cookie dari respon server ke CookieManager
        val setCookieHeaders = response.headers.values("Set-Cookie")
        if (setCookieHeaders.isNotEmpty()) {
            val cookieManager = CookieManager.getInstance()
            setCookieHeaders.forEach { cookieStr ->
                cookieManager.setCookie(url, cookieStr)
            }
        }

        // Buang header encoding/length karena OkHttp sudah men-decompress stream secara otomatis
        val ignoredHeaders = setOf(
            "content-encoding",
            "transfer-encoding",
            "content-length",
            "connection"
        )
        val responseHeaders = mutableMapOf<String, String>()
        for (i in 0 until response.headers.size) {
            val name = response.headers.name(i)
            if (name.lowercase() !in ignoredHeaders) {
                responseHeaders[name] = response.headers.value(i)
            }
        }

        val rawContentType = response.header("Content-Type") ?: "text/html; charset=utf-8"
        val mimeType = rawContentType.substringBefore(";").trim().ifBlank { "text/html" }

        // Content-Type Media Sniffing: Tangkap stream media tersembunyi / PlayMogo HLS
        if (response.isSuccessful && sniffer != null) {
            val lowerMime = mimeType.lowercase()
            if (lowerMime.startsWith("video/") ||
                lowerMime.startsWith("audio/") ||
                lowerMime.contains("mpegurl") ||
                lowerMime.contains("dash+xml")
            ) {
                val finalUrl = response.request.url.toString()
                sniffer.interceptResponse(
                    finalUrl = finalUrl,
                    contentType = mimeType,
                    request = request,
                    pageUrl = pageUrl,
                    pageTitle = pageTitle,
                    customUserAgent = customUserAgent,
                    initialThumbnailUri = posterUri,
                )
            }
        }
        val encoding = if (rawContentType.contains("charset=", ignoreCase = true)) {
            rawContentType.substringAfter("charset=", "").substringBefore(";").trim().ifBlank { "UTF-8" }
        } else {
            "UTF-8"
        }

        val stream = response.body?.byteStream() ?: ByteArrayInputStream(ByteArray(0))

        WebResourceResponse(
            mimeType,
            encoding,
            code,
            response.message.ifBlank { "OK" },
            responseHeaders,
            stream
        )
    } catch (_: Throwable) {
        null
    }
}

private fun isWafChallengeUrl(url: String): Boolean = BraveAdblockManager.isChallengeUrl(url)

private fun isSameMediaUrl(url1: String, url2: String): Boolean {
    if (url1.equals(url2, ignoreCase = true)) return true

    val u1 = url1.substringBefore('?').substringBefore('#').trimEnd('/')
    val u2 = url2.substringBefore('?').substringBefore('#').trimEnd('/')
    if (u1.equals(u2, ignoreCase = true)) return true

    // Cek pola /d/<token> (mp4upload, dll)
    if (u1.contains("/d/") && u2.contains("/d/")) {
        val id1 = u1.substringAfter("/d/").substringBefore('/')
        val id2 = u2.substringAfter("/d/").substringBefore('/')
        if (id1.isNotBlank() && id2.isNotBlank() && id1.equals(id2, ignoreCase = true)) {
            return true
        }
    }

    // Cek nama berkas jika pada host yang identik
    val file1 = u1.substringAfterLast('/')
    val file2 = u2.substringAfterLast('/')
    if (file1.isNotBlank() && file1.contains('.') && file1.equals(file2, ignoreCase = true)) {
        try {
            val host1 = java.net.URI(u1).host?.removePrefix("www.")
            val host2 = java.net.URI(u2).host?.removePrefix("www.")
            if (host1 != null && host2 != null) {
                val domain1 = host1.split('.').takeLast(2).joinToString(".")
                val domain2 = host2.split('.').takeLast(2).joinToString(".")
                if (domain1.equals(domain2, ignoreCase = true)) return true
            }
        } catch (_: Exception) {}
    }
    return false
}

private fun selectBetterMediaTitle(existingTitle: String, newTitle: String): String {
    val t1 = existingTitle.trim()
    val t2 = newTitle.trim()
    if (t1.isBlank()) return t2
    if (t2.isBlank()) return t1

    fun isGenericSiteTitle(t: String): Boolean {
        val low = t.lowercase()
        return low.contains("mp4upload") ||
                low.contains("easy way to backup") ||
                low.contains("streamtape") ||
                low.contains("doodstream") ||
                low.contains("watch video") ||
                low.contains("cloud storage") ||
                low.contains("file host") ||
                low.contains("download video") ||
                low.startsWith("http://") ||
                low.startsWith("https://") ||
                low.startsWith("media_")
    }

    val t1Generic = isGenericSiteTitle(t1)
    val t2Generic = isGenericSiteTitle(t2)

    if (t1Generic && !t2Generic) return t2
    if (!t1Generic && t2Generic) return t1

    val t1HasTags = t1.contains('[') || t1.contains(']') || t1.contains(".mp4", ignoreCase = true) || t1.contains(" - ")
    val t2HasTags = t2.contains('[') || t2.contains(']') || t2.contains(".mp4", ignoreCase = true) || t2.contains(" - ")
    if (t2HasTags && !t1HasTags) return t2
    if (t1HasTags && !t2HasTags) return t1

    return if (t2.length > t1.length) t2 else t1
}
