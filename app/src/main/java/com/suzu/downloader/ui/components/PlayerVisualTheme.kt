package com.suzu.downloader.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MusicPlayerVisualConfig
import com.suzu.downloader.data.model.PlayerAccentModule
import com.suzu.downloader.data.model.PlayerBackdropModule

@Immutable
data class ResolvedPlayerVisualTokens(
    val isThemeSurface: Boolean,
    val lightOnDark: Boolean,
    val containerColor: Color,
    val titleColor: Color,
    val subtitleColor: Color,
    val iconColor: Color,
    val accentColor: Color,
    val onAccentColor: Color,
    val borderColor: Color,
    val islandContainerColor: Color,
)

@Composable
fun rememberResolvedPlayerVisualTokens(
    config: MusicPlayerVisualConfig,
    coverPalette: ExtractedCoverPalette?,
): ResolvedPlayerVisualTokens {
    val scheme = MaterialTheme.colorScheme
    val isThemeSurface = config.backdropModule == PlayerBackdropModule.THEME_SURFACE
    val lightOnDark = when (config.backdropModule) {
        PlayerBackdropModule.THEME_SURFACE -> false
        PlayerBackdropModule.SOLID_COLOR -> !CoverColorExtractor.isLightColor(config.backdropColorArgb)
        PlayerBackdropModule.BLURRED_COVER,
        PlayerBackdropModule.ADAPTIVE_TINT,
        PlayerBackdropModule.CD_DECK,
        -> true
    }

    val containerColor = when (config.backdropModule) {
        PlayerBackdropModule.THEME_SURFACE -> scheme.surfaceContainerHigh
        PlayerBackdropModule.SOLID_COLOR -> Color(config.backdropColorArgb)
        PlayerBackdropModule.ADAPTIVE_TINT -> coverPalette?.backdropBottom ?: Color(0xFF141824)
        PlayerBackdropModule.CD_DECK -> Color(0xFF14171F)
        PlayerBackdropModule.BLURRED_COVER -> Color(0xFF151821)
    }

    val titleColor = when {
        isThemeSurface -> scheme.onSurface
        lightOnDark -> Color.White
        else -> Color(0xFF14171F)
    }
    val subtitleColor = when {
        isThemeSurface -> scheme.onSurfaceVariant
        lightOnDark -> Color.White.copy(alpha = 0.78f)
        else -> Color(0xFF14171F).copy(alpha = 0.70f)
    }
    val iconColor = titleColor

    val accentColor = when (config.accentModule) {
        PlayerAccentModule.APP_THEME -> scheme.primary
        PlayerAccentModule.ADAPTIVE_COVER -> {
            if (coverPalette != null) {
                if (lightOnDark) coverPalette.accentOnDark else coverPalette.accentOnLight
            } else {
                scheme.primary
            }
        }
        PlayerAccentModule.CUSTOM_COLOR -> Color(config.customAccentArgb)
    }
    val onAccentColor = if (CoverColorExtractor.isLightColor(accentColor.toArgb().toLong() and 0xFFFFFFFFL)) {
        Color(0xFF10131C)
    } else {
        Color.White
    }

    val borderColor = when {
        isThemeSurface -> accentColor.copy(alpha = 0.22f)
        lightOnDark -> Color.White.copy(alpha = 0.18f)
        else -> Color(0xFF14171F).copy(alpha = 0.12f)
    }

    val islandContainerColor = when (config.backdropModule) {
        PlayerBackdropModule.THEME_SURFACE -> scheme.surfaceContainerHighest
        PlayerBackdropModule.SOLID_COLOR -> Color(config.backdropColorArgb)
        PlayerBackdropModule.ADAPTIVE_TINT -> coverPalette?.backdropBottom ?: Color(0xFF0E1018)
        PlayerBackdropModule.BLURRED_COVER,
        PlayerBackdropModule.CD_DECK,
        -> Color(0xFF0E1018)
    }

    return remember(
        isThemeSurface,
        lightOnDark,
        containerColor,
        titleColor,
        subtitleColor,
        iconColor,
        accentColor,
        onAccentColor,
        borderColor,
        islandContainerColor,
    ) {
        ResolvedPlayerVisualTokens(
            isThemeSurface = isThemeSurface,
            lightOnDark = lightOnDark,
            containerColor = containerColor,
            titleColor = titleColor,
            subtitleColor = subtitleColor,
            iconColor = iconColor,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            borderColor = borderColor,
            islandContainerColor = islandContainerColor,
        )
    }
}

