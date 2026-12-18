package com.suzu.downloader.ui.screens.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MusicPlayerVisualConfig
import com.suzu.downloader.data.model.PlayerAccentModule
import com.suzu.downloader.data.model.PlayerBackdropModule
import com.suzu.downloader.data.model.PlayerCornerStyle
import com.suzu.downloader.data.model.PlayerCoverModule
import com.suzu.downloader.data.model.PlayerVisualPreset
import com.suzu.downloader.data.preferences.MusicVisualPerformanceMode
import com.suzu.downloader.service.AudioPlaybackState
import com.suzu.downloader.ui.components.CoverColorExtractor
import com.suzu.downloader.ui.components.PlayerModularBackdrop
import com.suzu.downloader.ui.components.musicVisualPerformanceModeLabel
import com.suzu.downloader.ui.components.needsAdaptiveCoverPalette
import com.suzu.downloader.ui.components.preventSheetBounceOnScroll
import com.suzu.downloader.ui.components.rememberAdaptiveCoverPalette
import com.suzu.downloader.ui.components.rememberResolvedPlayerVisualTokens
import com.suzu.downloader.util.MusicVisualPerformanceProfile
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlayerCustomizerSheet(
    playbackState: AudioPlaybackState,
    visualConfig: MusicPlayerVisualConfig,
    spectrumEnabled: Boolean,
    dynamicIslandEnabled: Boolean,
    animatedBorderEnabled: Boolean,
    visualPerformanceMode: MusicVisualPerformanceMode,
    performanceProfile: MusicVisualPerformanceProfile,
    onConfigChange: (MusicPlayerVisualConfig) -> Unit,
    onToggleSpectrum: (Boolean) -> Unit,
    onToggleDynamicIsland: (Boolean) -> Unit,
    onToggleAnimatedBorder: (Boolean) -> Unit,
    onOpenVisualPerfDialog: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    var selectedSection by remember { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .preventSheetBounceOnScroll { scrollState.canScrollBackward }
                .verticalScroll(scrollState)
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Palette,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(R.string.music_customizer_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TextButton(
                    onClick = {
                        onConfigChange(MusicPlayerVisualConfig.fromPreset(PlayerVisualPreset.SPOTLIGHT))
                    },
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.music_spectrum_sync_reset))
                }
            }

            // Live Mini Preview
            PlayerCustomizerLivePreview(
                playbackState = playbackState,
                visualConfig = visualConfig,
                spectrumEnabled = spectrumEnabled,
                enableRealtimeBlur = performanceProfile.enableRealtimeBlur,
            )

            // Quick 1-Tap Presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.music_customizer_presets),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val presets = listOf(
                    PlayerVisualPreset.SPOTLIGHT to R.string.music_preset_spotlight,
                    PlayerVisualPreset.CD_JEWEL_CASE to R.string.music_preset_cd_case,
                    PlayerVisualPreset.VINYL_ADAPTIVE to R.string.music_preset_vinyl_adaptive,
                    PlayerVisualPreset.COMPACT to R.string.music_preset_compact,
                    PlayerVisualPreset.AMOLED_MINIMAL to R.string.music_preset_amoled,
                    PlayerVisualPreset.SOFT_DAYLIGHT to R.string.music_preset_daylight,
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 4.dp),
                ) {
                    items(presets) { (preset, labelRes) ->
                        val selected = visualConfig.matchesPreset(preset)
                        FilterChip(
                            selected = selected,
                            onClick = { onConfigChange(MusicPlayerVisualConfig.fromPreset(preset)) },
                            label = { Text(stringResource(labelRes)) },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                        )
                    }
                }
            }

            // Modular Section Selector
            val sections = listOf(
                R.string.music_customizer_tab_background,
                R.string.music_customizer_tab_cover,
                R.string.music_customizer_tab_accent,
                R.string.music_customizer_tab_effects,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                sections.forEachIndexed { idx, labelRes ->
                    val selected = selectedSection == idx
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedSection = idx },
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            when (selectedSection) {
                0 -> BackdropCustomizerSection(
                    visualConfig = visualConfig,
                    onConfigChange = onConfigChange,
                )

                1 -> CoverAndLayoutCustomizerSection(
                    visualConfig = visualConfig,
                    onConfigChange = onConfigChange,
                )

                2 -> AccentCustomizerSection(
                    visualConfig = visualConfig,
                    onConfigChange = onConfigChange,
                )

                else -> EffectsAndPerformanceSection(
                    spectrumEnabled = spectrumEnabled,
                    dynamicIslandEnabled = dynamicIslandEnabled,
                    animatedBorderEnabled = animatedBorderEnabled,
                    visualPerformanceMode = visualPerformanceMode,
                    onToggleSpectrum = onToggleSpectrum,
                    onToggleDynamicIsland = onToggleDynamicIsland,
                    onToggleAnimatedBorder = onToggleAnimatedBorder,
                    onOpenVisualPerfDialog = onOpenVisualPerfDialog,
                )
            }
        }
    }
}

