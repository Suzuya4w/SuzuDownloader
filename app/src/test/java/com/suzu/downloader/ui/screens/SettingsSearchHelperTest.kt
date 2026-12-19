package com.suzu.downloader.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchHelperTest {

    @Test
    fun `blank query always matches`() {
        assertTrue(SettingsSearchMatcher.matches("", "Theme", "Dark mode"))
        assertTrue(SettingsSearchMatcher.matches("   ", "Proxy"))
    }

    @Test
    fun `case insensitive and multi token AND matching`() {
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "pc relay",
                "Media Player",
                "RAR Buffering Mode",
                SettingsSearchKeywords.RAR_BUFFERING_MODE,
            )
        )
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "RAR/PC",
                "Media Player",
                "RAR Buffering Mode",
                SettingsSearchKeywords.RAR_BUFFERING_MODE,
            )
        )
        assertFalse(
            SettingsSearchMatcher.matches(
                query = "pc proxy",
                "Media Player",
                "RAR Buffering Mode",
                SettingsSearchKeywords.RAR_BUFFERING_MODE,
            )
        )
    }

    @Test
    fun `punctuation tolerant matching handles wifi kofi and adblock`() {
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "wi-fi",
                "Network",
                "Download on Wi-Fi only",
                SettingsSearchKeywords.WIFI_ONLY,
            )
        )
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "wifi",
                "Network",
                "Download on Wi-Fi only",
            )
        )
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "kofi",
                "About",
                "Support Development",
                SettingsSearchKeywords.SUPPORT_DEV,
            )
        )
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "ko-fi",
                "About",
                "Support Development",
                SettingsSearchKeywords.SUPPORT_DEV,
            )
        )
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "ad-block",
                "Network",
                "Adblock Filters",
                SettingsSearchKeywords.ADBLOCK_FILTERS,
            )
        )
    }

    @Test
    fun `bilingual Indonesian and English keywords match expected settings`() {
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "donasi saweria",
                "About",
                "Support Development",
                SettingsSearchKeywords.SUPPORT_DEV,
            )
        )
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "hemat baterai",
                "Background Service",
                "Battery Optimization",
                SettingsSearchKeywords.BATTERY_OPTIMIZATION,
            )
        )
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "twitter cookie",
                "Accounts",
                "X",
                SettingsSearchKeywords.accountKeywords("x"),
            )
        )
        assertTrue(
            SettingsSearchMatcher.matches(
                query = "cadangkan riwayat",
                "Data Management",
                "Backup History",
                SettingsSearchKeywords.BACKUP_HISTORY,
            )
        )
    }

    @Test
    fun `punctuation only query does not falsely match everything`() {
        assertFalse(SettingsSearchMatcher.matches("???", "Theme", "Dark mode"))
        assertFalse(SettingsSearchMatcher.matches("---", "Proxy", "SOCKS5"))
    }

    @Test
    fun `every quick search suggestion matches at least one keyword group`() {
        val allKeywordGroups = listOf(
            SettingsSearchKeywords.THEME,
            SettingsSearchKeywords.LANGUAGE,
            SettingsSearchKeywords.STANDBY_NOTIFICATION,
            SettingsSearchKeywords.AUTO_DETECT_CLIPBOARD,
            SettingsSearchKeywords.BATTERY_OPTIMIZATION,
            SettingsSearchKeywords.WIFI_ONLY,
            SettingsSearchKeywords.MAX_CONCURRENT,
            SettingsSearchKeywords.DOWNLOAD_THREADS,
            SettingsSearchKeywords.DOH,
            SettingsSearchKeywords.SEARCH_ENGINE,
            SettingsSearchKeywords.PROXY,
            SettingsSearchKeywords.SPEED_LIMIT,
            SettingsSearchKeywords.YOUTUBE_FALLBACK,
            SettingsSearchKeywords.DUAL_NETWORK,
            SettingsSearchKeywords.ADBLOCK_FILTERS,
            SettingsSearchKeywords.CUSTOM_STORAGE,
            SettingsSearchKeywords.ALL_FILES_ACCESS,
            SettingsSearchKeywords.GROUP_BY_PLATFORM,
            SettingsSearchKeywords.FILE_NAMING,
            SettingsSearchKeywords.LIVE_PHOTO_MODE,
            SettingsSearchKeywords.STORAGE_LOCATION,
            SettingsSearchKeywords.PLAYER_SKIP_DURATION,
            SettingsSearchKeywords.STREAM_DATA_SAVER,
            SettingsSearchKeywords.RAR_BUFFERING_MODE,
            SettingsSearchKeywords.RAR_INSTANT_START,
            SettingsSearchKeywords.RAR_STREAM_STRATEGY,
            SettingsSearchKeywords.MUSIC_DYNAMIC_ISLAND,
            SettingsSearchKeywords.MUSIC_VISUAL_PERF,
            SettingsSearchKeywords.MUSIC_SPECTRUM_SYNC,
            SettingsSearchKeywords.VIDEO_RESUME_MODE,
            SettingsSearchKeywords.CHAPTER_MARKERS,
            SettingsSearchKeywords.SPONSORBLOCK,
            SettingsSearchKeywords.ACCOUNTS_BASE,
            SettingsSearchKeywords.CLEAR_CACHE,
            SettingsSearchKeywords.RESTORE_DOWNLOADS,
            SettingsSearchKeywords.BACKUP_HISTORY,
            SettingsSearchKeywords.RESTORE_HISTORY,
            SettingsSearchKeywords.CLEAR_HISTORY,
            SettingsSearchKeywords.APP_VERSION,
            SettingsSearchKeywords.ABOUT_APP,
            SettingsSearchKeywords.SUPPORT_DEV,
        )

        for (suggestion in SettingsSearchMatcher.QUICK_SEARCH_SUGGESTIONS) {
            val matched = allKeywordGroups.any { keywords ->
                SettingsSearchMatcher.matches(suggestion, keywords)
            }
            assertTrue("Quick suggestion '$suggestion' must match at least one setting", matched)
        }
    }
}
