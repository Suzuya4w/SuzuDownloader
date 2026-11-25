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
import com.suzu.downloader.R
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

        setContent {
            SuzuActivityTheme {
                LoginScreen(
                    platform = platform,
                    initialUrl = loginUrl,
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

        fun createIntent(context: Context, platform: String = "Instagram", loginUrl: String? = null): Intent {
            return Intent(context, LoginActivity::class.java).apply {
                putExtra(EXTRA_PLATFORM, platform)
                putExtra(EXTRA_LOGIN_URL, loginUrl ?: "https://www.instagram.com/")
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
    onLoginSuccess: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var progress by remember { mutableFloatStateOf(0f) }
    var isLoading by remember { mutableStateOf(true) }
    var hasError by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    BackHandler {
        onDismiss()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.login_instagram_title),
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

            // Webview Container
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
                                        ?: context.getString(R.string.login_load_error_short)
                                }
                            }

                            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                handler?.cancel()
                                isLoading = false
                                hasError = true
                                errorMessage = context.getString(R.string.ssl_error_login_blocked)
                            }

                            private fun checkSessionCookies(currentUrl: String?) {
                                val targetUrl = currentUrl ?: "https://www.instagram.com/"
                                val mainCookies = cookieManager.getCookie("https://www.instagram.com/") ?: ""
                                val targetCookies = cookieManager.getCookie(targetUrl) ?: ""
                                val combinedCookies = "$mainCookies; $targetCookies"
                                if (platform.equals("Instagram", ignoreCase = true)) {
                                    if (combinedCookies.contains("sessionid=") && (combinedCookies.contains("ds_user_id=") || combinedCookies.contains("csrftoken="))) {
                                        onLoginSuccess(combinedCookies)
                                    }
                                } else {
                                    if (combinedCookies.isNotBlank()) {
                                        onLoginSuccess(combinedCookies)
                                    }
                                }
                            }
                        }

                        loadUrl(initialUrl)
                    }
                }
            )
        }
    }
}
