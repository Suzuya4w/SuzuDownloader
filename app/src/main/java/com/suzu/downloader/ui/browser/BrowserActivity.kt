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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.suzu.downloader.R
import com.suzu.downloader.adblock.BraveAdblockManager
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

    var currentUrl by remember { mutableStateOf(initialUrl) }
    var inputUrlText by remember { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var progress by remember { mutableFloatStateOf(0f) }
    var isLoading by remember { mutableStateOf(true) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }

    // Thread-safe holders untuk dibaca dari Chromium background thread (shouldInterceptRequest)
    val activeUrlRef = remember { java.util.concurrent.atomic.AtomicReference(initialUrl) }
    val activeTitleRef = remember { java.util.concurrent.atomic.AtomicReference("") }
    val activePosterRef = remember { java.util.concurrent.atomic.AtomicReference("") }
    val userAgentRef = remember { java.util.concurrent.atomic.AtomicReference("") }

    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var showSnifferSheet by remember { mutableStateOf(false) }

    val adblockManager = remember { BraveAdblockManager.getInstance(context) }
    var blockedAdsCount by remember { mutableIntStateOf(0) }
    val blockedCounter = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    val isBlockedUpdatePending = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    val detectedMediaList = remember { mutableStateListOf<SniffedMediaItem>() }
    val sniffer = remember {
        WebMediaSniffer(
            onMediaDetected = { item ->
                // Pastikan penambahan ke daftar Compose berjalan di main thread
                mainHandler.post {
                    val norm = item.url.substringBefore('?').trimEnd('/')
                    val existingIdx = detectedMediaList.indexOfFirst {
                        it.url == item.url || it.url.substringBefore('?').trimEnd('/') == norm
                    }
                    val targetItem = if (existingIdx >= 0) {
                        val existing = detectedMediaList[existingIdx]
                        val merged = existing.copy(
                            title = if (existing.title.length > item.title.length) existing.title else item.title,
                            thumbnailUri = existing.thumbnailUri ?: item.thumbnailUri,
                            quality = existing.quality ?: item.quality,
                            sizeBytes = existing.sizeBytes ?: item.sizeBytes,
                        )
                        detectedMediaList[existingIdx] = merged
                        merged
                    } else {
                        detectedMediaList.add(0, item)
                        item
                    }

                    // Resolusi metadata lanjutan (Ukuran, Kualitas, Durasi, Thumbnail) di latar belakang
                    coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        val resolved = SnifferMetadataResolver.resolveMetadata(context, targetItem)
                        if (resolved != targetItem) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                val idx = detectedMediaList.indexOfFirst { it.id == targetItem.id }
                                if (idx >= 0) {
                                    detectedMediaList[idx] = resolved
                                }
                            }
                        }
                    }
                }
            }
        )
    }

    BackHandler {
        if (showSnifferSheet) {
            showSnifferSheet = false
        } else if (webViewInstance?.canGoBack() == true) {
            webViewInstance?.goBack()
        } else {
            onClose()
        }
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            webViewInstance?.apply {
                stopLoading()
                loadUrl("about:blank")
                clearHistory()
                removeAllViews()
                destroy()
            }
            webViewInstance = null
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
                                    webViewInstance?.loadUrl(targetUrl)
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
                                context.getString(R.string.brave_shields_status, blockedAdsCount),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }) {
                            BadgedBox(
                                badge = {
                                    if (blockedAdsCount > 0) {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        ) {
                                            Text(
                                                text = blockedAdsCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = stringResource(R.string.brave_shields_title),
                                    tint = if (blockedAdsCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }

                        IconButton(onClick = { webViewInstance?.reload() }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.browser_refresh),
                            )
                        }
                    }

                    if (isLoading) {
                        LinearProgressIndicator(
                            progress = { progress },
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
                        onClick = { webViewInstance?.goBack() },
                        enabled = canGoBack,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.browser_back),
                            tint = if (canGoBack) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                        )
                    }

                    IconButton(
                        onClick = { webViewInstance?.goForward() },
                        enabled = canGoForward,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = stringResource(R.string.browser_forward),
                            tint = if (canGoForward) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                        )
                    }

                    IconButton(
                        onClick = {
                            inputUrlText = BrowserActivity.DEFAULT_HOME_URL
                            webViewInstance?.loadUrl(BrowserActivity.DEFAULT_HOME_URL)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = stringResource(R.string.browser_home),
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // Media Sniffer Pill / Trigger Button
                    BadgedBox(
                        badge = {
                            if (detectedMediaList.isNotEmpty()) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ) {
                                    Text(
                                        text = detectedMediaList.size.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                }
                            }
                        }
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { showSnifferSheet = true },
                            containerColor = if (detectedMediaList.isNotEmpty()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (detectedMediaList.isNotEmpty()) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    text = if (detectedMediaList.isNotEmpty()) {
                                        stringResource(R.string.sniffer_media_found, detectedMediaList.size)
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
                    WebView(ctx).apply {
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
                            // Anti-Popup Ad Guard: Tangani window baru lewat WebChromeClient.onCreateWindow
                            setSupportMultipleWindows(true)
                            javaScriptCanOpenWindowsAutomatically = false
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            // Gunakan UA bawaan tanpa token '; wv'
                            userAgentString = userAgentString.replace("; wv", "")
                            userAgentRef.set(userAgentString)
                        }

                        // Tambahkan JavascriptInterface untuk injeksi cepat saat document_start
                        addJavascriptInterface(
                            object {
                                @android.webkit.JavascriptInterface
                                fun getCosmeticPayload(url: String): String {
                                    val cosmetic = adblockManager.getCosmeticResources(url)
                                    return adblockManager.generateCosmeticScript(cosmetic)
                                }
                            },
                            "SuzuShieldBridge"
                        )

                        // Aktifkan injeksi JS sebelum DOM selesai dimuat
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

                        // Tangani klik tombol download pada halaman web (misal tombol "Download Now")
                        setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
                            val guessedFileName = URLUtil.guessFileName(downloadUrl, contentDisposition, mimeType)
                            val isAudio = mimeType?.startsWith("audio/", ignoreCase = true) == true
                            val pageUrl = activeUrlRef.get().orEmpty()
                            val headersMap = mutableMapOf<String, String>()
                            val ua = userAgent ?: userAgentRef.get()
                            if (!ua.isNullOrBlank()) headersMap["User-Agent"] = ua
                            if (pageUrl.isNotBlank()) headersMap["Referer"] = pageUrl

                            val quality = SnifferMetadataResolver.extractQualityFromText("$guessedFileName $downloadUrl")
                            val posterUri = activePosterRef.get().takeIf { it.isNotBlank() }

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
                                val norm = downloadUrl.substringBefore('?').trimEnd('/')
                                val existingIdx = detectedMediaList.indexOfFirst {
                                    it.url == downloadUrl ||
                                    it.url.substringBefore('?').trimEnd('/') == norm ||
                                    (it.url.contains("/d/") && downloadUrl.contains("/d/") &&
                                        it.url.substringAfter("/d/").substringBefore('/') == downloadUrl.substringAfter("/d/").substringBefore('/'))
                                }
                                val targetItem = if (existingIdx >= 0) {
                                    val existing = detectedMediaList[existingIdx]
                                    val updated = existing.copy(
                                        title = guessedFileName,
                                        mimeType = mimeType ?: existing.mimeType,
                                        headers = if (headersMap.isNotEmpty()) headersMap else existing.headers,
                                        isVideo = !isAudio,
                                        quality = quality ?: existing.quality,
                                        thumbnailUri = posterUri ?: existing.thumbnailUri,
                                    )
                                    detectedMediaList[existingIdx] = updated
                                    updated
                                } else {
                                    detectedMediaList.add(0, detectedItem)
                                    detectedItem
                                }
                                showSnifferSheet = true

                                // Resolusi ukuran dan metadata lanjutan secara asinkron
                                coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    val resolved = SnifferMetadataResolver.resolveMetadata(context, targetItem)
                                    if (resolved != targetItem) {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            val idx = detectedMediaList.indexOfFirst { it.id == targetItem.id }
                                            if (idx >= 0) {
                                                detectedMediaList[idx] = resolved
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress / 100f
                                isLoading = newProgress < 100
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                super.onReceivedTitle(view, title)
                                if (!title.isNullOrBlank()) {
                                    pageTitle = title
                                    activeTitleRef.set(title)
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
                                    blockedCounter.incrementAndGet()
                                    blockedAdsCount = blockedCounter.get()
                                    return false
                                }

                                val hitTest = view?.hitTestResult
                                val targetUrl = hitTest?.extra
                                val isRealLink = hitTest?.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                                    hitTest?.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE

                                // Hanya izinkan navigasi jika user benar-benar mengetuk tag <a> asli dan bukan URL iklan
                                if (isRealLink && !targetUrl.isNullOrBlank() &&
                                    (targetUrl.startsWith("http://", ignoreCase = true) || targetUrl.startsWith("https://", ignoreCase = true))
                                ) {
                                    val isAd = adblockManager.shouldBlockRequest(
                                        url = targetUrl,
                                        sourceUrl = activeUrlRef.get().orEmpty(),
                                        requestType = "main_frame",
                                        method = "GET"
                                    )
                                    if (!isAd) {
                                        view.loadUrl(targetUrl)
                                        return false
                                    }
                                }

                                // Pop-under / overlay click-hijack diblokir tanpa meninggalkan halaman aktif
                                blockedCounter.incrementAndGet()
                                blockedAdsCount = blockedCounter.get()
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

                                // Cegat redirect iklan/tracker pada frame utama sebelum WebView meninggalkan halaman saat ini
                                if (request.isForMainFrame) {
                                    val sourcePage = activeUrlRef.get().orEmpty()
                                    if (adblockManager.shouldBlockRequest(url = url, sourceUrl = sourcePage, requestType = "main_frame", method = request.method ?: "GET")) {
                                        blockedCounter.incrementAndGet()
                                        blockedAdsCount = blockedCounter.get()
                                        return true
                                    }
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                isLoading = true
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    inputUrlText = url
                                    activeUrlRef.set(url)
                                }
                                canGoBack = view?.canGoBack() ?: false
                                canGoForward = view?.canGoForward() ?: false
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    inputUrlText = url
                                    activeUrlRef.set(url)

                                    // Ekstrak poster video atau OpenGraph image untuk thumbnail preview sniffer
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
                                            activePosterRef.set(clean)
                                        }
                                    }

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
                                canGoBack = view?.canGoBack() ?: false
                                canGoForward = view?.canGoForward() ?: false
                            }

                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                if (request != null) {
                                    val reqUrl = request.url?.toString().orEmpty()
                                    if (request.isForMainFrame && reqUrl.isNotBlank()) {
                                        activeUrlRef.set(reqUrl)
                                    }
                                    val headers = request.requestHeaders.orEmpty()
                                    val referer = headers["Referer"] ?: headers["referer"]
                                    val page = when {
                                        request.isForMainFrame -> reqUrl
                                        !referer.isNullOrBlank() -> referer
                                        else -> activeUrlRef.get().orEmpty()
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

                                    // 1. Cek apakah request diblokir oleh Brave Adblock Engine (sub-millisecond)
                                    if (adblockManager.shouldBlockRequest(url = reqUrl, sourceUrl = page, requestType = reqType, method = method)) {
                                        blockedCounter.incrementAndGet()
                                        if (!isBlockedUpdatePending.getAndSet(true)) {
                                            mainHandler.postDelayed({
                                                blockedAdsCount = blockedCounter.get()
                                                isBlockedUpdatePending.set(false)
                                            }, 300)
                                        }
                                        return WebResourceResponse(
                                            "text/plain",
                                            "UTF-8",
                                            ByteArrayInputStream(ByteArray(0)),
                                        )
                                    }

                                    // 2. Teruskan request non-iklan ke Video Sniffer (tanpa memanggil method WebView pada background thread)
                                    val title = activeTitleRef.get().takeIf { it.isNotBlank() }
                                    val ua = headers["User-Agent"]
                                        ?: headers["user-agent"]
                                        ?: userAgentRef.get()
                                    val poster = activePosterRef.get().takeIf { it.isNotBlank() }
                                    sniffer.interceptRequest(request, page, title, ua, poster)

                                    // 3. Gunakan OkHttp DoH untuk menembus sensor ISP (baik main_frame maupun sub-resource CSS, JS, Gambar)
                                    if (method.equals("GET", ignoreCase = true) &&
                                        (reqUrl.startsWith("http://", ignoreCase = true) || reqUrl.startsWith("https://", ignoreCase = true))
                                    ) {
                                        val dohResponse = executeWithOkHttp(reqUrl, request)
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

                        loadUrl(initialUrl)
                        webViewInstance = this
                    }
                },
                update = { /* Jangan re-assign webViewInstance di sini untuk menghindari loop recomposition */ },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    if (showSnifferSheet) {
        SnifferBottomSheet(
            items = detectedMediaList,
            onDismiss = { showSnifferSheet = false },
            onClearAll = {
                detectedMediaList.clear()
                sniffer.clear()
            },
            onDeleteItem = { item ->
                detectedMediaList.remove(item)
                sniffer.removeItem(item)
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
private fun executeWithOkHttp(url: String, request: WebResourceRequest): WebResourceResponse? {
    return try {
        val reqBuilder = Request.Builder()
            .url(url)
            .get()

        request.requestHeaders?.forEach { (key, value) ->
            if (!key.equals("Accept-Encoding", ignoreCase = true) &&
                !key.equals("If-None-Match", ignoreCase = true) &&
                !key.equals("If-Modified-Since", ignoreCase = true)
            ) {
                reqBuilder.header(key, value)
            }
        }

        // Teruskan cookies aktif dari CookieManager jika belum ada
        val hasCookieHeader = request.requestHeaders?.keys?.any { it.equals("Cookie", ignoreCase = true) } == true
        if (!hasCookieHeader) {
            val cookies = CookieManager.getInstance().getCookie(url)
            if (!cookies.isNullOrBlank()) {
                reqBuilder.header("Cookie", cookies)
            }
        }

        val response = NetworkClientProvider.defaultClient.newCall(reqBuilder.build()).execute()
        val code = response.code

        // KRUSIAL: Jangan pernah kembalikan 204, 304, atau 3xx dengan body stream ke WebResourceResponse
        // karena menyebabkan Chromium native crash (SIGABRT)
        if (code == 204 || code == 304 || code in 300..399 || (!response.isSuccessful && code >= 400 && code != 403 && code != 404)) {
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
