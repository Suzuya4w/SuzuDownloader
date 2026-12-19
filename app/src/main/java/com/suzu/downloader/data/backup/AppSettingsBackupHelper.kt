package com.suzu.downloader.data.backup

import android.content.Context
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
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
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.preferences.VideoResumeMode
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * Snapshot seluruh pengaturan non-sensitif aplikasi untuk Unified 1-Click Backup & Restore.
 *
 * Kredensial sensitif (password proxy, Cobalt API key, pairing PIN PC Relay, cookies login)
 * serta URI folder SAF spesifik-perangkat TIDAK pernah disertakan dalam berkas backup plaintext.
 */
data class AppSettingsSnapshot(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val standbyNotificationEnabled: Boolean = true,
    val autoDetectClipboardEnabled: Boolean = true,
    val downloadOnlyWifi: Boolean = false,
    val maxConcurrentDownloads: Int = UserPreferencesRepository.DEFAULT_MAX_CONCURRENT_DOWNLOADS,
    val downloadThreads: Int = 4,
    val groupByPlatform: Boolean = false,
    val fileNameTemplate: String = com.suzu.downloader.util.FileNameFormatter.DEFAULT_TEMPLATE,
    val experimentalDualNetwork: Boolean = false,
    val livePhotoDownloadMode: LivePhotoDownloadMode = LivePhotoDownloadMode.MOTION_PHOTO,
    val motionPhotoLoopEnabled: Boolean = true,
    val browserSearchEngine: BrowserSearchEngine = BrowserSearchEngine.DUCKDUCKGO,
    // Network (non-sensitive only)
    val dohMode: DohMode = DohMode.SYSTEM,
    val customDohUrl: String = "",
    val proxyType: AppProxyType = AppProxyType.NONE,
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val speedLimitBytesPerSec: Long = 0L,
    val customCobaltUrl: String = "",
    val customInvidiousUrl: String = "",
    // Player & Media
    val playerSkipDurationMs: Long = UserPreferencesRepository.DEFAULT_PLAYER_SKIP_DURATION_MS,
    val streamDataSaverEnabled: Boolean = false,
    val videoResumeMode: VideoResumeMode = VideoResumeMode.ASK_PILL,
    val chapterMarkersEnabled: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    val sponsorBlockAutoSkip: Boolean = true,
    val sponsorBlockCategories: Set<SponsorCategory> = SponsorCategory.DEFAULT_ENABLED,
    val musicDynamicIslandEnabled: Boolean = true,
    val musicVisualPerformanceMode: MusicVisualPerformanceMode = MusicVisualPerformanceMode.AUTO,
    val musicPlayerStyle: MusicPlayerStyle = MusicPlayerStyle.SPOTLIGHT,
    val musicAnimatedBorder: Boolean = true,
    val musicSpectrumEnabled: Boolean = true,
    val spectrumLatencyOffsetMs: Long = UserPreferencesRepository.DEFAULT_SPECTRUM_LATENCY_OFFSET_MS,
    val subtitleStylePreset: SubtitleStylePreset = SubtitleStylePreset.OUTLINE,
    val subtitleSizePreset: SubtitleSizePreset = SubtitleSizePreset.MEDIUM,
    val subtitleColorPreset: SubtitleColorPreset = SubtitleColorPreset.WHITE,
    val subtitleBottomMarginPreset: SubtitleBottomMarginPreset = SubtitleBottomMarginPreset.NORMAL,
    val subtitleOverrideEmbeddedStyles: Boolean = false,
    // RAR / PC Companion (non-sensitive only)
    val rarBufferingMode: RarBufferingMode = RarBufferingMode.AUTO,
    val rarRelayManualHost: String = "",
    val rarInstantStartMkv: Boolean = true,
    val rarStreamStrategy: RarStreamStrategy = RarStreamStrategy.STREAMING,
    val pcCastPlayerPreference: PcCastPlayerPreference = PcCastPlayerPreference.AUTO,
    val snifferGroupMode: String = "SERIES",
)

object AppSettingsBackupHelper {

