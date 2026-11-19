package com.suzu.downloader.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.suzu.downloader.R
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.worker.DownloadWorkManager
import java.util.regex.Pattern

/**
 * Activity tanpa antarmuka visual (The Invisible App) untuk menangani Share Intent OS Android.
 * Mengambil tautan dari Intent.EXTRA_TEXT, memicu DownloadWorker, memunculkan Toast,
 * dan langsung menutup dirinya sendiri (finish) tanpa menginterupsi pengguna.
 */
class ShareHandlerActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        val appLanguage = UserPreferencesRepository.getAppLanguageSync(newBase)
        val context = LocaleHelper.applyLocale(newBase, appLanguage)
        super.attachBaseContext(context)
    }

    companion object {
        private val URL_PATTERN = Pattern.compile(
            "https?://[a-zA-Z0-9_.-]+(?:\\.[a-zA-Z0-9_.-]+)+[^\\s]*",
            Pattern.CASE_INSENSITIVE
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleShareIntent(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            handleShareIntent(intent)
        }
        finish()
    }

    private fun handleShareIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (sharedText.isNotBlank()) {
                val matcher = URL_PATTERN.matcher(sharedText)
                val targetUrl = if (matcher.find()) matcher.group(0) else sharedText

                DownloadWorkManager.enqueue(this, targetUrl)
                Toast.makeText(this, getString(R.string.processing_download), Toast.LENGTH_SHORT).show()
                return
            }
        }

        Toast.makeText(this, getString(R.string.link_not_found), Toast.LENGTH_SHORT).show()
    }
}
