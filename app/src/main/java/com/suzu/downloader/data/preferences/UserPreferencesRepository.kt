package com.suzu.downloader.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.MusicPlayerVisualConfig
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.data.model.PlayerVisualPreset
import com.suzu.downloader.data.model.SponsorCategory
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.security.SecureCryptoHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class HistoryViewMode {
    GRID,
    LIST,
}

enum class HistorySortMode {
    NEWEST,
    OLDEST,
    NAME_ASC,
    NAME_DESC,
    SIZE_DESC,
    SIZE_ASC,
    STATUS_ACTIVE_FIRST,
    STATUS_COMPLETED_FIRST,
}

enum class MusicPlayerStyle {
    SPOTLIGHT,
    DISC_CASE,
    COMPACT,
}

enum class MusicVisualPerformanceMode {
    AUTO,
    HIGH,
    BALANCED,
    LOW_END,
}

enum class VideoResumeMode {
    ASK_PILL,
    AUTO_RESUME,
    OFF,
}

enum class LivePhotoDownloadMode {
    MOTION_PHOTO,
    VIDEO_ONLY,
    VIDEO_WITH_MUSIC,
}

enum class BrowserSearchEngine(
    val displayName: String,
    val homeUrl: String,
    val searchUrlPrefix: String,
) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com", "https://duckduckgo.com/?q="),
    BRAVE("Brave Search", "https://search.brave.com", "https://search.brave.com/search?q="),
    STARTPAGE("Startpage", "https://www.startpage.com", "https://www.startpage.com/do/search?q="),
    BING("Bing", "https://www.bing.com", "https://www.bing.com/search?q="),
    GOOGLE("Google", "https://www.google.com", "https://www.google.com/search?q=");

    fun buildSearchUrl(query: String): String {
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        return "$searchUrlPrefix$encoded"
    }
}

enum class SubtitleStylePreset {
    OUTLINE,
    DROP_SHADOW,
    SEMI_TRANSPARENT,
    BLACK_BOX,
}

enum class SubtitleSizePreset(val fractionalTextSize: Float) {
    SMALL(0.042f),
    MEDIUM(0.0533f),
    LARGE(0.066f),
    EXTRA_LARGE(0.080f),
}

enum class SubtitleColorPreset(val colorInt: Int) {
    WHITE(0xFFFFFFFF.toInt()),
    YELLOW(0xFFFFE047.toInt()),
    CYAN(0xFF4DD0E1.toInt()),
    GREEN(0xFF81C784.toInt()),
}

enum class SubtitleBottomMarginPreset(val bottomPaddingFraction: Float) {
    LOW(0.04f),
    NORMAL(0.08f),
    HIGH(0.14f),
    EXTRA_HIGH(0.20f),
}

enum class RarBufferingMode {
    AUTO,
    DEVICE_ONLY,
    PC_RELAY,
}

enum class RarStreamStrategy {
    STREAMING,
    MARATHON_PRELOAD,
    PC_FAST_PULL,
}

enum class PcCastPlayerPreference(val apiValue: String) {
    AUTO("auto"),
    MPV("mpv"),
    VLC("vlc"),
    BROWSER("browser"),
}

