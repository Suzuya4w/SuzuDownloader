package com.suzu.downloader.ui

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.suzu.downloader.R
import com.suzu.downloader.orchestrator.QueueOrchestrator
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.util.UrlExtractor
import kotlinx.coroutines.launch

/**
 * Invisible translucent activity yang dipicu oleh Quick Settings Tile ("Tempel Link Unduhan").
 * Berfungsi untuk menangkap window focus (wajib di Android 10+ untuk akses clipboard),
 * membaca tautan media secara instan, memasukkannya ke antrean, lalu otomatis tertutup.
 */
class QuickTileHandlerActivity : ComponentActivity() {

    private var hasHandled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !hasHandled) {
            hasHandled = true
            handleClipboardDownload()
        }
    }

    private fun handleClipboardDownload() {
        val locContext = LocaleHelper.getLocalizedContext(this)
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (clipboard == null || !clipboard.hasPrimaryClip()) {
                Toast.makeText(this, locContext.getString(R.string.tile_no_link_found), Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            val clipData = clipboard.primaryClip
            if (clipData == null || clipData.itemCount == 0) {
                Toast.makeText(this, locContext.getString(R.string.tile_no_link_found), Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            val text = clipData.getItemAt(0).coerceToText(this)?.toString()?.trim()
            if (text.isNullOrBlank()) {
                Toast.makeText(this, locContext.getString(R.string.tile_no_link_found), Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            val extractedUrls = UrlExtractor.extractUrls(text)
            if (extractedUrls.isEmpty()) {
                Toast.makeText(this, locContext.getString(R.string.tile_no_link_found), Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            lifecycleScope.launch {
                QueueOrchestrator.enqueueBatch(
                    context = applicationContext,
                    urls = extractedUrls,
                )
                Toast.makeText(
                    this@QuickTileHandlerActivity,
                    locContext.getString(R.string.tile_downloading_batch, extractedUrls.size),
                    Toast.LENGTH_SHORT,
                ).show()
                finish()
            }
        } catch (_: Exception) {
            Toast.makeText(this, locContext.getString(R.string.tile_no_link_found), Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
