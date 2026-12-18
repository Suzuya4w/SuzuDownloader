package com.suzu.downloader.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import com.suzu.downloader.data.preferences.MusicVisualPerformanceMode
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import java.util.Locale

enum class MusicVisualPerformanceTier {
    HIGH,
    BALANCED,
    LOW_END,
}

@Immutable
data class MusicVisualPerformanceProfile(
    val effectiveTier: MusicVisualPerformanceTier,
    val enableRealtimeBlur: Boolean,
    val pauseBackgroundAnimationsOnOverlay: Boolean,
    val spectrumMinFrameIntervalNanos: Long,
    val discRotationMinFrameIntervalNanos: Long,
    val enableAnimatedQueueBorderMotion: Boolean,
    val queueBorderMinFrameIntervalNanos: Long,
    val enableStyleMorphSizeTransform: Boolean,
)

/**
 * Deteksi perangkat & pemetaan profil visual Smart Music agar perangkat flagship tetap
 * menikmati efek maksimal (60+ FPS, blur, animasi tidak dijeda), sementara perangkat
 * entry-level seperti Snapdragon 662 / Adreno 610 (termasuk varian 6 GB RAM) tetap responsif.
 */
object DevicePerformanceUtils {
    private const val LOW_RAM_THRESHOLD_BYTES = 4_300_000_000L // <= ~4 GB RAM
    private const val MID_RAM_THRESHOLD_BYTES = 6_500_000_000L // <= ~6 GB RAM

    private val ENTRY_LEVEL_SOC_OR_BOARD_TOKENS = listOf(
        "sm6115", // Snapdragon 662 (Poco M3, Redmi 9T, dll.)
        "bengal", // Board Snapdragon 662 / 460
        "sm4250", // Snapdragon 460
        "sm4350", // Snapdragon 480
        "sm6225", // Snapdragon 680 / 685 (Adreno 610)
        "khaje",  // Board Snapdragon 680
        "trinket", // Board Snapdragon 665
        "scuba",  // Board Snapdragon 215 / QM215
        "sdm439",
        "sdm450",
        "sdm632",
        "mt6761",
        "mt6762",
        "mt6765", // Helio P35 / G35
        "mt6768", // Helio G80 / G85
        "mt6769", // Helio G70 / G80 / G85
        "sc9863",
        "ums9230", // Unisoc T606 / T612
        "t606",
        "t610",
        "t612",
        "exynos850",
    )

    @Volatile
    private var cachedAutoTier: MusicVisualPerformanceTier? = null

    internal fun detectTierFromSignals(
        isLowRamDevice: Boolean,
        totalMemBytes: Long,
        socModel: String,
        board: String,
        hardware: String,
        sdkInt: Int,
        mediaPerformanceClass: Int,
    ): MusicVisualPerformanceTier {
        if (isLowRamDevice) return MusicVisualPerformanceTier.LOW_END
        if (totalMemBytes in 1L..LOW_RAM_THRESHOLD_BYTES) return MusicVisualPerformanceTier.LOW_END

        val combined = "$socModel $board $hardware".lowercase(Locale.ROOT)
        if (ENTRY_LEVEL_SOC_OR_BOARD_TOKENS.any { token -> combined.contains(token) }) {
            return MusicVisualPerformanceTier.LOW_END
        }

        if (sdkInt >= Build.VERSION_CODES.S &&
            totalMemBytes in 1L..MID_RAM_THRESHOLD_BYTES &&
            mediaPerformanceClass <= 0
        ) {
            return MusicVisualPerformanceTier.BALANCED
        }

        return MusicVisualPerformanceTier.HIGH
    }