class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    private val context: Context? = null,
) {
    companion object {
        private const val PREFS_NAME = "suzu_user_preferences"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_APP_LANG = "app_language"
        private const val KEY_DOWNLOAD_ONLY_WIFI = "download_only_wifi"
        private const val KEY_CUSTOM_DOWNLOAD_FOLDER = "custom_download_folder_uri"
        private const val KEY_INITIAL_STORAGE_SCAN_DONE = "initial_storage_scan_done"
        private const val KEY_HISTORY_CLEARED = "history_explicitly_cleared"

        private const val KEY_DOH_MODE = "doh_mode"
        private const val KEY_CUSTOM_DOH_URL = "custom_doh_url"
        private const val KEY_PROXY_TYPE = "proxy_type"
        private const val KEY_PROXY_HOST = "proxy_host"
        private const val KEY_PROXY_PORT = "proxy_port"
        private const val KEY_PROXY_AUTH_ENABLED = "proxy_auth_enabled"
        private const val KEY_PROXY_USERNAME = "proxy_username"
        private const val KEY_PROXY_PASSWORD = "proxy_password"
        private const val KEY_SPEED_LIMIT_BYTES = "speed_limit_bytes"
        private const val KEY_CUSTOM_COBALT_URL = "custom_cobalt_url"
        private const val KEY_CUSTOM_COBALT_API_KEY = "custom_cobalt_api_key"
        private const val KEY_CUSTOM_INVIDIOUS_URL = "custom_invidious_url"
        private const val KEY_MAX_CONCURRENT_DOWNLOADS = "max_concurrent_downloads"
        const val DEFAULT_MAX_CONCURRENT_DOWNLOADS = 2
        private const val KEY_GROUP_BY_PLATFORM = "group_by_platform"
        private const val KEY_AUTO_DETECT_CLIPBOARD = "auto_detect_clipboard"
        private const val KEY_EXPERIMENTAL_DUAL_NETWORK = "experimental_dual_network"
        private const val KEY_LAST_ADBLOCK_UPDATE = "last_adblock_update_timestamp"
        private const val KEY_PLAYER_SKIP_DURATION_MS = "player_skip_duration_ms"
        const val DEFAULT_PLAYER_SKIP_DURATION_MS = 10000L
        private const val KEY_MUSIC_PLAYER_STYLE = "music_player_style"
        private const val KEY_MUSIC_ANIMATED_BORDER = "music_animated_border"
        private const val KEY_MUSIC_SPECTRUM_ENABLED = "music_spectrum_enabled"
        private const val KEY_SPECTRUM_LATENCY_OFFSET_MS = "spectrum_latency_offset_ms"
        const val MIN_SPECTRUM_LATENCY_OFFSET_MS = -100L
        const val MAX_SPECTRUM_LATENCY_OFFSET_MS = 200L
        const val DEFAULT_SPECTRUM_LATENCY_OFFSET_MS = 0L
        private const val KEY_MUSIC_DYNAMIC_ISLAND_ENABLED = "music_dynamic_island_enabled"
        private const val KEY_MUSIC_VISUAL_PERFORMANCE_MODE = "music_visual_performance_mode"
        private const val KEY_MUSIC_PLAYER_VISUAL_CONFIG = "music_player_visual_config"
        private const val KEY_MUSIC_PLAYLIST_AUTO_BACKUP = "music_playlist_auto_backup_enabled"
        private const val KEY_MUSIC_PLAYLIST_AUTO_BACKUP_TS = "music_playlist_auto_backup_ts"
        private const val KEY_MUSIC_PLAYLIST_AUTO_RESTORE = "music_playlist_auto_restore_enabled"
        private const val KEY_MUSIC_PLAYLIST_AUTO_RESTORE_DONE = "music_playlist_auto_restore_done"
        private const val KEY_MUSIC_COLLECTION_EXPLICITLY_CLEARED = "music_collection_explicitly_cleared"
        private const val KEY_BROWSER_BOOKMARK_AUTO_BACKUP = "browser_bookmark_auto_backup_enabled"
        private const val KEY_BROWSER_BOOKMARK_AUTO_BACKUP_TS = "browser_bookmark_auto_backup_ts"
        private const val KEY_BROWSER_BOOKMARK_AUTO_RESTORE_DONE = "browser_bookmark_auto_restore_done"
        private const val KEY_BROWSER_BOOKMARKS_EXPLICITLY_CLEARED = "browser_bookmarks_explicitly_cleared"
        private const val KEY_VIDEO_RESUME_MODE = "video_resume_mode"
        private const val KEY_LIVE_PHOTO_DOWNLOAD_MODE = "live_photo_download_mode"
        private const val KEY_MOTION_PHOTO_LOOP = "motion_photo_loop_enabled"
        private const val KEY_BROWSER_SEARCH_ENGINE = "browser_search_engine"
        private const val KEY_HAS_SEEN_SIGNATURE_INTRO = "has_seen_signature_intro"
        private const val KEY_MUSIC_VOLUME = "music_player_volume"
        private const val KEY_STREAM_VOLUME = "stream_player_volume"
        private const val KEY_AUDIO_MIX_MODE_ENABLED = "audio_mix_mode_enabled"
        private const val KEY_SNIFFER_GROUP_MODE = "sniffer_group_mode"
        private const val KEY_WATCH_QUEUE_GROUPED = "watch_queue_grouped"
        private const val KEY_STREAM_DATA_SAVER = "stream_data_saver_enabled"
        private const val KEY_SUBTITLE_STYLE_PRESET = "player_subtitle_style_preset"
        private const val KEY_SUBTITLE_SIZE_PRESET = "player_subtitle_size_preset"
        private const val KEY_SUBTITLE_COLOR_PRESET = "player_subtitle_color_preset"
        private const val KEY_SUBTITLE_BOTTOM_MARGIN_PRESET = "player_subtitle_bottom_margin_preset"
        private const val KEY_SUBTITLE_OVERRIDE_EMBEDDED_STYLES = "player_subtitle_override_embedded_styles"
        private const val KEY_RAR_BUFFERING_MODE = "rar_buffering_mode"
        private const val KEY_RAR_RELAY_MANUAL_HOST = "rar_relay_manual_host"
        private const val KEY_RAR_RELAY_PIN = "rar_relay_pairing_pin"
        private const val KEY_RAR_INSTANT_START_MKV = "rar_instant_start_mkv"
        private const val KEY_RAR_STREAM_STRATEGY = "rar_stream_strategy"
        private const val KEY_PC_CAST_PLAYER = "pc_cast_player_preference"
        private const val KEY_BATTERY_SCREEN_OFF_DISMISSED = "battery_screen_off_notif_dismissed"
        private const val KEY_BATTERY_SCREEN_OFF_LAST_TS = "battery_screen_off_last_shown_ts"
        private const val KEY_MUSIC_WAS_PLAYING_UNINTERRUPTED = "music_was_playing_uninterrupted"
        private const val KEY_CHAPTER_MARKERS_ENABLED = "player_chapter_markers_enabled"
        private const val KEY_SPONSORBLOCK_ENABLED = "sponsorblock_enabled"
        private const val KEY_SPONSORBLOCK_AUTO_SKIP = "sponsorblock_auto_skip"
        private const val KEY_SPONSORBLOCK_CATEGORIES = "sponsorblock_categories"
        const val DEFAULT_SPLIT_VOLUME = 1.0f

        private val _chapterMarkersEnabledFlow = MutableStateFlow(true)
        @Volatile
        private var chapterMarkersEnabledInitialized = false
        private val _sponsorBlockEnabledFlow = MutableStateFlow(true)
        @Volatile
        private var sponsorBlockEnabledInitialized = false
        private val _sponsorBlockAutoSkipFlow = MutableStateFlow(true)
        @Volatile
        private var sponsorBlockAutoSkipInitialized = false
        private val _sponsorBlockCategoriesFlow = MutableStateFlow(SponsorCategory.DEFAULT_ENABLED)
        @Volatile
        private var sponsorBlockCategoriesInitialized = false

        fun isChapterMarkersEnabledSync(context: Context): Boolean {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_CHAPTER_MARKERS_ENABLED, true)
            } catch (_: Exception) {
                true
            }
            if (!chapterMarkersEnabledInitialized) {
                chapterMarkersEnabledInitialized = true
                _chapterMarkersEnabledFlow.value = resolved
            }
            return resolved
        }

        fun observeChapterMarkersEnabled(context: Context): StateFlow<Boolean> {
            if (!chapterMarkersEnabledInitialized) {
                isChapterMarkersEnabledSync(context)
            }
            return _chapterMarkersEnabledFlow.asStateFlow()
        }

        fun saveChapterMarkersEnabledSync(context: Context, enabled: Boolean) {
            chapterMarkersEnabledInitialized = true
            _chapterMarkersEnabledFlow.value = enabled
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_CHAPTER_MARKERS_ENABLED, enabled).apply()
            } catch (_: Exception) {}
        }

        fun isSponsorBlockEnabledSync(context: Context): Boolean {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_SPONSORBLOCK_ENABLED, true)
            } catch (_: Exception) {
                true
            }
            if (!sponsorBlockEnabledInitialized) {
                sponsorBlockEnabledInitialized = true
                _sponsorBlockEnabledFlow.value = resolved
            }
            return resolved
        }

        fun observeSponsorBlockEnabled(context: Context): StateFlow<Boolean> {
            if (!sponsorBlockEnabledInitialized) {
                isSponsorBlockEnabledSync(context)
            }
            return _sponsorBlockEnabledFlow.asStateFlow()
        }

        fun saveSponsorBlockEnabledSync(context: Context, enabled: Boolean) {
            sponsorBlockEnabledInitialized = true
            _sponsorBlockEnabledFlow.value = enabled
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_SPONSORBLOCK_ENABLED, enabled).apply()
            } catch (_: Exception) {}
        }

        fun isSponsorBlockAutoSkipSync(context: Context): Boolean {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_SPONSORBLOCK_AUTO_SKIP, true)
            } catch (_: Exception) {
                true
            }
            if (!sponsorBlockAutoSkipInitialized) {
                sponsorBlockAutoSkipInitialized = true
                _sponsorBlockAutoSkipFlow.value = resolved
            }
            return resolved
        }

        fun observeSponsorBlockAutoSkip(context: Context): StateFlow<Boolean> {
            if (!sponsorBlockAutoSkipInitialized) {
                isSponsorBlockAutoSkipSync(context)
            }
            return _sponsorBlockAutoSkipFlow.asStateFlow()
        }

        fun saveSponsorBlockAutoSkipSync(context: Context, autoSkip: Boolean) {
            sponsorBlockAutoSkipInitialized = true
            _sponsorBlockAutoSkipFlow.value = autoSkip
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_SPONSORBLOCK_AUTO_SKIP, autoSkip).apply()
            } catch (_: Exception) {}
        }

        fun getSponsorBlockCategoriesSync(context: Context): Set<SponsorCategory> {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getStringSet(KEY_SPONSORBLOCK_CATEGORIES, null)
                if (raw == null) {
                    SponsorCategory.DEFAULT_ENABLED
                } else {
                    raw.mapNotNull { SponsorCategory.fromApiKey(it) }.toSet()
                }
            } catch (_: Exception) {
                SponsorCategory.DEFAULT_ENABLED
            }
            if (!sponsorBlockCategoriesInitialized) {
                sponsorBlockCategoriesInitialized = true
                _sponsorBlockCategoriesFlow.value = resolved
            }
            return resolved
        }

        fun observeSponsorBlockCategories(context: Context): StateFlow<Set<SponsorCategory>> {
            if (!sponsorBlockCategoriesInitialized) {
                getSponsorBlockCategoriesSync(context)
            }
            return _sponsorBlockCategoriesFlow.asStateFlow()
        }

        fun saveSponsorBlockCategoriesSync(context: Context, categories: Set<SponsorCategory>) {
            sponsorBlockCategoriesInitialized = true
            _sponsorBlockCategoriesFlow.value = categories
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit()
                    .putStringSet(KEY_SPONSORBLOCK_CATEGORIES, categories.map { it.apiKey }.toSet())
                    .apply()
            } catch (_: Exception) {}
        }

        fun isBatteryScreenOffNotifDismissedSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_BATTERY_SCREEN_OFF_DISMISSED, false)
            } catch (_: Exception) {
                false
            }
        }

        fun saveBatteryScreenOffNotifDismissedSync(context: Context, dismissed: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_BATTERY_SCREEN_OFF_DISMISSED, dismissed).apply()
            } catch (_: Exception) {}
        }

        fun getBatteryScreenOffLastShownTsSync(context: Context): Long {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getLong(KEY_BATTERY_SCREEN_OFF_LAST_TS, 0L)
            } catch (_: Exception) {
                0L
            }
        }

        fun saveBatteryScreenOffLastShownTsSync(context: Context, timestampMs: Long) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putLong(KEY_BATTERY_SCREEN_OFF_LAST_TS, timestampMs).apply()
            } catch (_: Exception) {}
        }

        fun wasMusicPlayingUninterruptedSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MUSIC_WAS_PLAYING_UNINTERRUPTED, false)
            } catch (_: Exception) {
                false
            }
        }

        fun setMusicWasPlayingUninterruptedSync(context: Context, wasPlaying: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MUSIC_WAS_PLAYING_UNINTERRUPTED, wasPlaying).commit()
            } catch (_: Exception) {}
        }
        private val _spectrumLatencyOffsetMsFlow = MutableStateFlow(DEFAULT_SPECTRUM_LATENCY_OFFSET_MS)
        @Volatile
        private var spectrumLatencyOffsetInitialized = false
        private val _lastAdblockUpdateTimestampFlow = MutableStateFlow(0L)
        @Volatile
        private var lastAdblockUpdateInitialized = false
        private val _dynamicIslandEnabledFlow = MutableStateFlow(true)
        @Volatile
        private var dynamicIslandFlowInitialized = false
        private val _musicVisualPerformanceModeFlow = MutableStateFlow(MusicVisualPerformanceMode.AUTO)
        @Volatile
        private var musicVisualPerformanceModeInitialized = false
        private val _musicPlayerVisualConfigFlow = MutableStateFlow(
            MusicPlayerVisualConfig.fromPreset(PlayerVisualPreset.SPOTLIGHT)
        )
        @Volatile
        private var musicPlayerVisualConfigInitialized = false
        private val _videoResumeModeFlow = MutableStateFlow(VideoResumeMode.ASK_PILL)
        @Volatile
        private var videoResumeModeInitialized = false
        private val _livePhotoDownloadModeFlow = MutableStateFlow(LivePhotoDownloadMode.MOTION_PHOTO)
        @Volatile
        private var livePhotoDownloadModeInitialized = false
        private val _browserSearchEngineFlow = MutableStateFlow(BrowserSearchEngine.DUCKDUCKGO)
        @Volatile
        private var browserSearchEngineInitialized = false
        private val _musicVolumeFlow = MutableStateFlow(DEFAULT_SPLIT_VOLUME)
        @Volatile
        private var musicVolumeInitialized = false
        private val _streamVolumeFlow = MutableStateFlow(DEFAULT_SPLIT_VOLUME)
        @Volatile
        private var streamVolumeInitialized = false
        private val _audioMixModeFlow = MutableStateFlow(false)
        @Volatile
        private var audioMixModeInitialized = false
        private val _streamDataSaverFlow = MutableStateFlow(false)
        @Volatile
        private var streamDataSaverInitialized = false
        private val _rarBufferingModeFlow = MutableStateFlow(RarBufferingMode.AUTO)
        @Volatile
        private var rarBufferingModeInitialized = false
        private val _rarRelayManualHostFlow = MutableStateFlow("")
        @Volatile
        private var rarRelayManualHostInitialized = false
        private val _rarInstantStartMkvFlow = MutableStateFlow(true)
        @Volatile
        private var rarInstantStartMkvInitialized = false
        private val _rarStreamStrategyFlow = MutableStateFlow(RarStreamStrategy.STREAMING)
        @Volatile
        private var rarStreamStrategyInitialized = false

        fun clampSplitAudioVolume(volume: Float): Float {
            return if (volume.isNaN()) DEFAULT_SPLIT_VOLUME else volume.coerceIn(0f, 1f)
        }

        fun getMusicVolumeSync(context: Context): Float {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                clampSplitAudioVolume(prefs.getFloat(KEY_MUSIC_VOLUME, DEFAULT_SPLIT_VOLUME))
            } catch (_: Exception) {
                DEFAULT_SPLIT_VOLUME
            }
            if (!musicVolumeInitialized) {
                musicVolumeInitialized = true
                _musicVolumeFlow.value = resolved
            }
            return resolved
        }

        fun observeMusicVolume(context: Context): StateFlow<Float> {
            if (!musicVolumeInitialized) {
                getMusicVolumeSync(context)
            }
            return _musicVolumeFlow.asStateFlow()
        }

        fun saveMusicVolumeSync(context: Context, volume: Float) {
            val clamped = clampSplitAudioVolume(volume)
            musicVolumeInitialized = true
            _musicVolumeFlow.value = clamped
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putFloat(KEY_MUSIC_VOLUME, clamped).apply()
            } catch (_: Exception) {}
        }

        fun getStreamVolumeSync(context: Context): Float {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                clampSplitAudioVolume(prefs.getFloat(KEY_STREAM_VOLUME, DEFAULT_SPLIT_VOLUME))
            } catch (_: Exception) {
                DEFAULT_SPLIT_VOLUME
            }
            if (!streamVolumeInitialized) {
                streamVolumeInitialized = true
                _streamVolumeFlow.value = resolved
            }
            return resolved
        }

        fun observeStreamVolume(context: Context): StateFlow<Float> {
            if (!streamVolumeInitialized) {
                getStreamVolumeSync(context)
            }
            return _streamVolumeFlow.asStateFlow()
        }

        fun saveStreamVolumeSync(context: Context, volume: Float) {
            val clamped = clampSplitAudioVolume(volume)
            streamVolumeInitialized = true
            _streamVolumeFlow.value = clamped
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putFloat(KEY_STREAM_VOLUME, clamped).apply()
            } catch (_: Exception) {}
        }

        fun isAudioMixModeEnabledSync(context: Context): Boolean {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_AUDIO_MIX_MODE_ENABLED, false)
            } catch (_: Exception) {
                false
            }
            if (!audioMixModeInitialized) {
                audioMixModeInitialized = true
                _audioMixModeFlow.value = resolved
            }
            return resolved
        }

        fun observeAudioMixModeEnabled(context: Context): StateFlow<Boolean> {
            if (!audioMixModeInitialized) {
                isAudioMixModeEnabledSync(context)
            }
            return _audioMixModeFlow.asStateFlow()
        }

        fun saveAudioMixModeEnabledSync(context: Context, enabled: Boolean) {
            audioMixModeInitialized = true
            _audioMixModeFlow.value = enabled
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_AUDIO_MIX_MODE_ENABLED, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getSnifferGroupModeSync(context: Context): String {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getString(KEY_SNIFFER_GROUP_MODE, "SERIES") ?: "SERIES"
            } catch (_: Exception) {
                "SERIES"
            }
        }

        fun saveSnifferGroupModeSync(context: Context, modeName: String) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_SNIFFER_GROUP_MODE, modeName).apply()
            } catch (_: Exception) {}
        }

        fun isWatchQueueGroupedSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_WATCH_QUEUE_GROUPED, true)
            } catch (_: Exception) {
                true
            }
        }

        fun saveWatchQueueGroupedSync(context: Context, grouped: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_WATCH_QUEUE_GROUPED, grouped).apply()
            } catch (_: Exception) {}
        }

        fun getSubtitleStylePresetSync(context: Context): SubtitleStylePreset {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val saved = prefs.getString(KEY_SUBTITLE_STYLE_PRESET, SubtitleStylePreset.OUTLINE.name)
                SubtitleStylePreset.entries.firstOrNull { it.name == saved } ?: SubtitleStylePreset.OUTLINE
            } catch (_: Exception) {
                SubtitleStylePreset.OUTLINE
            }
        }

        fun saveSubtitleStylePresetSync(context: Context, preset: SubtitleStylePreset) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_SUBTITLE_STYLE_PRESET, preset.name).apply()
            } catch (_: Exception) {}
        }

        fun getSubtitleSizePresetSync(context: Context): SubtitleSizePreset {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val saved = prefs.getString(KEY_SUBTITLE_SIZE_PRESET, SubtitleSizePreset.MEDIUM.name)
                SubtitleSizePreset.entries.firstOrNull { it.name == saved } ?: SubtitleSizePreset.MEDIUM
            } catch (_: Exception) {
                SubtitleSizePreset.MEDIUM
            }
        }

        fun saveSubtitleSizePresetSync(context: Context, preset: SubtitleSizePreset) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_SUBTITLE_SIZE_PRESET, preset.name).apply()
            } catch (_: Exception) {}
        }

        fun getSubtitleColorPresetSync(context: Context): SubtitleColorPreset {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val saved = prefs.getString(KEY_SUBTITLE_COLOR_PRESET, SubtitleColorPreset.WHITE.name)
                SubtitleColorPreset.entries.firstOrNull { it.name == saved } ?: SubtitleColorPreset.WHITE
            } catch (_: Exception) {
                SubtitleColorPreset.WHITE
            }
        }

        fun saveSubtitleColorPresetSync(context: Context, preset: SubtitleColorPreset) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_SUBTITLE_COLOR_PRESET, preset.name).apply()
            } catch (_: Exception) {}
        }

        fun getSubtitleBottomMarginPresetSync(context: Context): SubtitleBottomMarginPreset {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val saved = prefs.getString(KEY_SUBTITLE_BOTTOM_MARGIN_PRESET, SubtitleBottomMarginPreset.NORMAL.name)
                SubtitleBottomMarginPreset.entries.firstOrNull { it.name == saved } ?: SubtitleBottomMarginPreset.NORMAL
            } catch (_: Exception) {
                SubtitleBottomMarginPreset.NORMAL
            }
        }

        fun saveSubtitleBottomMarginPresetSync(context: Context, preset: SubtitleBottomMarginPreset) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_SUBTITLE_BOTTOM_MARGIN_PRESET, preset.name).apply()
            } catch (_: Exception) {}
        }

        fun isSubtitleOverrideEmbeddedStylesSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_SUBTITLE_OVERRIDE_EMBEDDED_STYLES, false)
            } catch (_: Exception) {
                false
            }
        }

        fun saveSubtitleOverrideEmbeddedStylesSync(context: Context, override: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_SUBTITLE_OVERRIDE_EMBEDDED_STYLES, override).apply()
            } catch (_: Exception) {}
        }

        fun hasSeenSignatureIntroSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_HAS_SEEN_SIGNATURE_INTRO, false)
            } catch (_: Exception) {
                true
            }
        }

        fun markSignatureIntroSeenSync(context: Context) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_HAS_SEEN_SIGNATURE_INTRO, true).apply()
            } catch (_: Exception) {}
        }

        fun isMusicSpectrumEnabledSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MUSIC_SPECTRUM_ENABLED, true)
            } catch (_: Exception) {
                true
            }
        }

        fun saveMusicSpectrumEnabledSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MUSIC_SPECTRUM_ENABLED, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getSpectrumLatencyOffsetMsSync(context: Context): Long {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getLong(KEY_SPECTRUM_LATENCY_OFFSET_MS, DEFAULT_SPECTRUM_LATENCY_OFFSET_MS)
                    .coerceIn(MIN_SPECTRUM_LATENCY_OFFSET_MS, MAX_SPECTRUM_LATENCY_OFFSET_MS)
            } catch (_: Exception) {
                DEFAULT_SPECTRUM_LATENCY_OFFSET_MS
            }
            if (!spectrumLatencyOffsetInitialized) {
                spectrumLatencyOffsetInitialized = true
                _spectrumLatencyOffsetMsFlow.value = resolved
            }
            return resolved
        }

        fun observeSpectrumLatencyOffsetMs(context: Context): StateFlow<Long> {
            if (!spectrumLatencyOffsetInitialized) {
                getSpectrumLatencyOffsetMsSync(context)
            }
            return _spectrumLatencyOffsetMsFlow.asStateFlow()
        }

        fun saveSpectrumLatencyOffsetMsSync(context: Context, offsetMs: Long) {
            val clamped = offsetMs.coerceIn(MIN_SPECTRUM_LATENCY_OFFSET_MS, MAX_SPECTRUM_LATENCY_OFFSET_MS)
            spectrumLatencyOffsetInitialized = true
            _spectrumLatencyOffsetMsFlow.value = clamped
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putLong(KEY_SPECTRUM_LATENCY_OFFSET_MS, clamped).apply()
            } catch (_: Exception) {}
        }

        fun isMusicDynamicIslandEnabledSync(context: Context): Boolean {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MUSIC_DYNAMIC_ISLAND_ENABLED, true)
            } catch (_: Exception) {
                true
            }
            if (!dynamicIslandFlowInitialized) {
                dynamicIslandFlowInitialized = true
                _dynamicIslandEnabledFlow.value = resolved
            }
            return resolved
        }

        fun observeMusicDynamicIslandEnabled(context: Context): StateFlow<Boolean> {
            if (!dynamicIslandFlowInitialized) {
                isMusicDynamicIslandEnabledSync(context)
            }
            return _dynamicIslandEnabledFlow.asStateFlow()
        }

        fun saveMusicDynamicIslandEnabledSync(context: Context, enabled: Boolean) {
            dynamicIslandFlowInitialized = true
            _dynamicIslandEnabledFlow.value = enabled
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MUSIC_DYNAMIC_ISLAND_ENABLED, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getMusicVisualPerformanceModeSync(context: Context): MusicVisualPerformanceMode {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_MUSIC_VISUAL_PERFORMANCE_MODE, MusicVisualPerformanceMode.AUTO.name)
                MusicVisualPerformanceMode.entries.firstOrNull { it.name == raw }
                    ?: MusicVisualPerformanceMode.AUTO
            } catch (_: Exception) {
                MusicVisualPerformanceMode.AUTO
            }
            if (!musicVisualPerformanceModeInitialized) {
                musicVisualPerformanceModeInitialized = true
                _musicVisualPerformanceModeFlow.value = resolved
            }
            return resolved
        }

        fun observeMusicVisualPerformanceMode(context: Context): StateFlow<MusicVisualPerformanceMode> {
            if (!musicVisualPerformanceModeInitialized) {
                getMusicVisualPerformanceModeSync(context)
            }
            return _musicVisualPerformanceModeFlow.asStateFlow()
        }

        fun saveMusicVisualPerformanceModeSync(context: Context, mode: MusicVisualPerformanceMode) {
            musicVisualPerformanceModeInitialized = true
            _musicVisualPerformanceModeFlow.value = mode
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_MUSIC_VISUAL_PERFORMANCE_MODE, mode.name).apply()
            } catch (_: Exception) {}
        }

        private fun migrateLegacyMusicPlayerStyle(style: MusicPlayerStyle): MusicPlayerVisualConfig = when (style) {
            MusicPlayerStyle.SPOTLIGHT -> MusicPlayerVisualConfig.fromPreset(PlayerVisualPreset.SPOTLIGHT)
            MusicPlayerStyle.DISC_CASE -> MusicPlayerVisualConfig.fromPreset(PlayerVisualPreset.CD_JEWEL_CASE)
            MusicPlayerStyle.COMPACT -> MusicPlayerVisualConfig.fromPreset(PlayerVisualPreset.COMPACT)
        }

        fun getMusicPlayerVisualConfigSync(context: Context): MusicPlayerVisualConfig {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_MUSIC_PLAYER_VISUAL_CONFIG, null)
                MusicPlayerVisualConfig.fromJsonString(raw)
                    ?: migrateLegacyMusicPlayerStyle(getMusicPlayerStyleSync(context))
            } catch (_: Exception) {
                MusicPlayerVisualConfig.fromPreset(PlayerVisualPreset.SPOTLIGHT)
            }
            if (!musicPlayerVisualConfigInitialized) {
                musicPlayerVisualConfigInitialized = true
                _musicPlayerVisualConfigFlow.value = resolved
            }
            return resolved
        }

        fun observeMusicPlayerVisualConfig(context: Context): StateFlow<MusicPlayerVisualConfig> {
            if (!musicPlayerVisualConfigInitialized) {
                getMusicPlayerVisualConfigSync(context)
            }
            return _musicPlayerVisualConfigFlow.asStateFlow()
        }

        fun saveMusicPlayerVisualConfigSync(context: Context, config: MusicPlayerVisualConfig) {
            musicPlayerVisualConfigInitialized = true
            _musicPlayerVisualConfigFlow.value = config
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val legacyStyle = when {
                    config.usesSpinningDisc -> MusicPlayerStyle.DISC_CASE
                    config.compactLayout -> MusicPlayerStyle.COMPACT
                    else -> MusicPlayerStyle.SPOTLIGHT
                }
                prefs.edit()
                    .putString(KEY_MUSIC_PLAYER_VISUAL_CONFIG, config.toJsonString())
                    .putString(KEY_MUSIC_PLAYER_STYLE, legacyStyle.name)
                    .apply()
            } catch (_: Exception) {}
        }

        fun isMusicPlaylistAutoBackupEnabledSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MUSIC_PLAYLIST_AUTO_BACKUP, true)
            } catch (_: Exception) {
                true
            }
        }

        fun saveMusicPlaylistAutoBackupEnabledSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MUSIC_PLAYLIST_AUTO_BACKUP, enabled).apply()
            } catch (_: Exception) {}
        }

        fun isMusicPlaylistAutoRestoreEnabledSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MUSIC_PLAYLIST_AUTO_RESTORE, true)
            } catch (_: Exception) {
                true
            }
        }

        fun saveMusicPlaylistAutoRestoreEnabledSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MUSIC_PLAYLIST_AUTO_RESTORE, enabled).apply()
            } catch (_: Exception) {}
        }

        fun isMusicPlaylistAutoRestoreDoneSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MUSIC_PLAYLIST_AUTO_RESTORE_DONE, false)
            } catch (_: Exception) {
                false
            }
        }

        fun markMusicPlaylistAutoRestoreDoneSync(context: Context, done: Boolean = true) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MUSIC_PLAYLIST_AUTO_RESTORE_DONE, done).apply()
            } catch (_: Exception) {}
        }

        fun isMusicCollectionExplicitlyClearedSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MUSIC_COLLECTION_EXPLICITLY_CLEARED, false)
            } catch (_: Exception) {
                false
            }
        }

        fun setMusicCollectionExplicitlyClearedSync(context: Context, cleared: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MUSIC_COLLECTION_EXPLICITLY_CLEARED, cleared).apply()
            } catch (_: Exception) {}
        }

        fun getMusicPlaylistAutoBackupTsSync(context: Context): Long {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getLong(KEY_MUSIC_PLAYLIST_AUTO_BACKUP_TS, 0L)
            } catch (_: Exception) {
                0L
            }
        }

        fun saveMusicPlaylistAutoBackupTsSync(context: Context, timestampMs: Long) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putLong(KEY_MUSIC_PLAYLIST_AUTO_BACKUP_TS, timestampMs).apply()
            } catch (_: Exception) {}
        }

        fun isBrowserBookmarkAutoBackupEnabledSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_BROWSER_BOOKMARK_AUTO_BACKUP, true)
            } catch (_: Exception) {
                true
            }
        }

        fun saveBrowserBookmarkAutoBackupEnabledSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_BROWSER_BOOKMARK_AUTO_BACKUP, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getBrowserBookmarkAutoBackupTsSync(context: Context): Long {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getLong(KEY_BROWSER_BOOKMARK_AUTO_BACKUP_TS, 0L)
            } catch (_: Exception) {
                0L
            }
        }

        fun saveBrowserBookmarkAutoBackupTsSync(context: Context, timestampMs: Long) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putLong(KEY_BROWSER_BOOKMARK_AUTO_BACKUP_TS, timestampMs).apply()
            } catch (_: Exception) {}
        }

        fun isBrowserBookmarkAutoRestoreDoneSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_BROWSER_BOOKMARK_AUTO_RESTORE_DONE, false)
            } catch (_: Exception) {
                false
            }
        }

        fun markBrowserBookmarkAutoRestoreDoneSync(context: Context, done: Boolean = true) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_BROWSER_BOOKMARK_AUTO_RESTORE_DONE, done).apply()
            } catch (_: Exception) {}
        }

        fun isBrowserBookmarksExplicitlyClearedSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_BROWSER_BOOKMARKS_EXPLICITLY_CLEARED, false)
            } catch (_: Exception) {
                false
            }
        }

        fun setBrowserBookmarksExplicitlyClearedSync(context: Context, cleared: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_BROWSER_BOOKMARKS_EXPLICITLY_CLEARED, cleared).apply()
            } catch (_: Exception) {}
        }

        fun isStreamDataSaverEnabledSync(context: Context): Boolean {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_STREAM_DATA_SAVER, false)
            } catch (_: Exception) {
                false
            }
            if (!streamDataSaverInitialized) {
                streamDataSaverInitialized = true
                _streamDataSaverFlow.value = resolved
            }
            return resolved
        }

        fun observeStreamDataSaverEnabled(context: Context): StateFlow<Boolean> {
            if (!streamDataSaverInitialized) {
                isStreamDataSaverEnabledSync(context)
            }
            return _streamDataSaverFlow.asStateFlow()
        }

        fun saveStreamDataSaverEnabledSync(context: Context, enabled: Boolean) {
            streamDataSaverInitialized = true
            _streamDataSaverFlow.value = enabled
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_STREAM_DATA_SAVER, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getRarBufferingModeSync(context: Context): RarBufferingMode {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_RAR_BUFFERING_MODE, RarBufferingMode.AUTO.name)
                RarBufferingMode.entries.firstOrNull { it.name == raw } ?: RarBufferingMode.AUTO
            } catch (_: Exception) {
                RarBufferingMode.AUTO
            }
            if (!rarBufferingModeInitialized) {
                rarBufferingModeInitialized = true
                _rarBufferingModeFlow.value = resolved
            }
            return resolved
        }

        fun observeRarBufferingMode(context: Context): StateFlow<RarBufferingMode> {
            if (!rarBufferingModeInitialized) {
                getRarBufferingModeSync(context)
            }
            return _rarBufferingModeFlow.asStateFlow()
        }

        fun saveRarBufferingModeSync(context: Context, mode: RarBufferingMode) {
            rarBufferingModeInitialized = true
            _rarBufferingModeFlow.value = mode
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_RAR_BUFFERING_MODE, mode.name).apply()
            } catch (_: Exception) {}
        }

        fun getRarRelayManualHostSync(context: Context): String {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getString(KEY_RAR_RELAY_MANUAL_HOST, "")?.trim().orEmpty()
            } catch (_: Exception) {
                ""
            }
            if (!rarRelayManualHostInitialized) {
                rarRelayManualHostInitialized = true
                _rarRelayManualHostFlow.value = resolved
            }
            return resolved
        }

        fun observeRarRelayManualHost(context: Context): StateFlow<String> {
            if (!rarRelayManualHostInitialized) {
                getRarRelayManualHostSync(context)
            }
            return _rarRelayManualHostFlow.asStateFlow()
        }

        fun saveRarRelayManualHostSync(context: Context, host: String) {
            val clean = host.trim()
            rarRelayManualHostInitialized = true
            _rarRelayManualHostFlow.value = clean
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_RAR_RELAY_MANUAL_HOST, clean).apply()
            } catch (_: Exception) {}
        }

        fun getRarRelayPinSync(context: Context): String {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getString(KEY_RAR_RELAY_PIN, "")?.trim().orEmpty()
            } catch (_: Exception) {
                ""
            }
        }

        fun saveRarRelayPinSync(context: Context, pin: String) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_RAR_RELAY_PIN, pin.trim()).apply()
            } catch (_: Exception) {}
        }

        fun isRarInstantStartMkvEnabledSync(context: Context): Boolean {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_RAR_INSTANT_START_MKV, true)
            } catch (_: Exception) {
                true
            }
            if (!rarInstantStartMkvInitialized) {
                rarInstantStartMkvInitialized = true
                _rarInstantStartMkvFlow.value = resolved
            }
            return resolved
        }

        fun observeRarInstantStartMkvEnabled(context: Context): StateFlow<Boolean> {
            if (!rarInstantStartMkvInitialized) {
                isRarInstantStartMkvEnabledSync(context)
            }
            return _rarInstantStartMkvFlow.asStateFlow()
        }

        fun saveRarInstantStartMkvEnabledSync(context: Context, enabled: Boolean) {
            rarInstantStartMkvInitialized = true
            _rarInstantStartMkvFlow.value = enabled
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_RAR_INSTANT_START_MKV, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getRarStreamStrategySync(context: Context): RarStreamStrategy {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_RAR_STREAM_STRATEGY, RarStreamStrategy.STREAMING.name)
                RarStreamStrategy.entries.firstOrNull { it.name == raw } ?: RarStreamStrategy.STREAMING
            } catch (_: Exception) {
                RarStreamStrategy.STREAMING
            }
            if (!rarStreamStrategyInitialized) {
                rarStreamStrategyInitialized = true
                _rarStreamStrategyFlow.value = resolved
            }
            return resolved
        }

        fun observeRarStreamStrategy(context: Context): StateFlow<RarStreamStrategy> {
            if (!rarStreamStrategyInitialized) {
                getRarStreamStrategySync(context)
            }
            return _rarStreamStrategyFlow.asStateFlow()
        }

        fun saveRarStreamStrategySync(context: Context, strategy: RarStreamStrategy) {
            rarStreamStrategyInitialized = true
            _rarStreamStrategyFlow.value = strategy
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_RAR_STREAM_STRATEGY, strategy.name).apply()
            } catch (_: Exception) {}
        }

        fun getPcCastPlayerSync(context: Context): PcCastPlayerPreference {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_PC_CAST_PLAYER, PcCastPlayerPreference.AUTO.name)
                PcCastPlayerPreference.entries.firstOrNull { it.name == raw } ?: PcCastPlayerPreference.AUTO
            } catch (_: Exception) {
                PcCastPlayerPreference.AUTO
            }
        }

        fun savePcCastPlayerSync(context: Context, pref: PcCastPlayerPreference) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_PC_CAST_PLAYER, pref.name).apply()
            } catch (_: Exception) {}
        }

        fun getVideoResumeModeSync(context: Context): VideoResumeMode {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_VIDEO_RESUME_MODE, VideoResumeMode.ASK_PILL.name)
                VideoResumeMode.entries.firstOrNull { it.name == raw } ?: VideoResumeMode.ASK_PILL
            } catch (_: Exception) {
                VideoResumeMode.ASK_PILL
            }
            if (!videoResumeModeInitialized) {
                videoResumeModeInitialized = true
                _videoResumeModeFlow.value = resolved
            }
            return resolved
        }

        fun observeVideoResumeMode(context: Context): StateFlow<VideoResumeMode> {
            if (!videoResumeModeInitialized) {
                getVideoResumeModeSync(context)
            }
            return _videoResumeModeFlow.asStateFlow()
        }

        fun saveVideoResumeModeSync(context: Context, mode: VideoResumeMode) {
            videoResumeModeInitialized = true
            _videoResumeModeFlow.value = mode
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_VIDEO_RESUME_MODE, mode.name).apply()
            } catch (_: Exception) {}
        }

        fun getLivePhotoDownloadModeSync(context: Context): LivePhotoDownloadMode {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_LIVE_PHOTO_DOWNLOAD_MODE, LivePhotoDownloadMode.MOTION_PHOTO.name)
                LivePhotoDownloadMode.entries.firstOrNull { it.name == raw } ?: LivePhotoDownloadMode.MOTION_PHOTO
            } catch (_: Exception) {
                LivePhotoDownloadMode.MOTION_PHOTO
            }
            if (!livePhotoDownloadModeInitialized) {
                livePhotoDownloadModeInitialized = true
                _livePhotoDownloadModeFlow.value = resolved
            }
            return resolved
        }

        fun observeLivePhotoDownloadMode(context: Context): StateFlow<LivePhotoDownloadMode> {
            if (!livePhotoDownloadModeInitialized) {
                getLivePhotoDownloadModeSync(context)
            }
            return _livePhotoDownloadModeFlow.asStateFlow()
        }

        fun saveLivePhotoDownloadModeSync(context: Context, mode: LivePhotoDownloadMode) {
            livePhotoDownloadModeInitialized = true
            _livePhotoDownloadModeFlow.value = mode
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_LIVE_PHOTO_DOWNLOAD_MODE, mode.name).apply()
            } catch (_: Exception) {}
        }

        fun isMotionPhotoLoopEnabledSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MOTION_PHOTO_LOOP, false)
            } catch (_: Exception) {
                false
            }
        }

        fun saveMotionPhotoLoopEnabledSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MOTION_PHOTO_LOOP, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getBrowserSearchEngineSync(context: Context): BrowserSearchEngine {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_BROWSER_SEARCH_ENGINE, BrowserSearchEngine.DUCKDUCKGO.name)
                BrowserSearchEngine.entries.firstOrNull { it.name == raw } ?: BrowserSearchEngine.DUCKDUCKGO
            } catch (_: Exception) {
                BrowserSearchEngine.DUCKDUCKGO
            }
            if (!browserSearchEngineInitialized) {
                browserSearchEngineInitialized = true
                _browserSearchEngineFlow.value = resolved
            }
            return resolved
        }

        fun observeBrowserSearchEngine(context: Context): StateFlow<BrowserSearchEngine> {
            if (!browserSearchEngineInitialized) {
                getBrowserSearchEngineSync(context)
            }
            return _browserSearchEngineFlow.asStateFlow()
        }

        fun saveBrowserSearchEngineSync(context: Context, engine: BrowserSearchEngine) {
            browserSearchEngineInitialized = true
            _browserSearchEngineFlow.value = engine
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_BROWSER_SEARCH_ENGINE, engine.name).apply()
            } catch (_: Exception) {}
        }

        fun getMusicPlayerStyleSync(context: Context): MusicPlayerStyle {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_MUSIC_PLAYER_STYLE, MusicPlayerStyle.SPOTLIGHT.name)
                MusicPlayerStyle.entries.firstOrNull { it.name == raw } ?: MusicPlayerStyle.SPOTLIGHT
            } catch (_: Exception) {
                MusicPlayerStyle.SPOTLIGHT
            }
        }

        fun saveMusicPlayerStyleSync(context: Context, style: MusicPlayerStyle) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_MUSIC_PLAYER_STYLE, style.name).apply()
            } catch (_: Exception) {}
        }

        fun isMusicAnimatedBorderSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_MUSIC_ANIMATED_BORDER, true)
            } catch (_: Exception) {
                true
            }
        }

        fun saveMusicAnimatedBorderSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_MUSIC_ANIMATED_BORDER, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getPlayerSkipDurationMsSync(context: Context): Long {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getLong(KEY_PLAYER_SKIP_DURATION_MS, DEFAULT_PLAYER_SKIP_DURATION_MS)
            } catch (_: Exception) {
                DEFAULT_PLAYER_SKIP_DURATION_MS
            }
        }

        fun savePlayerSkipDurationMsSync(context: Context, durationMs: Long) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putLong(KEY_PLAYER_SKIP_DURATION_MS, durationMs).apply()
            } catch (_: Exception) {
            }
        }

        fun getLastAdblockUpdateTimestampSync(context: Context): Long {
            val resolved = try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getLong(KEY_LAST_ADBLOCK_UPDATE, 0L)
            } catch (_: Exception) {
                0L
            }
            if (!lastAdblockUpdateInitialized) {
                lastAdblockUpdateInitialized = true
                _lastAdblockUpdateTimestampFlow.value = resolved
            }
            return resolved
        }

        fun observeLastAdblockUpdateTimestamp(context: Context): StateFlow<Long> {
            if (!lastAdblockUpdateInitialized) {
                getLastAdblockUpdateTimestampSync(context)
            }
            return _lastAdblockUpdateTimestampFlow.asStateFlow()
        }

        fun saveLastAdblockUpdateTimestampSync(context: Context, timestamp: Long) {
            lastAdblockUpdateInitialized = true
            _lastAdblockUpdateTimestampFlow.value = timestamp
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putLong(KEY_LAST_ADBLOCK_UPDATE, timestamp).apply()
            } catch (_: Exception) {}
        }

        fun isExperimentalDualNetworkSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_EXPERIMENTAL_DUAL_NETWORK, false)
            } catch (_: Exception) {
                false
            }
        }

        fun saveExperimentalDualNetworkSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_EXPERIMENTAL_DUAL_NETWORK, enabled).apply()
            } catch (_: Exception) {}
        }

        fun isAutoDetectClipboardSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_AUTO_DETECT_CLIPBOARD, true)
            } catch (_: Exception) {
                true
            }
        }

        fun saveAutoDetectClipboardSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_AUTO_DETECT_CLIPBOARD, enabled).apply()
            } catch (_: Exception) {}
        }

        fun isGroupByPlatformSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_GROUP_BY_PLATFORM, false)
            } catch (_: Exception) {
                false
            }
        }

        fun saveGroupByPlatformSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_GROUP_BY_PLATFORM, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getMaxConcurrentDownloadsSync(context: Context): Int {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getInt(KEY_MAX_CONCURRENT_DOWNLOADS, DEFAULT_MAX_CONCURRENT_DOWNLOADS).coerceIn(1, 5)
            } catch (_: Exception) {
                DEFAULT_MAX_CONCURRENT_DOWNLOADS
            }
        }

        fun saveMaxConcurrentDownloadsSync(context: Context, max: Int) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putInt(KEY_MAX_CONCURRENT_DOWNLOADS, max.coerceIn(1, 5)).apply()
            } catch (_: Exception) {}
        }

        private const val KEY_DOWNLOAD_THREADS = "download_threads"
        const val DEFAULT_DOWNLOAD_THREADS = 4
        private const val KEY_FILE_NAME_TEMPLATE = "file_name_template"
        const val DEFAULT_FILE_NAME_TEMPLATE = "Suzu_{platform}_{title}_{timestamp}"

        fun getFileNameTemplateSync(context: Context): String {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getString(KEY_FILE_NAME_TEMPLATE, DEFAULT_FILE_NAME_TEMPLATE)
                    ?.takeIf { it.isNotBlank() } ?: DEFAULT_FILE_NAME_TEMPLATE
            } catch (_: Exception) {
                DEFAULT_FILE_NAME_TEMPLATE
            }
        }

        fun saveFileNameTemplateSync(context: Context, template: String) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_FILE_NAME_TEMPLATE, template.trim()).apply()
            } catch (_: Exception) {}
        }

        fun getDownloadThreadsSync(context: Context): Int {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val threads = prefs.getInt(KEY_DOWNLOAD_THREADS, DEFAULT_DOWNLOAD_THREADS)
                if (threads in listOf(1, 2, 4, 8, 16)) threads else DEFAULT_DOWNLOAD_THREADS
            } catch (_: Exception) {
                DEFAULT_DOWNLOAD_THREADS
            }
        }

        fun saveDownloadThreadsSync(context: Context, threads: Int) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val valid = if (threads in listOf(1, 2, 4, 8, 16)) threads else DEFAULT_DOWNLOAD_THREADS
                prefs.edit().putInt(KEY_DOWNLOAD_THREADS, valid).apply()
            } catch (_: Exception) {}
        }

        fun getNetworkConfigSync(context: Context): NetworkConfig {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val dohMode = DohMode.fromName(prefs.getString(KEY_DOH_MODE, DohMode.CLOUDFLARE.name))
                val customDoh = prefs.getString(KEY_CUSTOM_DOH_URL, "").orEmpty()
                val proxyType = AppProxyType.fromName(prefs.getString(KEY_PROXY_TYPE, null))
                val proxyHost = prefs.getString(KEY_PROXY_HOST, "127.0.0.1").orEmpty().ifBlank { "127.0.0.1" }
                val proxyPort = prefs.getInt(KEY_PROXY_PORT, 9050)
                val proxyAuth = prefs.getBoolean(KEY_PROXY_AUTH_ENABLED, false)
                val proxyUser = prefs.getString(KEY_PROXY_USERNAME, "").orEmpty()
                val rawProxyPass = prefs.getString(KEY_PROXY_PASSWORD, "").orEmpty()
                val passResult = SecureCryptoHelper.decrypt(rawProxyPass)
                val proxyPass = passResult.plaintext
                if (passResult.needsMigration && proxyPass.isNotEmpty()) {
                    val encrypted = SecureCryptoHelper.encrypt(proxyPass)
                    if (encrypted != rawProxyPass) {
                        prefs.edit().putString(KEY_PROXY_PASSWORD, encrypted).apply()
                    }
                }
                val speedLimit = prefs.getLong(KEY_SPEED_LIMIT_BYTES, 0L)
                val customCobaltUrl = prefs.getString(KEY_CUSTOM_COBALT_URL, "").orEmpty()
                val rawCobaltApiKey = prefs.getString(KEY_CUSTOM_COBALT_API_KEY, "").orEmpty()
                val cobaltKeyResult = SecureCryptoHelper.decrypt(rawCobaltApiKey)
                val customCobaltApiKey = cobaltKeyResult.plaintext
                if (cobaltKeyResult.needsMigration && customCobaltApiKey.isNotEmpty()) {
                    val encrypted = SecureCryptoHelper.encrypt(customCobaltApiKey)
                    if (encrypted != rawCobaltApiKey) {
                        prefs.edit().putString(KEY_CUSTOM_COBALT_API_KEY, encrypted).apply()
                    }
                }
                val customInvidiousUrl = prefs.getString(KEY_CUSTOM_INVIDIOUS_URL, "").orEmpty()
                NetworkConfig(
                    dohMode = dohMode,
                    customDohUrl = customDoh,
                    proxyType = proxyType,
                    proxyHost = proxyHost,
                    proxyPort = proxyPort,
                    proxyAuthEnabled = proxyAuth,
                    proxyUsername = proxyUser,
                    proxyPassword = proxyPass,
                    speedLimitBytesPerSec = speedLimit,
                    customCobaltUrl = customCobaltUrl,
                    customCobaltApiKey = customCobaltApiKey,
                    customInvidiousUrl = customInvidiousUrl,
                )
            } catch (_: Exception) {
                NetworkConfig()
            }
        }

        fun saveNetworkConfigSync(context: Context, config: NetworkConfig) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit()
                    .putString(KEY_DOH_MODE, config.dohMode.name)
                    .putString(KEY_CUSTOM_DOH_URL, config.customDohUrl)
                    .putString(KEY_PROXY_TYPE, config.proxyType.name)
                    .putString(KEY_PROXY_HOST, config.proxyHost)
                    .putInt(KEY_PROXY_PORT, config.proxyPort)
                    .putBoolean(KEY_PROXY_AUTH_ENABLED, config.proxyAuthEnabled)
                    .putString(KEY_PROXY_USERNAME, config.proxyUsername)
                    .putString(
                        KEY_PROXY_PASSWORD,
                        if (config.proxyPassword.isEmpty()) "" else SecureCryptoHelper.encrypt(config.proxyPassword),
                    )
                    .putLong(KEY_SPEED_LIMIT_BYTES, config.speedLimitBytesPerSec)
                    .putString(KEY_CUSTOM_COBALT_URL, config.customCobaltUrl.trim())
                    .putString(
                        KEY_CUSTOM_COBALT_API_KEY,
                        if (config.customCobaltApiKey.isEmpty()) "" else SecureCryptoHelper.encrypt(config.customCobaltApiKey),
                    )
                    .putString(KEY_CUSTOM_INVIDIOUS_URL, config.customInvidiousUrl.trim())
                    .apply()
            } catch (_: Exception) {}
        }

        fun isHistoryExplicitlyClearedSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_HISTORY_CLEARED, false)
            } catch (_: Exception) {
                false
            }
        }

        fun setHistoryExplicitlyClearedSync(context: Context, cleared: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_HISTORY_CLEARED, cleared).apply()
            } catch (_: Exception) {}
        }

        fun hasCompletedInitialScanSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_INITIAL_STORAGE_SCAN_DONE, false)
            } catch (_: Exception) {
                false
            }
        }

        fun setInitialScanDoneSync(context: Context, done: Boolean = true) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_INITIAL_STORAGE_SCAN_DONE, done).apply()
            } catch (_: Exception) {}
        }

        fun getThemeModeSync(context: Context): AppThemeMode {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val modeName = prefs.getString(KEY_THEME_MODE, null)
                if (modeName.isNullOrBlank()) {
                    AppThemeMode.SYSTEM
                } else {
                    AppThemeMode.valueOf(modeName)
                }
            } catch (_: Exception) {
                AppThemeMode.SYSTEM
            }
        }

        fun saveThemeModeSync(context: Context, mode: AppThemeMode) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
            } catch (_: Exception) {}
        }

        fun getAppLanguageSync(context: Context): AppLanguage {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val code = prefs.getString(KEY_APP_LANG, null)
                AppLanguage.fromCode(code)
            } catch (_: Exception) {
                AppLanguage.SYSTEM
            }
        }

        fun saveAppLanguageSync(context: Context, language: AppLanguage) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_APP_LANG, language.code).commit()
            } catch (_: Exception) {}
        }

        fun getDownloadOnlyWifiSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_DOWNLOAD_ONLY_WIFI, false)
            } catch (_: Exception) {
                false
            }
        }

        fun saveDownloadOnlyWifiSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_DOWNLOAD_ONLY_WIFI, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getCustomDownloadFolderUriSync(context: Context): String? {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getString(KEY_CUSTOM_DOWNLOAD_FOLDER, null)?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }

        fun saveCustomDownloadFolderUriSync(context: Context, uriString: String?) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                if (uriString.isNullOrBlank()) {
                    prefs.edit().remove(KEY_CUSTOM_DOWNLOAD_FOLDER).apply()
                } else {
                    prefs.edit().putString(KEY_CUSTOM_DOWNLOAD_FOLDER, uriString).apply()
                }
            } catch (_: Exception) {}
        }

        /**
         * Menerjemahkan URI pohon dokumen (tree URI) SAF ke label path yang ramah dibaca pengguna.
         */
        fun getReadablePathFromTreeUri(treeUriString: String?): String? {
            if (treeUriString.isNullOrBlank()) return null
            return try {
                val uri = android.net.Uri.parse(treeUriString)
                val docId = android.provider.DocumentsContract.getTreeDocumentId(uri)
                if (docId.startsWith("primary:")) {
                    "Internal: /" + docId.removePrefix("primary:")
                } else if (docId.contains(":")) {
                    val parts = docId.split(":", limit = 2)
                    "SD Card (${parts[0]}): /${parts.getOrElse(1) { "" }}"
                } else {
                    docId
                }
            } catch (_: Exception) {
                // Fallback cerdas saat DocumentsContract tidak termock (seperti di local JVM Unit Test)
                try {
                    val decoded = java.net.URLDecoder.decode(treeUriString, "UTF-8")
                    val rawTarget = decoded.substringAfter("/tree/").substringBefore('?')
                    if (rawTarget.startsWith("primary:")) {
                        "Internal: /" + rawTarget.removePrefix("primary:")
                    } else if (rawTarget.contains(":")) {
                        val parts = rawTarget.split(":", limit = 2)
                        "SD Card (${parts[0]}): /${parts.getOrElse(1) { "" }}"
                    } else {
                        rawTarget.ifBlank { treeUriString }
                    }
                } catch (_: Exception) {
                    treeUriString
                }
            }
        }
    }

    private object PreferencesKeys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val STANDBY_NOTIFICATION = booleanPreferencesKey("standby_notification")
        val AUTO_DETECT_CLIPBOARD = booleanPreferencesKey("auto_detect_clipboard")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val HISTORY_VIEW_MODE = stringPreferencesKey("history_view_mode")
        val HISTORY_SORT_MODE = stringPreferencesKey("history_sort_mode")
        val DOWNLOAD_ONLY_WIFI = booleanPreferencesKey("download_only_wifi")
        val CUSTOM_DOWNLOAD_FOLDER_URI = stringPreferencesKey("custom_download_folder_uri")
        val DOH_MODE = stringPreferencesKey("doh_mode")
        val CUSTOM_DOH_URL = stringPreferencesKey("custom_doh_url")
        val PROXY_TYPE = stringPreferencesKey("proxy_type")
        val PROXY_HOST = stringPreferencesKey("proxy_host")
        val PROXY_PORT = intPreferencesKey("proxy_port")
        val PROXY_AUTH_ENABLED = booleanPreferencesKey("proxy_auth_enabled")
        val PROXY_USERNAME = stringPreferencesKey("proxy_username")
        val PROXY_PASSWORD = stringPreferencesKey("proxy_password")
        val SPEED_LIMIT_BYTES = longPreferencesKey("speed_limit_bytes")
        val CUSTOM_COBALT_URL = stringPreferencesKey("custom_cobalt_url")
        val CUSTOM_COBALT_API_KEY = stringPreferencesKey("custom_cobalt_api_key")
        val CUSTOM_INVIDIOUS_URL = stringPreferencesKey("custom_invidious_url")
        val MAX_CONCURRENT_DOWNLOADS = intPreferencesKey("max_concurrent_downloads")
        val DOWNLOAD_THREADS = intPreferencesKey("download_threads")
        val GROUP_BY_PLATFORM = booleanPreferencesKey("group_by_platform")
        val FILE_NAME_TEMPLATE = stringPreferencesKey("file_name_template")
        val EXPERIMENTAL_DUAL_NETWORK = booleanPreferencesKey("experimental_dual_network")
        val PLAYER_SKIP_DURATION_MS = longPreferencesKey("player_skip_duration_ms")
    }

    val themeMode: Flow<AppThemeMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val modeName = preferences[PreferencesKeys.THEME_MODE]
                ?: context?.let { getThemeModeSync(it).name }
                ?: AppThemeMode.SYSTEM.name
            try {
                AppThemeMode.valueOf(modeName)
            } catch (e: IllegalArgumentException) {
                AppThemeMode.SYSTEM
            }
        }

    val standbyNotificationEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.STANDBY_NOTIFICATION] ?: true
        }

    val autoDetectClipboardEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.AUTO_DETECT_CLIPBOARD]
                ?: context?.let { isAutoDetectClipboardSync(it) }
                ?: true
        }

    val appLanguage: Flow<AppLanguage> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val langCode = preferences[PreferencesKeys.APP_LANGUAGE]
                ?: context?.let { getAppLanguageSync(it).code }
            AppLanguage.fromCode(langCode)
        }

    val historyViewMode: Flow<HistoryViewMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val modeName = preferences[PreferencesKeys.HISTORY_VIEW_MODE] ?: HistoryViewMode.GRID.name
            try {
                HistoryViewMode.valueOf(modeName)
            } catch (_: Exception) {
                HistoryViewMode.GRID
            }
        }

    val historySortMode: Flow<HistorySortMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val modeName = preferences[PreferencesKeys.HISTORY_SORT_MODE] ?: HistorySortMode.NEWEST.name
            try {
                HistorySortMode.valueOf(modeName)
            } catch (_: Exception) {
                HistorySortMode.NEWEST
            }
        }

    val downloadOnlyWifi: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.DOWNLOAD_ONLY_WIFI] ?: false
        }

    val customDownloadFolderUri: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.CUSTOM_DOWNLOAD_FOLDER_URI]
                ?: context?.let { getCustomDownloadFolderUriSync(it) }
        }

    suspend fun setCustomDownloadFolderUri(uriString: String?) {
        context?.let { saveCustomDownloadFolderUriSync(it, uriString) }
        dataStore.edit { preferences ->
            if (uriString.isNullOrBlank()) {
                preferences.remove(PreferencesKeys.CUSTOM_DOWNLOAD_FOLDER_URI)
            } else {
                preferences[PreferencesKeys.CUSTOM_DOWNLOAD_FOLDER_URI] = uriString
            }
        }
    }

    suspend fun setDownloadOnlyWifi(enabled: Boolean) {
        context?.let { saveDownloadOnlyWifiSync(it, enabled) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.DOWNLOAD_ONLY_WIFI] = enabled
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context?.let { saveThemeModeSync(it, mode) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME_MODE] = mode.name
        }
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        context?.let { saveAppLanguageSync(it, language) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.APP_LANGUAGE] = language.code
        }
    }

    suspend fun setStandbyNotificationEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.STANDBY_NOTIFICATION] = enabled
        }
    }

    suspend fun setAutoDetectClipboardEnabled(enabled: Boolean) {
        context?.let { saveAutoDetectClipboardSync(it, enabled) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.AUTO_DETECT_CLIPBOARD] = enabled
        }
    }

    suspend fun setHistoryViewMode(mode: HistoryViewMode) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.HISTORY_VIEW_MODE] = mode.name
        }
    }

    suspend fun setHistorySortMode(mode: HistorySortMode) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.HISTORY_SORT_MODE] = mode.name
        }
    }

    val networkConfig: Flow<NetworkConfig> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val sync = context?.let { getNetworkConfigSync(it) } ?: NetworkConfig()
            val dohModeName = preferences[PreferencesKeys.DOH_MODE] ?: sync.dohMode.name
            val customDoh = preferences[PreferencesKeys.CUSTOM_DOH_URL] ?: sync.customDohUrl
            val proxyTypeName = preferences[PreferencesKeys.PROXY_TYPE] ?: sync.proxyType.name
            val proxyHost = preferences[PreferencesKeys.PROXY_HOST] ?: sync.proxyHost
            val proxyPort = preferences[PreferencesKeys.PROXY_PORT] ?: sync.proxyPort
            val proxyAuth = preferences[PreferencesKeys.PROXY_AUTH_ENABLED] ?: sync.proxyAuthEnabled
            val proxyUser = preferences[PreferencesKeys.PROXY_USERNAME] ?: sync.proxyUsername
            val rawDsPass = preferences[PreferencesKeys.PROXY_PASSWORD]
            val proxyPass = if (rawDsPass != null) {
                SecureCryptoHelper.decrypt(rawDsPass).plaintext
            } else {
                sync.proxyPassword
            }
            val speedLimit = preferences[PreferencesKeys.SPEED_LIMIT_BYTES] ?: sync.speedLimitBytesPerSec
            val customCobaltUrl = preferences[PreferencesKeys.CUSTOM_COBALT_URL] ?: sync.customCobaltUrl
            val rawDsCobaltKey = preferences[PreferencesKeys.CUSTOM_COBALT_API_KEY]
            val customCobaltApiKey = if (rawDsCobaltKey != null) {
                SecureCryptoHelper.decrypt(rawDsCobaltKey).plaintext
            } else {
                sync.customCobaltApiKey
            }
            val customInvidiousUrl = preferences[PreferencesKeys.CUSTOM_INVIDIOUS_URL] ?: sync.customInvidiousUrl

            NetworkConfig(
                dohMode = DohMode.fromName(dohModeName),
                customDohUrl = customDoh,
                proxyType = AppProxyType.fromName(proxyTypeName),
                proxyHost = proxyHost,
                proxyPort = proxyPort,
                proxyAuthEnabled = proxyAuth,
                proxyUsername = proxyUser,
                proxyPassword = proxyPass,
                speedLimitBytesPerSec = speedLimit,
                customCobaltUrl = customCobaltUrl,
                customCobaltApiKey = customCobaltApiKey,
                customInvidiousUrl = customInvidiousUrl,
            )
        }

    suspend fun setNetworkConfig(config: NetworkConfig) {
        context?.let { saveNetworkConfigSync(it, config) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.DOH_MODE] = config.dohMode.name
            preferences[PreferencesKeys.CUSTOM_DOH_URL] = config.customDohUrl
            preferences[PreferencesKeys.PROXY_TYPE] = config.proxyType.name
            preferences[PreferencesKeys.PROXY_HOST] = config.proxyHost
            preferences[PreferencesKeys.PROXY_PORT] = config.proxyPort
            preferences[PreferencesKeys.PROXY_AUTH_ENABLED] = config.proxyAuthEnabled
            preferences[PreferencesKeys.PROXY_USERNAME] = config.proxyUsername
            preferences[PreferencesKeys.PROXY_PASSWORD] = if (config.proxyPassword.isEmpty()) {
                ""
            } else {
                SecureCryptoHelper.encrypt(config.proxyPassword)
            }
            preferences[PreferencesKeys.SPEED_LIMIT_BYTES] = config.speedLimitBytesPerSec
            preferences[PreferencesKeys.CUSTOM_COBALT_URL] = config.customCobaltUrl.trim()
            preferences[PreferencesKeys.CUSTOM_COBALT_API_KEY] = if (config.customCobaltApiKey.isEmpty()) {
                ""
            } else {
                SecureCryptoHelper.encrypt(config.customCobaltApiKey)
            }
            preferences[PreferencesKeys.CUSTOM_INVIDIOUS_URL] = config.customInvidiousUrl.trim()
        }
        NetworkClientProvider.applyConfig(config)
    }

    /**
     * Memastikan password proxy plaintext lama di DataStore ikut dimigrasikan ke bentuk terenkripsi.
     */
    suspend fun migrateSensitivePreferencesIfNeeded() {
        dataStore.edit { preferences ->
            val rawPass = preferences[PreferencesKeys.PROXY_PASSWORD]
            if (!rawPass.isNullOrEmpty() && !SecureCryptoHelper.isEncrypted(rawPass)) {
                val encrypted = SecureCryptoHelper.encrypt(rawPass)
                if (encrypted != rawPass) {
                    preferences[PreferencesKeys.PROXY_PASSWORD] = encrypted
                }
            }
            val rawCobaltKey = preferences[PreferencesKeys.CUSTOM_COBALT_API_KEY]
            if (!rawCobaltKey.isNullOrEmpty() && !SecureCryptoHelper.isEncrypted(rawCobaltKey)) {
                val encrypted = SecureCryptoHelper.encrypt(rawCobaltKey)
                if (encrypted != rawCobaltKey) {
                    preferences[PreferencesKeys.CUSTOM_COBALT_API_KEY] = encrypted
                }
            }
        }
    }

    val maxConcurrentDownloads: Flow<Int> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.MAX_CONCURRENT_DOWNLOADS]
                ?: (context?.let { getMaxConcurrentDownloadsSync(it) } ?: DEFAULT_MAX_CONCURRENT_DOWNLOADS)
        }

    suspend fun setMaxConcurrentDownloads(max: Int) {
        val clamped = max.coerceIn(1, 5)
        context?.let { saveMaxConcurrentDownloadsSync(it, clamped) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.MAX_CONCURRENT_DOWNLOADS] = clamped
        }
    }

    val downloadThreads: Flow<Int> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val value = preferences[PreferencesKeys.DOWNLOAD_THREADS]
                ?: (context?.let { getDownloadThreadsSync(it) } ?: DEFAULT_DOWNLOAD_THREADS)
            if (value in listOf(1, 2, 4, 8, 16)) value else DEFAULT_DOWNLOAD_THREADS
        }

    suspend fun setDownloadThreads(threads: Int) {
        val valid = if (threads in listOf(1, 2, 4, 8, 16)) threads else DEFAULT_DOWNLOAD_THREADS
        context?.let { saveDownloadThreadsSync(it, valid) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.DOWNLOAD_THREADS] = valid
        }
    }

    val groupByPlatform: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.GROUP_BY_PLATFORM]
                ?: (context?.let { isGroupByPlatformSync(it) } ?: false)
        }

    suspend fun setGroupByPlatform(enabled: Boolean) {
        context?.let { saveGroupByPlatformSync(it, enabled) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.GROUP_BY_PLATFORM] = enabled
        }
    }

    val fileNameTemplate: Flow<String> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.FILE_NAME_TEMPLATE]
                ?: (context?.let { getFileNameTemplateSync(it) } ?: DEFAULT_FILE_NAME_TEMPLATE)
        }

    suspend fun setFileNameTemplate(template: String) {
        val sanitized = template.trim().ifBlank { DEFAULT_FILE_NAME_TEMPLATE }
        context?.let { saveFileNameTemplateSync(it, sanitized) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FILE_NAME_TEMPLATE] = sanitized
        }
    }

    val experimentalDualNetwork: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.EXPERIMENTAL_DUAL_NETWORK]
                ?: (context?.let { isExperimentalDualNetworkSync(it) } ?: false)
        }

    suspend fun setExperimentalDualNetwork(enabled: Boolean) {
        context?.let { saveExperimentalDualNetworkSync(it, enabled) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.EXPERIMENTAL_DUAL_NETWORK] = enabled
        }
    }

    val playerSkipDurationMs: Flow<Long> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.PLAYER_SKIP_DURATION_MS]
                ?: (context?.let { getPlayerSkipDurationMsSync(it) } ?: DEFAULT_PLAYER_SKIP_DURATION_MS)
        }

    suspend fun setPlayerSkipDurationMs(durationMs: Long) {
        context?.let { savePlayerSkipDurationMsSync(it, durationMs) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PLAYER_SKIP_DURATION_MS] = durationMs
        }
    }
}
