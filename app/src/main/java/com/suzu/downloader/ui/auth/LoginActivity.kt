package com.suzu.downloader.ui.auth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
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
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme

/**
 * Aktivitas login terisolasi dalam proses independen (android:process=":auth").
 * Digunakan untuk mengambil session cookies (misal Instagram) tanpa mengorbankan memori heap proses utama.
 * Ketika login selesai atau dibatalkan, cookies pada WebView dihapus secara asinkron
 * lalu proses :auth langsung diakhiri (Zero Permanent RAM Footprint).
 */
class LoginActivity : ComponentActivity() {

    private var isTerminating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val platform = intent.getStringExtra(EXTRA_PLATFORM) ?: "Instagram"
        val loginUrl = intent.getStringExtra(EXTRA_LOGIN_URL) ?: "https://www.instagram.com/accounts/login/"

        setContent {
            SuzuDownloaderTheme {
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
     * Menghapus semua cookies di WebView Chromium secara asinkron,
     * melakukan flush ke disk, lalu mematikan proses :auth di dalam callback.
     * Mencegah race condition penghapusan cookie SQLite Chromium.
     */
    private fun cleanAndExit() {
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                cookieManager.flush()
                finish()
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        } catch (_: Exception) {
            finish()
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    companion object {
        const val EXTRA_PLATFORM = "extra_platform"
        const val EXTRA_LOGIN_URL = "extra_login_url"
        const val EXTRA_COOKIES = "extra_cookies"

        fun createIntent(context: Context, platform: String = "Instagram", loginUrl: String? = null): Intent {
            return Intent(context, LoginActivity::class.java).apply {
                putExtra(EXTRA_PLATFORM, platform)
                putExtra(EXTRA_LOGIN_URL, loginUrl ?: "https://www.instagram.com/accounts/login/")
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
                            text = "Sesi aman terisolasi",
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

            // Webview Container
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { context ->
                    WebView(context).apply {
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.122 Mobile Safari/537.36"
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
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                checkSessionCookies(url)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                checkSessionCookies(url)
                            }

                            private fun checkSessionCookies(currentUrl: String?) {
                                val targetUrl = currentUrl ?: "https://www.instagram.com/"
                                val cookies = cookieManager.getCookie(targetUrl) ?: ""
                                if (platform.equals("Instagram", ignoreCase = true)) {
                                    if (cookies.contains("sessionid=") && (cookies.contains("ds_user_id=") || cookies.contains("csrftoken="))) {
                                        onLoginSuccess(cookies)
                                    }
                                } else {
                                    if (cookies.isNotBlank()) {
                                        onLoginSuccess(cookies)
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