    fun detectAutoTier(context: Context): MusicVisualPerformanceTier {
        cachedAutoTier?.let { return it }
        val result = runCatching {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val isLowRam = am?.isLowRamDevice == true
            val totalMem = if (am != null) {
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                memInfo.totalMem
            } else {
                0L
            }
            val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.orEmpty()
            } else {
                ""
            }
            val perfClass = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.VERSION.MEDIA_PERFORMANCE_CLASS
            } else {
                0
            }
            detectTierFromSignals(
                isLowRamDevice = isLowRam,
                totalMemBytes = totalMem,
                socModel = socModel,
                board = Build.BOARD.orEmpty(),
                hardware = Build.HARDWARE.orEmpty(),
                sdkInt = Build.VERSION.SDK_INT,
                mediaPerformanceClass = perfClass,
            )
        }.getOrDefault(MusicVisualPerformanceTier.HIGH)
        cachedAutoTier = result
        return result
    }

    fun profileForTier(
        tier: MusicVisualPerformanceTier,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): MusicVisualPerformanceProfile = when (tier) {
        MusicVisualPerformanceTier.HIGH -> MusicVisualPerformanceProfile(
            effectiveTier = MusicVisualPerformanceTier.HIGH,
            enableRealtimeBlur = sdkInt >= Build.VERSION_CODES.S,
            pauseBackgroundAnimationsOnOverlay = false,
            spectrumMinFrameIntervalNanos = 16_000_000L, // ~60 FPS
            discRotationMinFrameIntervalNanos = 0L,      // Full VSync (60/90/120 FPS)
            enableAnimatedQueueBorderMotion = true,
            queueBorderMinFrameIntervalNanos = 16_000_000L,
            enableStyleMorphSizeTransform = true,
        )

        MusicVisualPerformanceTier.BALANCED -> MusicVisualPerformanceProfile(
            effectiveTier = MusicVisualPerformanceTier.BALANCED,
            enableRealtimeBlur = false,
            pauseBackgroundAnimationsOnOverlay = true,
            spectrumMinFrameIntervalNanos = 24_000_000L, // ~40 FPS
            discRotationMinFrameIntervalNanos = 20_000_000L, // ~50 FPS
            enableAnimatedQueueBorderMotion = true,
            queueBorderMinFrameIntervalNanos = 32_000_000L, // ~30 FPS
            enableStyleMorphSizeTransform = false,
        )

        MusicVisualPerformanceTier.LOW_END -> MusicVisualPerformanceProfile(
            effectiveTier = MusicVisualPerformanceTier.LOW_END,
            enableRealtimeBlur = false,
            pauseBackgroundAnimationsOnOverlay = true,
            spectrumMinFrameIntervalNanos = 33_000_000L, // ~30 FPS
            discRotationMinFrameIntervalNanos = 33_000_000L, // ~30 FPS
            enableAnimatedQueueBorderMotion = false,
            queueBorderMinFrameIntervalNanos = 50_000_000L,
            enableStyleMorphSizeTransform = false,
        )
    }

    fun resolveMusicVisualPerformanceProfile(
        context: Context,
        mode: MusicVisualPerformanceMode = UserPreferencesRepository.getMusicVisualPerformanceModeSync(context),
    ): MusicVisualPerformanceProfile {
        val tier = when (mode) {
            MusicVisualPerformanceMode.AUTO -> detectAutoTier(context)
            MusicVisualPerformanceMode.HIGH -> MusicVisualPerformanceTier.HIGH
            MusicVisualPerformanceMode.BALANCED -> MusicVisualPerformanceTier.BALANCED
            MusicVisualPerformanceMode.LOW_END -> MusicVisualPerformanceTier.LOW_END
        }
        return profileForTier(tier)
    }

    fun isLowEndDevice(context: Context): Boolean =
        detectAutoTier(context) == MusicVisualPerformanceTier.LOW_END

    /**
     * RenderEffect blur (`Modifier.blur`) mengikuti profil visual aktif.
     */
    fun shouldEnableRealtimeBlur(context: Context): Boolean =
        resolveMusicVisualPerformanceProfile(context).enableRealtimeBlur

    /**
     * Interval minimum antar-frame draw untuk visualizer spektrum audio.
     */
    fun spectrumMinFrameIntervalNanos(context: Context): Long =
        resolveMusicVisualPerformanceProfile(context).spectrumMinFrameIntervalNanos
}