@Composable
private fun PlayerCustomizerLivePreview(
    playbackState: AudioPlaybackState,
    visualConfig: MusicPlayerVisualConfig,
    spectrumEnabled: Boolean,
    enableRealtimeBlur: Boolean,
) {
    val previewState = remember(playbackState) {
        if (playbackState.isActive) {
            playbackState
        } else {
            AudioPlaybackState(
                isActive = true,
                isPlaying = false,
                title = "Smart Music & Radio",
                artist = "Suzu Modular Player",
            )
        }
    }
    val coverPalette = rememberAdaptiveCoverPalette(
        thumbnailUrl = previewState.thumbnailUrl,
        enabled = visualConfig.needsAdaptiveCoverPalette(enableRealtimeBlur),
    )
    val tokens = rememberResolvedPlayerVisualTokens(
        config = visualConfig,
        coverPalette = coverPalette,
    )
    val shape = RoundedCornerShape(visualConfig.cornerStyle.radiusDp.dp)
    val coverSize = when (visualConfig.coverModule) {
        PlayerCoverModule.CD_JEWEL_CASE -> if (visualConfig.compactLayout) 54.dp else 62.dp
        PlayerCoverModule.VINYL_DISC -> if (visualConfig.compactLayout) 50.dp else 56.dp
        PlayerCoverModule.SQUARE -> if (visualConfig.compactLayout) 48.dp else 54.dp
        PlayerCoverModule.MINIMAL -> 0.dp
    }

    Surface(
        shape = shape,
        shadowElevation = if (tokens.isThemeSurface) 0.dp else 4.dp,
        tonalElevation = if (tokens.isThemeSurface) 2.dp else 0.dp,
        border = BorderStroke(1.dp, tokens.borderColor),
        color = tokens.containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            PlayerModularBackdrop(
                config = visualConfig,
                thumbnailUrl = previewState.thumbnailUrl,
                coverPalette = coverPalette,
                enableRealtimeBlur = enableRealtimeBlur,
                isModalFocus = false,
                modifier = Modifier.matchParentSize(),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (visualConfig.compactLayout) 10.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (visualConfig.coverModule != PlayerCoverModule.MINIMAL) {
                        ModularCoverArtwork(
                            state = previewState,
                            coverModule = visualConfig.coverModule,
                            size = coverSize,
                            lightOnDark = tokens.lightOnDark,
                            discAngleProvider = { 24f },
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = previewState.title.ifBlank { "Smart Music & Radio" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = tokens.titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = previewState.artist.ifBlank { "Suzu Modular Player" },
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.subtitleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (spectrumEnabled) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                val heights = listOf(0.35f, 0.72f, 0.95f, 0.52f, 0.84f, 0.60f, 0.42f, 0.78f, 0.56f, 0.30f, 0.66f, 0.48f)
                                heights.forEach { frac ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height((14f * frac).dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(tokens.accentColor.copy(alpha = 0.85f)),
                                    )
                                }
                            }
                        }
                    }
                }

                // Simulated sleek progress bar + controls
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(tokens.iconColor.copy(alpha = 0.18f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.45f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(tokens.accentColor),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = null,
                        tint = tokens.iconColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Surface(
                        shape = CircleShape,
                        color = tokens.accentColor,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (previewState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = tokens.onAccentColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = null,
                        tint = tokens.iconColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackdropCustomizerSection(
    visualConfig: MusicPlayerVisualConfig,
    onConfigChange: (MusicPlayerVisualConfig) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.music_customizer_backdrop_mode),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val modes = listOf(
            PlayerBackdropModule.ADAPTIVE_TINT to R.string.music_backdrop_adaptive,
            PlayerBackdropModule.BLURRED_COVER to R.string.music_backdrop_blur,
            PlayerBackdropModule.SOLID_COLOR to R.string.music_backdrop_custom_color,
            PlayerBackdropModule.CD_DECK to R.string.music_backdrop_cd_deck,
            PlayerBackdropModule.THEME_SURFACE to R.string.music_backdrop_theme_surface,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            modes.forEach { (mode, labelRes) ->
                val selected = visualConfig.backdropModule == mode
                FilterChip(
                    selected = selected,
                    onClick = { onConfigChange(visualConfig.copy(backdropModule = mode)) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        if (visualConfig.backdropModule == PlayerBackdropModule.SOLID_COLOR) {
            ColorSwatchPalette(
                title = stringResource(R.string.music_customizer_pick_bg_color),
                swatches = MusicPlayerVisualConfig.CURATED_BACKDROP_SWATCHES,
                selectedArgb = visualConfig.backdropColorArgb,
                onSelectArgb = { argb ->
                    onConfigChange(visualConfig.copy(backdropColorArgb = argb))
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.music_customizer_bg_gradient),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Switch(
                    checked = visualConfig.backdropGradientEnabled,
                    onCheckedChange = { enabled ->
                        onConfigChange(visualConfig.copy(backdropGradientEnabled = enabled))
                    },
                )
            }

            HslColorFineTuner(
                argb = visualConfig.backdropColorArgb,
                onArgbChange = { argb ->
                    onConfigChange(visualConfig.copy(backdropColorArgb = argb))
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoverAndLayoutCustomizerSection(
    visualConfig: MusicPlayerVisualConfig,
    onConfigChange: (MusicPlayerVisualConfig) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.music_customizer_cover_style),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val coverModes = listOf(
            PlayerCoverModule.SQUARE to R.string.music_cover_square,
            PlayerCoverModule.CD_JEWEL_CASE to R.string.music_cover_cd_case,
            PlayerCoverModule.VINYL_DISC to R.string.music_cover_vinyl,
            PlayerCoverModule.MINIMAL to R.string.music_cover_minimal,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            coverModes.forEach { (mode, labelRes) ->
                FilterChip(
                    selected = visualConfig.coverModule == mode,
                    onClick = { onConfigChange(visualConfig.copy(coverModule = mode)) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        Text(
            text = stringResource(R.string.music_customizer_corner_style),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val corners = listOf(
                PlayerCornerStyle.ROUNDED to R.string.music_corner_rounded,
                PlayerCornerStyle.SOFT to R.string.music_corner_soft,
                PlayerCornerStyle.SHARP to R.string.music_corner_sharp,
            )
            corners.forEach { (corner, labelRes) ->
                FilterChip(
                    selected = visualConfig.cornerStyle == corner,
                    onClick = { onConfigChange(visualConfig.copy(cornerStyle = corner)) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.music_customizer_compact_layout),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(R.string.music_customizer_compact_layout_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = visualConfig.compactLayout,
                onCheckedChange = { compact ->
                    onConfigChange(visualConfig.copy(compactLayout = compact))
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentCustomizerSection(
    visualConfig: MusicPlayerVisualConfig,
    onConfigChange: (MusicPlayerVisualConfig) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.music_customizer_accent_mode),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val accentModes = listOf(
            PlayerAccentModule.APP_THEME to R.string.music_accent_app_theme,
            PlayerAccentModule.ADAPTIVE_COVER to R.string.music_accent_adaptive_cover,
            PlayerAccentModule.CUSTOM_COLOR to R.string.music_accent_custom_color,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            accentModes.forEach { (mode, labelRes) ->
                FilterChip(
                    selected = visualConfig.accentModule == mode,
                    onClick = { onConfigChange(visualConfig.copy(accentModule = mode)) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        if (visualConfig.accentModule == PlayerAccentModule.CUSTOM_COLOR) {
            ColorSwatchPalette(
                title = stringResource(R.string.music_customizer_pick_accent_color),
                swatches = MusicPlayerVisualConfig.CURATED_ACCENT_SWATCHES,
                selectedArgb = visualConfig.customAccentArgb,
                onSelectArgb = { argb ->
                    onConfigChange(visualConfig.copy(customAccentArgb = argb))
                },
            )
            HslColorFineTuner(
                argb = visualConfig.customAccentArgb,
                onArgbChange = { argb ->
                    onConfigChange(visualConfig.copy(customAccentArgb = argb))
                },
            )
        }
    }
}

@Composable
private fun EffectsAndPerformanceSection(
    spectrumEnabled: Boolean,
    dynamicIslandEnabled: Boolean,
    animatedBorderEnabled: Boolean,
    visualPerformanceMode: MusicVisualPerformanceMode,
    onToggleSpectrum: (Boolean) -> Unit,
    onToggleDynamicIsland: (Boolean) -> Unit,
    onToggleAnimatedBorder: (Boolean) -> Unit,
    onOpenVisualPerfDialog: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ToggleEffectRow(
            title = stringResource(R.string.music_spectrum_bars),
            checked = spectrumEnabled,
            onCheckedChange = onToggleSpectrum,
        )
        ToggleEffectRow(
            title = stringResource(R.string.music_dynamic_island_toggle),
            checked = dynamicIslandEnabled,
            onCheckedChange = onToggleDynamicIsland,
        )
        ToggleEffectRow(
            title = stringResource(R.string.music_animated_border),
            checked = animatedBorderEnabled,
            onCheckedChange = onToggleAnimatedBorder,
        )

        Spacer(modifier = Modifier.height(2.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenVisualPerfDialog),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.music_visual_perf_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = musicVisualPerformanceModeLabel(
                            mode = visualPerformanceMode,
                            includeAutoTierHint = true,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ToggleEffectRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSwatchPalette(
    title: String,
    swatches: List<Long>,
    selectedArgb: Long,
    onSelectArgb: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            swatches.forEach { argb ->
                val isSelected = argb == selectedArgb
                val isLight = CoverColorExtractor.isLightColor(argb)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = CircleShape,
                        )
                        .clickable { onSelectArgb(argb) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = if (isLight) Color(0xFF14171F) else Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HslColorFineTuner(
    argb: Long,
    onArgbChange: (Long) -> Unit,
) {
    val hsl = remember(argb) { CoverColorExtractor.argbToHsl(argb) }
    val hexText = remember(argb) {
        String.format(Locale.ROOT, "#%06X", (argb and 0xFFFFFFL).toInt())
    }
    val hueBrush = remember {
        Brush.horizontalGradient(
            colors = listOf(
                Color.Red,
                Color.Yellow,
                Color.Green,
                Color.Cyan,
                Color.Blue,
                Color.Magenta,
                Color.Red,
            )
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.music_customizer_fine_tune_color),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    )
                    Text(
                        text = hexText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Hue bar preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(hueBrush),
            )
            Slider(
                value = hsl[0],
                onValueChange = { nextHue ->
                    val nextSat = if (hsl[1] < 0.08f) 0.45f else hsl[1]
                    val nextLight = if (hsl[2] < 0.06f || hsl[2] > 0.94f) 0.22f else hsl[2]
                    onArgbChange(CoverColorExtractor.hslToArgb(nextHue, nextSat, nextLight))
                },
                valueRange = 0f..360f,
                modifier = Modifier.height(28.dp),
            )

            Text(
                text = stringResource(R.string.music_customizer_saturation_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = hsl[1],
                onValueChange = { nextSat ->
                    onArgbChange(CoverColorExtractor.hslToArgb(hsl[0], nextSat, hsl[2]))
                },
                valueRange = 0f..1f,
                modifier = Modifier.height(28.dp),
            )

            Text(
                text = stringResource(R.string.music_customizer_lightness_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = hsl[2],
                onValueChange = { nextLight ->
                    onArgbChange(CoverColorExtractor.hslToArgb(hsl[0], hsl[1], nextLight))
                },
                valueRange = 0f..1f,
                modifier = Modifier.height(28.dp),
            )
        }
    }
}
