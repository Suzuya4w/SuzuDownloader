package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.SupportedPlatform

/**
 * Factory untuk menyediakan instance MediaScraper yang tepat berdasarkan platform terdeteksi.
 */
object ScraperFactory {

    private val instagramScraper by lazy { InstagramScraper() }
    private val facebookScraper by lazy { FacebookScraper() }
    private val tikTokScraper by lazy { TikTokScraper() }
    private val xScraper by lazy { XScraper() }
    private val youTubeScraper by lazy { YouTubeScraper() }
    private val redditScraper by lazy { RedditScraper() }
    private val pinterestScraper by lazy { PinterestScraper() }
    private val threadsScraper by lazy { ThreadsScraper() }
    private val blueskyScraper by lazy { BlueskyScraper() }
    private val soundCloudScraper by lazy { SoundCloudScraper() }
    private val bandcampScraper by lazy { BandcampScraper() }
    private val twitchScraper by lazy { TwitchScraper() }
    private val dailymotionScraper by lazy { DailymotionScraper() }
    private val vimeoScraper by lazy { VimeoScraper() }
    private val directLinkScraper by lazy { DirectLinkScraper() }

    fun getScraper(platform: SupportedPlatform): MediaScraper = when (platform) {
        SupportedPlatform.INSTAGRAM -> instagramScraper
        SupportedPlatform.FACEBOOK -> facebookScraper
        SupportedPlatform.TIKTOK -> tikTokScraper
        SupportedPlatform.X -> xScraper
        SupportedPlatform.YOUTUBE -> youTubeScraper
        SupportedPlatform.REDDIT -> redditScraper
        SupportedPlatform.PINTEREST -> pinterestScraper
        SupportedPlatform.THREADS -> threadsScraper
        SupportedPlatform.BLUESKY -> blueskyScraper
        SupportedPlatform.SOUNDCLOUD -> soundCloudScraper
        SupportedPlatform.BANDCAMP -> bandcampScraper
        SupportedPlatform.TWITCH -> twitchScraper
        SupportedPlatform.DAILYMOTION -> dailymotionScraper
        SupportedPlatform.VIMEO -> vimeoScraper
        SupportedPlatform.DIRECT_LINK, SupportedPlatform.UNKNOWN -> directLinkScraper
    }

    fun getScraperForUrl(url: String): MediaScraper {
        val platform = PlatformDetector.detectPlatform(url)
        return getScraper(platform)
    }
}
