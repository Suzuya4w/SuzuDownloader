package com.suzu.downloader.data.backup

import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.SponsorCategory
import com.suzu.downloader.data.preferences.BrowserSearchEngine
import com.suzu.downloader.data.preferences.LivePhotoDownloadMode
import com.suzu.downloader.data.preferences.MusicPlayerStyle
import com.suzu.downloader.data.preferences.MusicVisualPerformanceMode
import com.suzu.downloader.data.preferences.PcCastPlayerPreference
import com.suzu.downloader.data.preferences.RarBufferingMode
import com.suzu.downloader.data.preferences.RarStreamStrategy
import com.suzu.downloader.data.preferences.SubtitleBottomMarginPreset
import com.suzu.downloader.data.preferences.SubtitleColorPreset
import com.suzu.downloader.data.preferences.SubtitleSizePreset
import com.suzu.downloader.data.preferences.SubtitleStylePreset
import com.suzu.downloader.data.preferences.VideoResumeMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsBackupHelperTest {

    @Test
    fun `round trip serializes and restores all non sensitive settings accurately`() {
        val original = AppSettingsSnapshot(
            themeMode = AppThemeMode.DARK,
            appLanguage = AppLanguage.INDONESIAN,
            standbyNotificationEnabled = false,
            autoDetectClipboardEnabled = false,
            downloadOnlyWifi = true,
            maxConcurrentDownloads = 4,
            downloadThreads = 8,
            groupByPlatform = true,
            fileNameTemplate = "{platform}_{title}",
            experimentalDualNetwork = true,
            livePhotoDownloadMode = LivePhotoDownloadMode.VIDEO_WITH_MUSIC,
            motionPhotoLoopEnabled = false,
            browserSearchEngine = BrowserSearchEngine.BRAVE,
            dohMode = DohMode.QUAD9,
            customDohUrl = "https://dns.example.com/dns-query",
            proxyType = AppProxyType.SOCKS5,
            proxyHost = "127.0.0.1",
            proxyPort = 9050,
            speedLimitBytesPerSec = 2_048_000L,
            customCobaltUrl = "https://cobalt.example.com",
            customInvidiousUrl = "https://invidious.example.com",
            playerSkipDurationMs = 15_000L,
            streamDataSaverEnabled = true,
            videoResumeMode = VideoResumeMode.AUTO_RESUME,
            chapterMarkersEnabled = false,
            sponsorBlockEnabled = true,
            sponsorBlockAutoSkip = false,
            sponsorBlockCategories = setOf(SponsorCategory.SPONSOR, SponsorCategory.INTRO),
            musicDynamicIslandEnabled = false,
            musicVisualPerformanceMode = MusicVisualPerformanceMode.LOW_END,
            musicPlayerStyle = MusicPlayerStyle.DISC_CASE,
            musicAnimatedBorder = false,
            musicSpectrumEnabled = false,
            spectrumLatencyOffsetMs = 45L,
            subtitleStylePreset = SubtitleStylePreset.BLACK_BOX,
            subtitleSizePreset = SubtitleSizePreset.LARGE,
            subtitleColorPreset = SubtitleColorPreset.YELLOW,
            subtitleBottomMarginPreset = SubtitleBottomMarginPreset.HIGH,
            subtitleOverrideEmbeddedStyles = true,
            rarBufferingMode = RarBufferingMode.PC_RELAY,
            rarRelayManualHost = "192.168.1.50:9899",
            rarInstantStartMkv = false,
            rarStreamStrategy = RarStreamStrategy.PC_FAST_PULL,
            pcCastPlayerPreference = PcCastPlayerPreference.MPV,
            snifferGroupMode = "DOMAIN",
        )

        val json = AppSettingsBackupHelper.toJson(original)

        // Ensure sensitive fields are never present in exported JSON
        assertFalse(json.has("proxyPassword"))
        assertFalse(json.has("proxyUsername"))
        assertFalse(json.has("customCobaltApiKey"))
        assertFalse(json.has("rarRelayPin"))
        assertFalse(json.has("customDownloadFolderUri"))

        val restored = AppSettingsBackupHelper.fromJson(JSONObject(json.toString()))
        assertEquals(original, restored)
    }

    @Test
    fun `fromJson safely clamps out of range numbers and unknown enums to defaults`() {
        val malformed = JSONObject().apply {
            put("themeMode", "NEON_FUTURE")
            put("appLanguage", "zz")
            put("maxConcurrentDownloads", 99)
            put("downloadThreads", 7)
            put("proxyPort", 99999)
            put("playerSkipDurationMs", 500L)
            put("spectrumLatencyOffsetMs", 9999L)
            put("fileNameTemplate", "   ")
        }

        val parsed = AppSettingsBackupHelper.fromJson(malformed)
        assertEquals(AppThemeMode.SYSTEM, parsed.themeMode)
        assertEquals(AppLanguage.SYSTEM, parsed.appLanguage)
        assertEquals(5, parsed.maxConcurrentDownloads)
        assertEquals(4, parsed.downloadThreads)
        assertEquals(65535, parsed.proxyPort)
        assertEquals(5_000L, parsed.playerSkipDurationMs)
        assertEquals(200L, parsed.spectrumLatencyOffsetMs)
        assertTrue(parsed.fileNameTemplate.isNotBlank())
    }

    @Test
    fun `unified full backup v3 envelope embeds appSettings and round trips cleanly`() {
        val settings = AppSettingsSnapshot(
            themeMode = AppThemeMode.DARK,
            dohMode = DohMode.CLOUDFLARE,
            rarBufferingMode = RarBufferingMode.PC_RELAY,
        )
        val entities = listOf(
            DownloadHistoryEntity(
                id = 1L,
                fileName = "demo.mp4",
                platform = "YouTube",
                mediaUri = "content://media/1",
                isVideo = true,
                timestamp = 1700000000000L,
            )
        )
        val extras = HistoryBackupManager.FullBackupExtras(
            appSettings = AppSettingsBackupHelper.toJson(settings),
        )
        val envelope = HistoryBackupManager.buildFullBackupEnvelope(entities, extras, exportedAt = 99999L)
        assertEquals(3, envelope.getInt("version"))

        val (parsedHistory, parsedExtras) = HistoryBackupManager.parseBackupEnvelope(envelope.toString())
        assertEquals(1, parsedHistory.length())
        assertNotNull(parsedExtras.appSettings)
        val parsedSettings = AppSettingsBackupHelper.fromJson(parsedExtras.appSettings!!)
        assertEquals(AppThemeMode.DARK, parsedSettings.themeMode)
        assertEquals(DohMode.CLOUDFLARE, parsedSettings.dohMode)
        assertEquals(RarBufferingMode.PC_RELAY, parsedSettings.rarBufferingMode)
    }
}
