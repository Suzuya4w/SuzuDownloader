package com.suzu.downloader.ui.browser

import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.suzu.downloader.sniffer.SniffedMediaItem
import java.util.UUID

/**
 * Model state mandiri untuk setiap tab peramban (In-App Browser).
 * Mengisolasi riwayat navigasi, media sniffer, hitungan pemblokir iklan (Brave Shields),
 * dan snapshot state/preview untuk sistem Hybrid Hibernation.
 */
class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    initialUrl: String,
    initialTitle: String = "",
    val openerTabId: String? = null,
    val openerUrl: String? = null,
    isAutoOpenedPopup: Boolean = false,
    val openedAtMs: Long = System.currentTimeMillis(),
) {
    @Volatile
    var isAutoOpenedPopup: Boolean = isAutoOpenedPopup
    var url by mutableStateOf(initialUrl)
    var title by mutableStateOf(initialTitle.ifBlank { "Tab Baru" })
    var previewBitmap by mutableStateOf<Bitmap?>(null)
    var lastThumbnailUrl by mutableStateOf("")
    var savedState by mutableStateOf<Bundle?>(null)

    val detectedMediaList: SnapshotStateList<SniffedMediaItem> = mutableStateListOf()
    var blockedAdsCount by mutableIntStateOf(0)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var isLoading by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)

    // Thread-safe holders untuk dibaca dari Chromium background thread (shouldInterceptRequest)
    val activeUrlRef = java.util.concurrent.atomic.AtomicReference(initialUrl)
    val activeTitleRef = java.util.concurrent.atomic.AtomicReference(initialTitle)
    val activePosterRef = java.util.concurrent.atomic.AtomicReference("")
    val pendingBlockedAds = java.util.concurrent.atomic.AtomicInteger(0)
    val blockedAdsFlushScheduled = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Nama domain untuk ditampilkan pada ringkasan tab.
     */
    val displayHost: String
        get() = try {
            val host = java.net.URI(url).host
            host?.removePrefix("www.") ?: url
        } catch (_: Exception) {
            url
        }
}
