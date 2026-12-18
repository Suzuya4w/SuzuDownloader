package com.suzu.downloader.data.model

import androidx.compose.runtime.Immutable
import org.json.JSONObject

enum class PlayerCoverModule {
    SQUARE,
    CD_JEWEL_CASE,
    VINYL_DISC,
    MINIMAL,
}

enum class PlayerBackdropModule {
    BLURRED_COVER,
    ADAPTIVE_TINT,
    CD_DECK,
    SOLID_COLOR,
    THEME_SURFACE,
}

enum class PlayerAccentModule {
    APP_THEME,
    ADAPTIVE_COVER,
    CUSTOM_COLOR,
}

enum class PlayerCornerStyle(val radiusDp: Int) {
    ROUNDED(22),
    SOFT(14),
    SHARP(8),
}

enum class PlayerVisualPreset {
    SPOTLIGHT,
    CD_JEWEL_CASE,
    VINYL_ADAPTIVE,
    COMPACT,
    AMOLED_MINIMAL,
    SOFT_DAYLIGHT,
}

/**
 * Konfigurasi tampilan modular untuk pemutar Smart Music & Radio (NowPlayingCard,
 * SpotlightFocusOverlay, DynamicIslandPlayerContainer, dan DynamicIslandMiniPlayer).
 */
