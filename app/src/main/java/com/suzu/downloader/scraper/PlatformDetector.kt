package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.SupportedPlatform
import java.util.regex.Pattern

/**
 * URL Router untuk mendeteksi jenis platform media (Instagram, TikTok, X, atau Direct Link)
 * berdasarkan pola Regex domain dan struktur URL.
 */
object PlatformDetector {

    private val INSTAGRAM_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:instagram\\.com|instagr\\.am)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val FACEBOOK_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:facebook\\.com|fb\\.watch|fb\\.com)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val TIKTOK_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:tiktok\\.com|douyin\\.com)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val X_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:twitter\\.com|x\\.com)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val YOUTUBE_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:youtube\\.com|youtu\\.be)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val REDDIT_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:reddit\\.com|redd\\.it)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val PINTEREST_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:pinterest\\.[a-zA-Z.]+|pin\\.it)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val THREADS_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:threads\\.net|threads\\.com)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val BLUESKY_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:bsky\\.app|bsky\\.social)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val SOUNDCLOUD_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:soundcloud\\.com|snd\\.sc)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val BANDCAMP_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?bandcamp\\.com/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val TWITCH_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:twitch\\.tv|clips\\.twitch\\.tv)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val DAILYMOTION_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:dailymotion\\.com|dai\\.ly)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val VIMEO_PATTERN = Pattern.compile(
        "^https?://(?:[a-zA-Z0-9_.-]+\\.)?(?:vimeo\\.com|player\\.vimeo\\.com)/.*$",
        Pattern.CASE_INSENSITIVE
    )

    private val GENERIC_HTTP_URL = Pattern.compile(
        "^https?://[a-zA-Z0-9_.-]+(?:\\.[a-zA-Z0-9_.-]+)+.*$",
        Pattern.CASE_INSENSITIVE
    )

    /**
     * Mendeteksi platform dari URL input.
     * Mengembalikan SupportedPlatform yang sesuai, atau UNKNOWN jika bukan URL HTTP valid.
     */
    fun detectPlatform(url: String): SupportedPlatform {
        val trimmed = url.trim()
        if (trimmed.isBlank() || !GENERIC_HTTP_URL.matcher(trimmed).matches()) {
            return SupportedPlatform.UNKNOWN
        }

        return when {
            INSTAGRAM_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.INSTAGRAM
            FACEBOOK_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.FACEBOOK
            TIKTOK_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.TIKTOK
            X_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.X
            YOUTUBE_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.YOUTUBE
            REDDIT_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.REDDIT
            PINTEREST_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.PINTEREST
            THREADS_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.THREADS
            BLUESKY_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.BLUESKY
            SOUNDCLOUD_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.SOUNDCLOUD
            BANDCAMP_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.BANDCAMP
            TWITCH_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.TWITCH
            DAILYMOTION_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.DAILYMOTION
            VIMEO_PATTERN.matcher(trimmed).matches() -> SupportedPlatform.VIMEO
            else -> SupportedPlatform.DIRECT_LINK
        }
    }

    /**
     * Memeriksa apakah URL merupakan tautan platform media sosial / video / audio (IG, FB, TikTok, X, YouTube, Reddit, Pinterest, Threads, Bluesky, SoundCloud, Bandcamp, Twitch, Dailymotion, Vimeo).
     */
    fun isSocialMedia(url: String): Boolean {
        val platform = detectPlatform(url)
        return platform == SupportedPlatform.INSTAGRAM ||
               platform == SupportedPlatform.FACEBOOK ||
               platform == SupportedPlatform.TIKTOK ||
               platform == SupportedPlatform.X ||
               platform == SupportedPlatform.YOUTUBE ||
               platform == SupportedPlatform.REDDIT ||
               platform == SupportedPlatform.PINTEREST ||
               platform == SupportedPlatform.THREADS ||
               platform == SupportedPlatform.BLUESKY ||
               platform == SupportedPlatform.SOUNDCLOUD ||
               platform == SupportedPlatform.BANDCAMP ||
               platform == SupportedPlatform.TWITCH ||
               platform == SupportedPlatform.DAILYMOTION ||
               platform == SupportedPlatform.VIMEO
    }

    /**
     * Mendeteksi apakah URL mengarah ke siaran langsung (Live Stream)
     * seperti YouTube Live (/live), TikTok Live, Instagram Live, dsb.
     */
    fun isLiveStreamUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.isBlank()) return false
        return lower.contains("/live") ||
               lower.contains("youtube.com/live/") ||
               (lower.contains("tiktok.com/") && lower.contains("/live")) ||
               (lower.contains("instagram.com/") && lower.contains("/live")) ||
               (lower.contains("twitch.tv/") && !lower.contains("/videos/") && !lower.contains("/clip/"))
    }

    /**
     * Menentukan apakah suatu URL direct/raw berasal dari CDN media sosial / streaming
     * yang wajib dibatasi 1–2 thread guna mematuhi Thread Budget & Anti-Rate-Limit Policy (Section 8.3 & 12).
     */
    fun isSocialCdn(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("cdninstagram.com") ||
               lower.contains("fbcdn.net") ||
               lower.contains("threads.net") ||
               lower.contains("tiktokcdn.com") ||
               lower.contains("byteoversea.com") ||
               lower.contains("ibytedtos.com") ||
               lower.contains("twimg.com") ||
               lower.contains("video.twimg.com") ||
               lower.contains("googlevideo.com") ||
               lower.contains("ytimg.com") ||
               lower.contains("redd.it") ||
               lower.contains("redditmedia.com") ||
               lower.contains("pinimg.com") ||
               lower.contains("bsky.network") ||
               lower.contains("video.bsky.app") ||
               lower.contains("sndcdn.com") ||
               lower.contains("bcbits.com") ||
               lower.contains("ttvnw.net") ||
               lower.contains("jtvnw.net") ||
               lower.contains("twitchcdn.net") ||
               lower.contains("dmcdn.net") ||
               lower.contains("dailymotion.com") ||
               lower.contains("vimeocdn.com") ||
               lower.contains("akamaized.net")
    }
}
