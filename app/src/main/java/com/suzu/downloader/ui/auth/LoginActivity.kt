package com.suzu.downloader.ui.auth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.suzu.downloader.R
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.data.network.LocalDohProxyServer
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.ui.theme.SuzuActivityTheme
import com.suzu.downloader.ui.util.LocaleHelper

/**
 * Aktivitas login terisolasi dalam proses independen (android:process=":auth").
 * Digunakan untuk mengambil session cookies (misal Instagram) tanpa mengorbankan memori heap proses utama.
 * Ketika login selesai atau dibatalkan, cookies pada WebView dihapus secara asinkron
 * lalu proses :auth langsung diakhiri (Zero Permanent RAM Footprint).
 */
class LoginActivity : ComponentActivity() {

    private var isTerminating = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapBaseContext(newBase))
    }

    override fun applyOverrideConfiguration(overrideConfiguration: Configuration?) {
        LocaleHelper.applyOverrideLocale(this, overrideConfiguration)
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val platform = intent.getStringExtra(EXTRA_PLATFORM) ?: "Instagram"
        val loginUrl = intent.getStringExtra(EXTRA_LOGIN_URL) ?: "https://www.instagram.com/"
        val overrideThemeMode = intent.getStringExtra(EXTRA_THEME_MODE)?.let { modeName ->
            runCatching { AppThemeMode.valueOf(modeName) }.getOrNull()
        }
        val overrideAppLanguage = intent.getStringExtra(EXTRA_APP_LANGUAGE)?.let { langCode ->
            AppLanguage.fromCode(langCode)
        }
        val networkConfig = NetworkConfig(
            dohMode = DohMode.fromName(intent.getStringExtra(EXTRA_DOH_MODE)),
            customDohUrl = intent.getStringExtra(EXTRA_CUSTOM_DOH_URL).orEmpty(),
            proxyType = AppProxyType.fromName(intent.getStringExtra(EXTRA_PROXY_TYPE)),
            proxyHost = intent.getStringExtra(EXTRA_PROXY_HOST) ?: "127.0.0.1",
            proxyPort = intent.getIntExtra(EXTRA_PROXY_PORT, 9050),
            proxyAuthEnabled = intent.getBooleanExtra(EXTRA_PROXY_AUTH_ENABLED, false),
            proxyUsername = intent.getStringExtra(EXTRA_PROXY_USERNAME).orEmpty(),
            proxyPassword = intent.getStringExtra(EXTRA_PROXY_PASSWORD).orEmpty(),
        )

        setContent {
            SuzuActivityTheme(
                overrideThemeMode = overrideThemeMode,
                overrideAppLanguage = overrideAppLanguage,
            ) {
                LoginScreen(
                    platform = platform,
                    initialUrl = loginUrl,
                    networkConfig = networkConfig,
                    onLoginSuccess = { cookies ->
                        if (!isTerminating) {
                            isTerminating = true
                            val resultIntent = Intent().apply {
                                putExtra(EXTRA_COOKIES, cookies)
                                putExtra(EXTRA_PLATFORM, platform)
                            }
                            setResult(Activity.RESULT_OK, resultIntent)
                            cleanAndExit()
                        }
                    },
                    onDismiss = {
                        if (!isTerminating) {
                            isTerminating = true
                            setResult(Activity.RESULT_CANCELED)
                            cleanAndExit()
                        }
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && isRunningInAuthProcess()) {
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    private fun isRunningInAuthProcess(): Boolean {
        val procName = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            android.app.Application.getProcessName()
        } else {
            val pid = android.os.Process.myPid()
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            am?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }
        return procName?.endsWith(":auth") == true
    }

    /**
     * Menghapus semua cookies di WebView Chromium setelah ekstraksi session,
     * melakukan flush ke disk, lalu menutup aktivitas login.
     */
    private fun cleanAndExit() {
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                cookieManager.flush()
                finish()
            }
        } catch (_: Exception) {
            finish()
        }
    }

    companion object {
        const val EXTRA_PLATFORM = "extra_platform"
        const val EXTRA_LOGIN_URL = "extra_login_url"
        const val EXTRA_COOKIES = "extra_cookies"
        const val EXTRA_THEME_MODE = "extra_theme_mode"
        const val EXTRA_APP_LANGUAGE = "extra_app_language"
        const val EXTRA_DOH_MODE = "extra_doh_mode"
        const val EXTRA_CUSTOM_DOH_URL = "extra_custom_doh_url"
        const val EXTRA_PROXY_TYPE = "extra_proxy_type"
        const val EXTRA_PROXY_HOST = "extra_proxy_host"
        const val EXTRA_PROXY_PORT = "extra_proxy_port"
        const val EXTRA_PROXY_AUTH_ENABLED = "extra_proxy_auth_enabled"
        const val EXTRA_PROXY_USERNAME = "extra_proxy_username"
        const val EXTRA_PROXY_PASSWORD = "extra_proxy_password"

        fun createIntent(
            context: Context,
            platform: String = "Instagram",
            loginUrl: String? = null,
            themeMode: AppThemeMode = UserPreferencesRepository.getThemeModeSync(context),
            appLanguage: AppLanguage = UserPreferencesRepository.getAppLanguageSync(context),
            networkConfig: NetworkConfig = UserPreferencesRepository.getNetworkConfigSync(context),
        ): Intent {
            return Intent(context, LoginActivity::class.java).apply {
                putExtra(EXTRA_PLATFORM, platform)
                putExtra(EXTRA_LOGIN_URL, loginUrl ?: "https://www.instagram.com/")
                putExtra(EXTRA_THEME_MODE, themeMode.name)
                putExtra(EXTRA_APP_LANGUAGE, appLanguage.code)
                putExtra(EXTRA_DOH_MODE, networkConfig.dohMode.name)
                putExtra(EXTRA_CUSTOM_DOH_URL, networkConfig.customDohUrl)
                putExtra(EXTRA_PROXY_TYPE, networkConfig.proxyType.name)
                putExtra(EXTRA_PROXY_HOST, networkConfig.proxyHost)
                putExtra(EXTRA_PROXY_PORT, networkConfig.proxyPort)
                putExtra(EXTRA_PROXY_AUTH_ENABLED, networkConfig.proxyAuthEnabled)
                putExtra(EXTRA_PROXY_USERNAME, networkConfig.proxyUsername)
                putExtra(EXTRA_PROXY_PASSWORD, networkConfig.proxyPassword)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginScreen(
    platform: String,
    initialUrl: String,
    networkConfig: NetworkConfig,
    onLoginSuccess: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var progress by remember { mutableFloatStateOf(0f) }
    var isLoading by remember { mutableStateOf(true) }
    var hasError by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    val supportsAutoCookieDetection = remember(platform) {
        platform.equals("Instagram", ignoreCase = true) ||
            platform.equals("YouTube", ignoreCase = true) ||
            platform.equals("Reddit", ignoreCase = true)
    }

    // Local DoH / Upstream Proxy Tunnel via ProxyController untuk proses :auth
    val needsTunnel = remember(networkConfig) {
        (networkConfig.dohMode != DohMode.SYSTEM ||
            (networkConfig.proxyType != AppProxyType.NONE && networkConfig.proxyHost.isNotBlank())) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
    }
    var isProxyReady by remember { mutableStateOf(!needsTunnel) }
    val localDohProxyServer = remember(needsTunnel, networkConfig) {
        if (needsTunnel) {
            try {
                val server = LocalDohProxyServer(networkConfig)
                val port = server.start()
                val proxyConfig = ProxyConfig.Builder()
                    .addProxyRule("http://127.0.0.1:$port")
                    .build()
                ProxyController.getInstance().setProxyOverride(
                    proxyConfig,
                    { runnable -> mainHandler.post(runnable) },
                    { isProxyReady = true },
                )
                server
            } catch (_: Throwable) {
                isProxyReady = true
                null
            }
        } else {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                try {
                    ProxyController.getInstance().clearProxyOverride(
                        { runnable -> mainHandler.post(runnable) },
                        {},
                    )
                } catch (_: Throwable) {}
            }
            null
        }
    }

    androidx.compose.runtime.DisposableEffect(localDohProxyServer) {
        onDispose {
            if (localDohProxyServer != null && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                try {
                    ProxyController.getInstance().clearProxyOverride({ it.run() }, {})
                } catch (_: Throwable) {}
            }
            localDohProxyServer?.stop()
        }
    }

    BackHandler {
        onDismiss()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.login_platform_title, platform),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = stringResource(R.string.login_isolated_session_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cancel)
                        )
                    }
                },
                actions = {
                    if (!supportsAutoCookieDetection) {
                        TextButton(
                            onClick = {
                                val currentUrl = webViewInstance?.url ?: initialUrl
                                val cookies = CookieManager.getInstance().getCookie(currentUrl).orEmpty()
                                if (cookies.isNotBlank()) {
                                    onLoginSuccess(cookies)
                                }
                            }
                        ) {
                            Text(
                                text = stringResource(R.string.action_save),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    IconButton(onClick = { webViewInstance?.reload() }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.browser_refresh),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 16.dp).size(20.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isLoading) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Info Card Privasi & Keamanan
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.login_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (hasError) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = errorMessage ?: stringResource(R.string.login_load_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { webViewInstance?.reload() }) {
                            Text(stringResource(R.string.action_retry), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Webview Container (tunggu ProxyController siap agar DoH/Proxy aktif sebelum request pertama)
            if (isProxyReady) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    factory = { context ->
                        WebView(context).apply {
                            webViewInstance = this
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            setBackgroundColor(android.graphics.Color.WHITE)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                setSupportMultipleWindows(false)
                                javaScriptCanOpenWindowsAutomatically = false
                                cacheMode = WebSettings.LOAD_DEFAULT
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                // Gunakan UA bawaan sistem, cukup hapus penanda '; wv' agar tidak dianggap WebView lawas / embedded browser
                                userAgentString = userAgentString.replace("; wv", "")
                            }

                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress / 100f
                                    isLoading = newProgress < 100
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val url = request?.url?.toString() ?: return false
                                    if (url.startsWith("intent://") || url.startsWith("instagram://") || url.startsWith("market://")) {
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    isLoading = true
                                    hasError = false
                                    errorMessage = null
                                    checkSessionCookies(url)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    isLoading = false
                                    checkSessionCookies(url)
                                }

                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                    super.onReceivedError(view, request, error)
                                    if (request?.isForMainFrame == true) {
                                        isLoading = false
                                        hasError = true
                                        errorMessage = error?.description?.toString()
                                            ?: LocaleHelper.getLocalizedContext(context).getString(R.string.login_load_error_short)
                                    }
                                }

                                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                    handler?.cancel()
                                    isLoading = false
                                    hasError = true
                                    errorMessage = LocaleHelper.getLocalizedContext(context).getString(R.string.ssl_error_login_blocked)
                                }

                                private fun checkSessionCookies(currentUrl: String?) {
                                    val targetUrl = currentUrl ?: initialUrl
                                    val targetCookies = cookieManager.getCookie(targetUrl) ?: ""
                                    when {
                                        platform.equals("Instagram", ignoreCase = true) -> {
                                            val mainCookies = cookieManager.getCookie("https://www.instagram.com/") ?: ""
                                            val combined = "$mainCookies; $targetCookies"
                                            if (combined.contains("sessionid=") && (combined.contains("ds_user_id=") || combined.contains("csrftoken="))) {
                                                onLoginSuccess(combined)
                                            }
                                        }
                                        platform.equals("YouTube", ignoreCase = true) -> {
                                            val ytCookies = cookieManager.getCookie("https://www.youtube.com/") ?: ""
                                            val combined = "$ytCookies; $targetCookies"
                                            val hasAuthCookie = combined.contains("SAPISID=") ||
                                                combined.contains("__Secure-3PAPISID=") ||
                                                (combined.contains("SID=") && combined.contains("SSID="))
                                            if (hasAuthCookie && targetUrl.contains("youtube.com", ignoreCase = true)) {
                                                onLoginSuccess(ytCookies.ifBlank { combined })
                                            }
                                        }
                                        platform.equals("Reddit", ignoreCase = true) -> {
                                            val redditCookies = cookieManager.getCookie("https://www.reddit.com/") ?: ""
                                            val combined = "$redditCookies; $targetCookies"
                                            if (combined.contains("reddit_session=") || combined.contains("token_v2=")) {
                                                onLoginSuccess(redditCookies.ifBlank { combined })
                                            }
                                        }
                                        else -> {
                                            // Jangan auto-sukses pada platform tanpa pola cookie sesi terverifikasi
                                            // karena cookie tamu/CSRF sering langsung terpasang sebelum user login.
                                        }
                                    }
                                }
                            }

                            loadUrl(initialUrl)
                        }
                    }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.surface)
                )
            }
        }
    }
}