@Immutable
data class MusicPlayerVisualConfig(
    val coverModule: PlayerCoverModule = PlayerCoverModule.SQUARE,
    val backdropModule: PlayerBackdropModule = PlayerBackdropModule.BLURRED_COVER,
    val backdropColorArgb: Long = DEFAULT_BACKDROP_COLOR_ARGB,
    val backdropGradientEnabled: Boolean = true,
    val accentModule: PlayerAccentModule = PlayerAccentModule.APP_THEME,
    val customAccentArgb: Long = DEFAULT_ACCENT_COLOR_ARGB,
    val compactLayout: Boolean = false,
    val cornerStyle: PlayerCornerStyle = PlayerCornerStyle.ROUNDED,
) {
    val usesSpinningDisc: Boolean
        get() = coverModule == PlayerCoverModule.CD_JEWEL_CASE || coverModule == PlayerCoverModule.VINYL_DISC

    fun matchesPreset(preset: PlayerVisualPreset): Boolean {
        val target = fromPreset(preset)
        return coverModule == target.coverModule &&
            backdropModule == target.backdropModule &&
            accentModule == target.accentModule &&
            compactLayout == target.compactLayout &&
            (backdropModule != PlayerBackdropModule.SOLID_COLOR ||
                (backdropColorArgb == target.backdropColorArgb &&
                    backdropGradientEnabled == target.backdropGradientEnabled)) &&
            (accentModule != PlayerAccentModule.CUSTOM_COLOR ||
                customAccentArgb == target.customAccentArgb)
    }

    fun toJsonString(): String {
        return JSONObject().apply {
            put("cover", coverModule.name)
            put("backdrop", backdropModule.name)
            put("backdropColor", backdropColorArgb)
            put("backdropGradient", backdropGradientEnabled)
            put("accent", accentModule.name)
            put("accentColor", customAccentArgb)
            put("compact", compactLayout)
            put("corner", cornerStyle.name)
        }.toString()
    }

    companion object {
        const val DEFAULT_BACKDROP_COLOR_ARGB: Long = 0xFF151821L
        const val DEFAULT_ACCENT_COLOR_ARGB: Long = 0xFF7C4DFFL

        val CURATED_BACKDROP_SWATCHES: List<Long> = listOf(
            0xFF000000L, // Pure AMOLED Black
            0xFF141824L, // Midnight Navy
            0xFF1B1528L, // Deep Plum
            0xFF0F2220L, // Deep Emerald
            0xFF281219L, // Burgundy Wine
            0xFF231A14L, // Warm Espresso
            0xFF102235L, // Deep Ocean
            0xFF20252EL, // Graphite Slate
            0xFFF3EFE8L, // Soft Daylight Cream
            0xFFEAF1F8L, // Ice Mist
            0xFFF5EAEFL, // Rose Quartz
            0xFFEAF4ECL, // Soft Mint
        )

        val CURATED_ACCENT_SWATCHES: List<Long> = listOf(
            0xFF7C4DFFL, // Electric Violet
            0xFF38BDF8L, // Sky Cyan
            0xFF10B981L, // Emerald Mint
            0xFFF43F5EL, // Coral Rose
            0xFFF59E0BL, // Warm Amber
            0xFFEC4899L, // Magenta Pink
            0xFF6366F1L, // Indigo
            0xFF14B8A6L, // Teal
            0xFFEF4444L, // Crimson Red
            0xFFEAB308L, // Golden Sun
        )

        fun fromPreset(preset: PlayerVisualPreset): MusicPlayerVisualConfig = when (preset) {
            PlayerVisualPreset.SPOTLIGHT -> MusicPlayerVisualConfig(
                coverModule = PlayerCoverModule.SQUARE,
                backdropModule = PlayerBackdropModule.BLURRED_COVER,
                accentModule = PlayerAccentModule.APP_THEME,
                compactLayout = false,
                cornerStyle = PlayerCornerStyle.ROUNDED,
            )

            PlayerVisualPreset.CD_JEWEL_CASE -> MusicPlayerVisualConfig(
                coverModule = PlayerCoverModule.CD_JEWEL_CASE,
                backdropModule = PlayerBackdropModule.CD_DECK,
                accentModule = PlayerAccentModule.APP_THEME,
                compactLayout = false,
                cornerStyle = PlayerCornerStyle.ROUNDED,
            )

            PlayerVisualPreset.VINYL_ADAPTIVE -> MusicPlayerVisualConfig(
                coverModule = PlayerCoverModule.VINYL_DISC,
                backdropModule = PlayerBackdropModule.ADAPTIVE_TINT,
                accentModule = PlayerAccentModule.ADAPTIVE_COVER,
                compactLayout = false,
                cornerStyle = PlayerCornerStyle.ROUNDED,
            )

            PlayerVisualPreset.COMPACT -> MusicPlayerVisualConfig(
                coverModule = PlayerCoverModule.SQUARE,
                backdropModule = PlayerBackdropModule.THEME_SURFACE,
                accentModule = PlayerAccentModule.APP_THEME,
                compactLayout = true,
                cornerStyle = PlayerCornerStyle.SOFT,
            )

            PlayerVisualPreset.AMOLED_MINIMAL -> MusicPlayerVisualConfig(
                coverModule = PlayerCoverModule.VINYL_DISC,
                backdropModule = PlayerBackdropModule.SOLID_COLOR,
                backdropColorArgb = 0xFF000000L,
                backdropGradientEnabled = false,
                accentModule = PlayerAccentModule.ADAPTIVE_COVER,
                compactLayout = false,
                cornerStyle = PlayerCornerStyle.ROUNDED,
            )

            PlayerVisualPreset.SOFT_DAYLIGHT -> MusicPlayerVisualConfig(
                coverModule = PlayerCoverModule.SQUARE,
                backdropModule = PlayerBackdropModule.SOLID_COLOR,
                backdropColorArgb = 0xFFF3EFE8L,
                backdropGradientEnabled = true,
                accentModule = PlayerAccentModule.CUSTOM_COLOR,
                customAccentArgb = 0xFFC85A32L,
                compactLayout = false,
                cornerStyle = PlayerCornerStyle.ROUNDED,
            )
        }

        fun fromJsonString(raw: String?): MusicPlayerVisualConfig? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                val cover = PlayerCoverModule.entries.firstOrNull { it.name == obj.optString("cover") }
                    ?: PlayerCoverModule.SQUARE
                val backdrop = PlayerBackdropModule.entries.firstOrNull { it.name == obj.optString("backdrop") }
                    ?: PlayerBackdropModule.BLURRED_COVER
                val accent = PlayerAccentModule.entries.firstOrNull { it.name == obj.optString("accent") }
                    ?: PlayerAccentModule.APP_THEME
                val corner = PlayerCornerStyle.entries.firstOrNull { it.name == obj.optString("corner") }
                    ?: PlayerCornerStyle.ROUNDED
                MusicPlayerVisualConfig(
                    coverModule = cover,
                    backdropModule = backdrop,
                    backdropColorArgb = obj.optLong("backdropColor", DEFAULT_BACKDROP_COLOR_ARGB),
                    backdropGradientEnabled = obj.optBoolean("backdropGradient", true),
                    accentModule = accent,
                    customAccentArgb = obj.optLong("accentColor", DEFAULT_ACCENT_COLOR_ARGB),
                    compactLayout = obj.optBoolean("compact", false),
                    cornerStyle = corner,
                )
            }.getOrNull()
        }
    }
}
