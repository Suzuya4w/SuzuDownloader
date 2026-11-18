package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.MediaItem

/**
 * Kontrak strategi scraper untuk mengekstraksi raw media URL dari tautan platform.
 */
interface MediaScraper {
    suspend fun extract(url: String): Result<MediaItem>
}