    private inline fun <reified T : Enum<T>> parseEnumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return enumValues<T>().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: default
    }

    fun toJson(snapshot: AppSettingsSnapshot): JSONObject {
        return JSONObject().apply {
            put("themeMode", snapshot.themeMode.name)
            put("appLanguage", snapshot.appLanguage.code)
            put("standbyNotificationEnabled", snapshot.standbyNotificationEnabled)
            put("autoDetectClipboardEnabled", snapshot.autoDetectClipboardEnabled)
            put("downloadOnlyWifi", snapshot.downloadOnlyWifi)
            put("maxConcurrentDownloads", snapshot.maxConcurrentDownloads)
            put("downloadThreads", snapshot.downloadThreads)
            put("groupByPlatform", snapshot.groupByPlatform)
            put("fileNameTemplate", snapshot.fileNameTemplate)
            put("experimentalDualNetwork", snapshot.experimentalDualNetwork)
            put("livePhotoDownloadMode", snapshot.livePhotoDownloadMode.name)
            put("motionPhotoLoopEnabled", snapshot.motionPhotoLoopEnabled)
            put("browserSearchEngine", snapshot.browserSearchEngine.name)

            // Network (strictly excluding proxyUsername, proxyPassword, customCobaltApiKey)
            put("dohMode", snapshot.dohMode.name)
            put("customDohUrl", snapshot.customDohUrl)
            put("proxyType", snapshot.proxyType.name)
            put("proxyHost", snapshot.proxyHost)
            put("proxyPort", snapshot.proxyPort)
            put("speedLimitBytesPerSec", snapshot.speedLimitBytesPerSec)
            put("customCobaltUrl", snapshot.customCobaltUrl)
            put("customInvidiousUrl", snapshot.customInvidiousUrl)

            // Player & Media
            put("playerSkipDurationMs", snapshot.playerSkipDurationMs)
            put("streamDataSaverEnabled", snapshot.streamDataSaverEnabled)
            put("videoResumeMode", snapshot.videoResumeMode.name)
            put("chapterMarkersEnabled", snapshot.chapterMarkersEnabled)
            put("sponsorBlockEnabled", snapshot.sponsorBlockEnabled)
            put("sponsorBlockAutoSkip", snapshot.sponsorBlockAutoSkip)
            put(
                "sponsorBlockCategories",
                JSONArray().apply {
                    snapshot.sponsorBlockCategories.forEach { put(it.apiKey) }
                },
            )
            put("musicDynamicIslandEnabled", snapshot.musicDynamicIslandEnabled)
            put("musicVisualPerformanceMode", snapshot.musicVisualPerformanceMode.name)
            put("musicPlayerStyle", snapshot.musicPlayerStyle.name)
            put("musicAnimatedBorder", snapshot.musicAnimatedBorder)
            put("musicSpectrumEnabled", snapshot.musicSpectrumEnabled)
            put("spectrumLatencyOffsetMs", snapshot.spectrumLatencyOffsetMs)
            put("subtitleStylePreset", snapshot.subtitleStylePreset.name)
            put("subtitleSizePreset", snapshot.subtitleSizePreset.name)
            put("subtitleColorPreset", snapshot.subtitleColorPreset.name)
            put("subtitleBottomMarginPreset", snapshot.subtitleBottomMarginPreset.name)
            put("subtitleOverrideEmbeddedStyles", snapshot.subtitleOverrideEmbeddedStyles)

            // RAR / PC Companion (strictly excluding pairing PIN)
            put("rarBufferingMode", snapshot.rarBufferingMode.name)
            put("rarRelayManualHost", snapshot.rarRelayManualHost)
            put("rarInstantStartMkv", snapshot.rarInstantStartMkv)
            put("rarStreamStrategy", snapshot.rarStreamStrategy.name)
            put("pcCastPlayerPreference", snapshot.pcCastPlayerPreference.name)
            put("snifferGroupMode", snapshot.snifferGroupMode)
        }
    }

    fun fromJson(obj: JSONObject): AppSettingsSnapshot {
        val rawLang = obj.optString("appLanguage", "")
        val parsedLang = AppLanguage.entries.firstOrNull {
            it.code.equals(rawLang, ignoreCase = true) || it.name.equals(rawLang, ignoreCase = true)
        } ?: AppLanguage.SYSTEM

        val parsedSbCats = obj.optJSONArray("sponsorBlockCategories")?.let { arr ->
            val set = linkedSetOf<SponsorCategory>()
            for (i in 0 until arr.length()) {
                val token = arr.optString(i).trim()
                val match = SponsorCategory.entries.firstOrNull {
                    it.apiKey.equals(token, ignoreCase = true) || it.name.equals(token, ignoreCase = true)
                }
                if (match != null) set.add(match)
            }
            set.toSet()
        } ?: SponsorCategory.DEFAULT_ENABLED

        val rawThreads = obj.optInt("downloadThreads", 4)
        val validThreads = if (rawThreads in listOf(1, 2, 4, 8, 16)) rawThreads else 4

        return AppSettingsSnapshot(
            themeMode = parseEnumOrDefault(obj.optString("themeMode"), AppThemeMode.SYSTEM),
            appLanguage = parsedLang,
            standbyNotificationEnabled = obj.optBoolean("standbyNotificationEnabled", true),
            autoDetectClipboardEnabled = obj.optBoolean("autoDetectClipboardEnabled", true),
            downloadOnlyWifi = obj.optBoolean("downloadOnlyWifi", false),
            maxConcurrentDownloads = obj.optInt(
                "maxConcurrentDownloads",
                UserPreferencesRepository.DEFAULT_MAX_CONCURRENT_DOWNLOADS,
            ).coerceIn(1, 5),
            downloadThreads = validThreads,
            groupByPlatform = obj.optBoolean("groupByPlatform", false),
            fileNameTemplate = obj.optString("fileNameTemplate", "")
                .trim()
                .ifBlank { com.suzu.downloader.util.FileNameFormatter.DEFAULT_TEMPLATE },
            experimentalDualNetwork = obj.optBoolean("experimentalDualNetwork", false),
            livePhotoDownloadMode = parseEnumOrDefault(
                obj.optString("livePhotoDownloadMode"),
                LivePhotoDownloadMode.MOTION_PHOTO,
            ),
            motionPhotoLoopEnabled = obj.optBoolean("motionPhotoLoopEnabled", true),
            browserSearchEngine = parseEnumOrDefault(
                obj.optString("browserSearchEngine"),
                BrowserSearchEngine.DUCKDUCKGO,
            ),
            dohMode = DohMode.fromName(obj.optString("dohMode", DohMode.SYSTEM.name)),
            customDohUrl = obj.optString("customDohUrl", "").trim(),
            proxyType = AppProxyType.fromName(obj.optString("proxyType", AppProxyType.NONE.name)),
            proxyHost = obj.optString("proxyHost", "").trim(),
            proxyPort = obj.optInt("proxyPort", 0).coerceIn(0, 65535),
            speedLimitBytesPerSec = obj.optLong("speedLimitBytesPerSec", 0L).coerceAtLeast(0L),
            customCobaltUrl = obj.optString("customCobaltUrl", "").trim(),
            customInvidiousUrl = obj.optString("customInvidiousUrl", "").trim(),
            playerSkipDurationMs = obj.optLong(
                "playerSkipDurationMs",
                UserPreferencesRepository.DEFAULT_PLAYER_SKIP_DURATION_MS,
            ).coerceIn(5_000L, 60_000L),
            streamDataSaverEnabled = obj.optBoolean("streamDataSaverEnabled", false),
            videoResumeMode = parseEnumOrDefault(obj.optString("videoResumeMode"), VideoResumeMode.ASK_PILL),
            chapterMarkersEnabled = obj.optBoolean("chapterMarkersEnabled", true),
            sponsorBlockEnabled = obj.optBoolean("sponsorBlockEnabled", true),
            sponsorBlockAutoSkip = obj.optBoolean("sponsorBlockAutoSkip", true),
            sponsorBlockCategories = parsedSbCats,
            musicDynamicIslandEnabled = obj.optBoolean("musicDynamicIslandEnabled", true),
            musicVisualPerformanceMode = parseEnumOrDefault(
                obj.optString("musicVisualPerformanceMode"),
                MusicVisualPerformanceMode.AUTO,
            ),
            musicPlayerStyle = parseEnumOrDefault(obj.optString("musicPlayerStyle"), MusicPlayerStyle.SPOTLIGHT),
            musicAnimatedBorder = obj.optBoolean("musicAnimatedBorder", true),
            musicSpectrumEnabled = obj.optBoolean("musicSpectrumEnabled", true),
            spectrumLatencyOffsetMs = obj.optLong(
                "spectrumLatencyOffsetMs",
                UserPreferencesRepository.DEFAULT_SPECTRUM_LATENCY_OFFSET_MS,
            ).coerceIn(
                UserPreferencesRepository.MIN_SPECTRUM_LATENCY_OFFSET_MS,
                UserPreferencesRepository.MAX_SPECTRUM_LATENCY_OFFSET_MS,
            ),
            subtitleStylePreset = parseEnumOrDefault(obj.optString("subtitleStylePreset"), SubtitleStylePreset.OUTLINE),
            subtitleSizePreset = parseEnumOrDefault(obj.optString("subtitleSizePreset"), SubtitleSizePreset.MEDIUM),
            subtitleColorPreset = parseEnumOrDefault(obj.optString("subtitleColorPreset"), SubtitleColorPreset.WHITE),
            subtitleBottomMarginPreset = parseEnumOrDefault(
                obj.optString("subtitleBottomMarginPreset"),
                SubtitleBottomMarginPreset.NORMAL,
            ),
            subtitleOverrideEmbeddedStyles = obj.optBoolean("subtitleOverrideEmbeddedStyles", false),
            rarBufferingMode = parseEnumOrDefault(obj.optString("rarBufferingMode"), RarBufferingMode.AUTO),
            rarRelayManualHost = obj.optString("rarRelayManualHost", "").trim(),
            rarInstantStartMkv = obj.optBoolean("rarInstantStartMkv", true),
            rarStreamStrategy = parseEnumOrDefault(obj.optString("rarStreamStrategy"), RarStreamStrategy.STREAMING),
            pcCastPlayerPreference = parseEnumOrDefault(
                obj.optString("pcCastPlayerPreference"),
                PcCastPlayerPreference.AUTO,
            ),
            snifferGroupMode = obj.optString("snifferGroupMode", "SERIES").trim().ifBlank { "SERIES" },
        )
    }

    suspend fun captureFrom(
        context: Context,
        preferencesRepository: UserPreferencesRepository?,
    ): AppSettingsSnapshot {
        val net = runCatching {
            preferencesRepository?.networkConfig?.first()
        }.getOrNull() ?: UserPreferencesRepository.getNetworkConfigSync(context)

        val standby = runCatching {
            preferencesRepository?.standbyNotificationEnabled?.first()
        }.getOrNull() ?: true

        val theme = runCatching {
            preferencesRepository?.themeMode?.first()
        }.getOrNull() ?: UserPreferencesRepository.getThemeModeSync(context)

        val lang = runCatching {
            preferencesRepository?.appLanguage?.first()
        }.getOrNull() ?: UserPreferencesRepository.getAppLanguageSync(context)

        return AppSettingsSnapshot(
            themeMode = theme,
            appLanguage = lang,
            standbyNotificationEnabled = standby,
            autoDetectClipboardEnabled = UserPreferencesRepository.isAutoDetectClipboardSync(context),
            downloadOnlyWifi = UserPreferencesRepository.getDownloadOnlyWifiSync(context),
            maxConcurrentDownloads = UserPreferencesRepository.getMaxConcurrentDownloadsSync(context),
            downloadThreads = UserPreferencesRepository.getDownloadThreadsSync(context),
            groupByPlatform = UserPreferencesRepository.isGroupByPlatformSync(context),
            fileNameTemplate = UserPreferencesRepository.getFileNameTemplateSync(context),
            experimentalDualNetwork = UserPreferencesRepository.isExperimentalDualNetworkSync(context),
            livePhotoDownloadMode = UserPreferencesRepository.getLivePhotoDownloadModeSync(context),
            motionPhotoLoopEnabled = UserPreferencesRepository.isMotionPhotoLoopEnabledSync(context),
            browserSearchEngine = UserPreferencesRepository.getBrowserSearchEngineSync(context),
            dohMode = net.dohMode,
            customDohUrl = net.customDohUrl,
            proxyType = net.proxyType,
            proxyHost = net.proxyHost,
            proxyPort = net.proxyPort,
            speedLimitBytesPerSec = net.speedLimitBytesPerSec,
            customCobaltUrl = net.customCobaltUrl,
            customInvidiousUrl = net.customInvidiousUrl,
            playerSkipDurationMs = UserPreferencesRepository.getPlayerSkipDurationMsSync(context),
            streamDataSaverEnabled = UserPreferencesRepository.isStreamDataSaverEnabledSync(context),
            videoResumeMode = UserPreferencesRepository.getVideoResumeModeSync(context),
            chapterMarkersEnabled = UserPreferencesRepository.isChapterMarkersEnabledSync(context),
            sponsorBlockEnabled = UserPreferencesRepository.isSponsorBlockEnabledSync(context),
            sponsorBlockAutoSkip = UserPreferencesRepository.isSponsorBlockAutoSkipSync(context),
            sponsorBlockCategories = UserPreferencesRepository.getSponsorBlockCategoriesSync(context),
            musicDynamicIslandEnabled = UserPreferencesRepository.isMusicDynamicIslandEnabledSync(context),
            musicVisualPerformanceMode = UserPreferencesRepository.getMusicVisualPerformanceModeSync(context),
            musicPlayerStyle = UserPreferencesRepository.getMusicPlayerStyleSync(context),
            musicAnimatedBorder = UserPreferencesRepository.isMusicAnimatedBorderSync(context),
            musicSpectrumEnabled = UserPreferencesRepository.isMusicSpectrumEnabledSync(context),
            spectrumLatencyOffsetMs = UserPreferencesRepository.getSpectrumLatencyOffsetMsSync(context),
            subtitleStylePreset = UserPreferencesRepository.getSubtitleStylePresetSync(context),
            subtitleSizePreset = UserPreferencesRepository.getSubtitleSizePresetSync(context),
            subtitleColorPreset = UserPreferencesRepository.getSubtitleColorPresetSync(context),
            subtitleBottomMarginPreset = UserPreferencesRepository.getSubtitleBottomMarginPresetSync(context),
            subtitleOverrideEmbeddedStyles = UserPreferencesRepository.isSubtitleOverrideEmbeddedStylesSync(context),
            rarBufferingMode = UserPreferencesRepository.getRarBufferingModeSync(context),
            rarRelayManualHost = UserPreferencesRepository.getRarRelayManualHostSync(context),
            rarInstantStartMkv = UserPreferencesRepository.isRarInstantStartMkvEnabledSync(context),
            rarStreamStrategy = UserPreferencesRepository.getRarStreamStrategySync(context),
            pcCastPlayerPreference = UserPreferencesRepository.getPcCastPlayerSync(context),
            snifferGroupMode = UserPreferencesRepository.getSnifferGroupModeSync(context),
        )
    }

    suspend fun applyTo(
        context: Context,
        preferencesRepository: UserPreferencesRepository?,
        snapshot: AppSettingsSnapshot,
    ) {
        // Pertahankan kredensial sensitif perangkat saat ini (jika ada) saat memulihkan konfigurasi jaringan
        val currentNet = runCatching {
            preferencesRepository?.networkConfig?.first()
        }.getOrNull() ?: UserPreferencesRepository.getNetworkConfigSync(context)

        val mergedNet = NetworkConfig(
            dohMode = snapshot.dohMode,
            customDohUrl = snapshot.customDohUrl,
            proxyType = snapshot.proxyType,
            proxyHost = snapshot.proxyHost,
            proxyPort = snapshot.proxyPort,
            proxyAuthEnabled = if (snapshot.proxyHost == currentNet.proxyHost) currentNet.proxyAuthEnabled else false,
            proxyUsername = if (snapshot.proxyHost == currentNet.proxyHost) currentNet.proxyUsername else "",
            proxyPassword = if (snapshot.proxyHost == currentNet.proxyHost) currentNet.proxyPassword else "",
            speedLimitBytesPerSec = snapshot.speedLimitBytesPerSec,
            customCobaltUrl = snapshot.customCobaltUrl,
            customCobaltApiKey = if (snapshot.customCobaltUrl == currentNet.customCobaltUrl) currentNet.customCobaltApiKey else "",
            customInvidiousUrl = snapshot.customInvidiousUrl,
        )

        if (preferencesRepository != null) {
            preferencesRepository.setThemeMode(snapshot.themeMode)
            preferencesRepository.setAppLanguage(snapshot.appLanguage)
            preferencesRepository.setStandbyNotificationEnabled(snapshot.standbyNotificationEnabled)
            preferencesRepository.setAutoDetectClipboardEnabled(snapshot.autoDetectClipboardEnabled)
            preferencesRepository.setDownloadOnlyWifi(snapshot.downloadOnlyWifi)
            preferencesRepository.setMaxConcurrentDownloads(snapshot.maxConcurrentDownloads)
            preferencesRepository.setDownloadThreads(snapshot.downloadThreads)
            preferencesRepository.setGroupByPlatform(snapshot.groupByPlatform)
            preferencesRepository.setFileNameTemplate(snapshot.fileNameTemplate)
            preferencesRepository.setExperimentalDualNetwork(snapshot.experimentalDualNetwork)
            preferencesRepository.setPlayerSkipDurationMs(snapshot.playerSkipDurationMs)
            preferencesRepository.setNetworkConfig(mergedNet)
        } else {
            UserPreferencesRepository.saveThemeModeSync(context, snapshot.themeMode)
            UserPreferencesRepository.saveAppLanguageSync(context, snapshot.appLanguage)
            UserPreferencesRepository.saveAutoDetectClipboardSync(context, snapshot.autoDetectClipboardEnabled)
            UserPreferencesRepository.saveDownloadOnlyWifiSync(context, snapshot.downloadOnlyWifi)
            UserPreferencesRepository.saveMaxConcurrentDownloadsSync(context, snapshot.maxConcurrentDownloads)
            UserPreferencesRepository.saveDownloadThreadsSync(context, snapshot.downloadThreads)
            UserPreferencesRepository.saveGroupByPlatformSync(context, snapshot.groupByPlatform)
            UserPreferencesRepository.saveFileNameTemplateSync(context, snapshot.fileNameTemplate)
            UserPreferencesRepository.saveExperimentalDualNetworkSync(context, snapshot.experimentalDualNetwork)
            UserPreferencesRepository.savePlayerSkipDurationMsSync(context, snapshot.playerSkipDurationMs)
            UserPreferencesRepository.saveNetworkConfigSync(context, mergedNet)
        }

        UserPreferencesRepository.saveLivePhotoDownloadModeSync(context, snapshot.livePhotoDownloadMode)
        UserPreferencesRepository.saveMotionPhotoLoopEnabledSync(context, snapshot.motionPhotoLoopEnabled)
        UserPreferencesRepository.saveBrowserSearchEngineSync(context, snapshot.browserSearchEngine)
        UserPreferencesRepository.saveStreamDataSaverEnabledSync(context, snapshot.streamDataSaverEnabled)
        UserPreferencesRepository.saveVideoResumeModeSync(context, snapshot.videoResumeMode)
        UserPreferencesRepository.saveChapterMarkersEnabledSync(context, snapshot.chapterMarkersEnabled)
        UserPreferencesRepository.saveSponsorBlockEnabledSync(context, snapshot.sponsorBlockEnabled)
        UserPreferencesRepository.saveSponsorBlockAutoSkipSync(context, snapshot.sponsorBlockAutoSkip)
        UserPreferencesRepository.saveSponsorBlockCategoriesSync(context, snapshot.sponsorBlockCategories)
        UserPreferencesRepository.saveMusicDynamicIslandEnabledSync(context, snapshot.musicDynamicIslandEnabled)
        UserPreferencesRepository.saveMusicVisualPerformanceModeSync(context, snapshot.musicVisualPerformanceMode)
        UserPreferencesRepository.saveMusicPlayerStyleSync(context, snapshot.musicPlayerStyle)
        UserPreferencesRepository.saveMusicAnimatedBorderSync(context, snapshot.musicAnimatedBorder)
        UserPreferencesRepository.saveMusicSpectrumEnabledSync(context, snapshot.musicSpectrumEnabled)
        UserPreferencesRepository.saveSpectrumLatencyOffsetMsSync(context, snapshot.spectrumLatencyOffsetMs)
        UserPreferencesRepository.saveSubtitleStylePresetSync(context, snapshot.subtitleStylePreset)
        UserPreferencesRepository.saveSubtitleSizePresetSync(context, snapshot.subtitleSizePreset)
        UserPreferencesRepository.saveSubtitleColorPresetSync(context, snapshot.subtitleColorPreset)
        UserPreferencesRepository.saveSubtitleBottomMarginPresetSync(context, snapshot.subtitleBottomMarginPreset)
        UserPreferencesRepository.saveSubtitleOverrideEmbeddedStylesSync(context, snapshot.subtitleOverrideEmbeddedStyles)
        UserPreferencesRepository.saveRarBufferingModeSync(context, snapshot.rarBufferingMode)
        UserPreferencesRepository.saveRarRelayManualHostSync(context, snapshot.rarRelayManualHost)
        UserPreferencesRepository.saveRarInstantStartMkvEnabledSync(context, snapshot.rarInstantStartMkv)
        UserPreferencesRepository.saveRarStreamStrategySync(context, snapshot.rarStreamStrategy)
        UserPreferencesRepository.savePcCastPlayerSync(context, snapshot.pcCastPlayerPreference)
        UserPreferencesRepository.saveSnifferGroupModeSync(context, snapshot.snifferGroupMode)
    }
}
