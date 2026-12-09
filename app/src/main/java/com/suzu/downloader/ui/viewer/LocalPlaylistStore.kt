package com.suzu.downloader.ui.viewer

import com.suzu.downloader.sniffer.SniffedMediaItem
import java.util.concurrent.atomic.AtomicReference

/**
 * Penyimpanan sementara daftar putar lokal maupun streaming antar-Activity
 * untuk menghindari batas ukuran Binder Intent (1 MB) tanpa mengubah Watch Queue persisten.
 */
class LocalPlaylistStore {
    private val pendingRef = AtomicReference<List<MediaSlide>>(emptyList())
    private val pendingStreamRef = AtomicReference<List<SniffedMediaItem>>(emptyList())

    fun setPendingPlaylist(slides: List<MediaSlide>) {
        pendingRef.set(slides)
    }

    fun consumePendingPlaylist(): List<MediaSlide> {
        return pendingRef.getAndSet(emptyList())
    }

    fun setPendingStreamPlaylist(items: List<SniffedMediaItem>) {
        pendingStreamRef.set(items)
    }

    fun consumePendingStreamPlaylist(): List<SniffedMediaItem> {
        return pendingStreamRef.getAndSet(emptyList())
    }
}
