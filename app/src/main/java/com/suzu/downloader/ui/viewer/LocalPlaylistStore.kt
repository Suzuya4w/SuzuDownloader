package com.suzu.downloader.ui.viewer

import java.util.concurrent.atomic.AtomicReference

/**
 * Penyimpanan sementara daftar putar lokal antar-Activity untuk menghindari batas ukuran Binder Intent (1 MB).
 */
class LocalPlaylistStore {
    private val pendingRef = AtomicReference<List<MediaSlide>>(emptyList())

    fun setPendingPlaylist(slides: List<MediaSlide>) {
        pendingRef.set(slides)
    }

    fun consumePendingPlaylist(): List<MediaSlide> {
        return pendingRef.getAndSet(emptyList())
    }
}