fun MusicPlayerVisualConfig.needsAdaptiveCoverPalette(enableRealtimeBlur: Boolean): Boolean {
    return backdropModule == PlayerBackdropModule.ADAPTIVE_TINT ||
        accentModule == PlayerAccentModule.ADAPTIVE_COVER ||
        (backdropModule == PlayerBackdropModule.BLURRED_COVER && !enableRealtimeBlur)
}

@Composable
fun PlayerModularBackdrop(
    config: MusicPlayerVisualConfig,
    thumbnailUrl: String?,
    coverPalette: ExtractedCoverPalette?,
    enableRealtimeBlur: Boolean,
    isModalFocus: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    when (config.backdropModule) {
        PlayerBackdropModule.THEME_SURFACE -> {
            // Menggunakan warna Surface Material 3 tanpa lapisan ekstra
        }

        PlayerBackdropModule.SOLID_COLOR -> {
            if (config.backdropGradientEnabled) {
                val topColor = Color(config.backdropColorArgb)
                val bottomColor = remember(config.backdropColorArgb) {
                    Color(CoverColorExtractor.deriveGradientCompanionArgb(config.backdropColorArgb))
                }
                Box(
                    modifier = modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(colors = listOf(topColor, bottomColor))),
                )
            }
        }

        PlayerBackdropModule.ADAPTIVE_TINT -> {
            val topColor = coverPalette?.backdropTop ?: Color(0xFF1D2336)
            val bottomColor = coverPalette?.backdropBottom ?: Color(0xFF10131C)
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(colors = listOf(topColor, bottomColor))),
            )
        }

        PlayerBackdropModule.CD_DECK -> {
            val deckW = with(density) { (if (isModalFocus) 380.dp else 360.dp).roundToPx().coerceIn(320, 640) }
            val deckH = with(density) { (if (isModalFocus) 320.dp else 210.dp).roundToPx().coerceIn(180, 480) }
            val deckBgBitmap = rememberCachedDrawableImageBitmap(
                resId = R.drawable.cd_deck_bg,
                reqWidthPx = deckW,
                reqHeightPx = deckH,
            )
            Box(modifier = modifier.fillMaxSize()) {
                if (deckBgBitmap != null) {
                    Image(
                        bitmap = deckBgBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0x550C0E14),
                                    Color(0xA60E1118),
                                )
                            )
                        ),
                )
            }
        }

        PlayerBackdropModule.BLURRED_COVER -> {
            Box(modifier = modifier.fillMaxSize()) {
                if (enableRealtimeBlur && !thumbnailUrl.isNullOrBlank()) {
                    val bgRequest = remember(thumbnailUrl) {
                        ImageRequest.Builder(context)
                            .data(thumbnailUrl)
                            .size(256)
                            .build()
                    }
                    AsyncImage(
                        model = bgRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(if (isModalFocus) 18.dp else 16.dp),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0xB810131C),
                                        Color(0xDF131722),
                                    )
                                )
                            ),
                    )
                } else {
                    // Fallback estetik tanpa RenderEffect blur GPU berat: warna adaptif dari cover
                    val topColor = coverPalette?.backdropTop ?: Color(0xFF1A1F2E)
                    val bottomColor = coverPalette?.backdropBottom ?: Color(0xFF10131C)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(colors = listOf(topColor, bottomColor))),
                    )
                }
            }
        }
    }
}
