package com.suzu.downloader.downloader

import java.io.IOException

/**
 * Exception yang dilempar saat request HTTP ke CDN mengembalikan kode 403 Forbidden
 * atau 410 Gone yang menandakan URL bertanda tangan (signed token) telah kadaluwarsa.
 *
 * Memicu mekanisme fallback Auto-Refresh untuk memperbarui URL dari tautan sumber (sourceUrl)
 * dan melanjutkan unduhan dari byte checkpoint yang ada tanpa mengulang dari 0%.
 */
class ExpiredUrlException(
    val statusCode: Int,
    message: String,
    val expiredUrl: String? = null,
) : IOException(message)
