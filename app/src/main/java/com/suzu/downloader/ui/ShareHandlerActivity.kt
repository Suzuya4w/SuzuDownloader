package com.suzu.downloader.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.suzu.downloader.R
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.util.UrlExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Activity tanpa antarmuka visual (The Invisible App) untuk menangani Share Intent OS Android.
 * Mengambil tautan (tunggal maupun banyak link) dari Intent.EXTRA_TEXT,
 * memicu antrean QueueOrchestrator, memunculkan Toast, dan langsung menutup dirinya sendiri (finish).
 */
class ShareHandlerActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        val appLanguage = UserPreferencesRepository.getAppLanguageSync(newBase)
        val context = LocaleHelper.applyLocale(newBase, appLanguage)
        super.attachBaseContext(context)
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
                val urls = UrlExtractor.extractUrls(sharedText)
                if (urls.isNotEmpty()) {
                    val appContext = applicationContext
                    CoroutineScope(Dispatchers.IO).launch {
                        QueueOrchestrator.enqueueBatch(appContext, urls)
                    }

                    val msg = if (urls.size > 1) {
                        getString(R.string.batch_download_enqueued, urls.size)
                    } else {
                        getString(R.string.processing_download)
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    return
                }
            }
        }

        Toast.makeText(this, getString(R.string.link_not_found), Toast.LENGTH_SHORT).show()
    }
}
