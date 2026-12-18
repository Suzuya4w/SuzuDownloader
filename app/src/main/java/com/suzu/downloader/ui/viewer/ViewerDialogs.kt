package com.suzu.downloader.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Rational
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.input.KeyboardType
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.suzu.downloader.data.preferences.SubtitleBottomMarginPreset
import com.suzu.downloader.data.preferences.SubtitleColorPreset
import com.suzu.downloader.data.preferences.SubtitleSizePreset
import com.suzu.downloader.data.preferences.SubtitleStylePreset
import com.suzu.downloader.service.AudioRepeatMode
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.ui.components.AudioMixerBottomSheet
import com.suzu.downloader.ui.components.MiniIslandEqualizer
import com.suzu.downloader.ui.components.SleekMusicSeekBar
import com.suzu.downloader.ui.components.SleepTimerBottomSheet
import com.suzu.downloader.ui.components.TrackLyricsBottomSheet
import com.suzu.downloader.ui.components.formatSleepTimerCountdown
import com.suzu.downloader.ui.components.preventSheetBounceOnScroll
import com.suzu.downloader.ui.browser.BrowserActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import com.suzu.downloader.data.network.BoundNetworks
import com.suzu.downloader.data.network.DualNetworkBinder
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.preferences.VideoResumeMode
import com.suzu.downloader.data.repository.VideoPlaybackPositionRepository
import java.util.concurrent.atomic.AtomicLong
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.sniffer.LocalLanMediaServer
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.components.FileInfoBottomSheet
import com.suzu.downloader.ui.components.PcCastPickerBottomSheet
import com.suzu.downloader.ui.components.PcCastRemoteOverlay
import com.suzu.downloader.ui.components.launchPlaylistCastToPc
import com.suzu.downloader.ui.components.rememberSynchronizedDiscAngle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt


@Composable
internal fun PlaybackSpeedDialog(
    playbackSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    onDismissRequest: () -> Unit,
    speedOptions: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f),
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(R.string.player_speed_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            if (isLandscape) {
                val half = (speedOptions.size + 1) / 2
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        speedOptions.take(half).forEach { spd ->
                            SpeedOptionItem(
                                speed = spd,
                                isSelected = playbackSpeed == spd,
                                onClick = {
                                    onSpeedSelected(spd)
                                    onDismissRequest()
                                },
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        speedOptions.drop(half).forEach { spd ->
                            SpeedOptionItem(
                                speed = spd,
                                isSelected = playbackSpeed == spd,
                                onClick = {
                                    onSpeedSelected(spd)
                                    onDismissRequest()
                                },
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    speedOptions.forEach { spd ->
                        SpeedOptionItem(
                            speed = spd,
                            isSelected = playbackSpeed == spd,
                            onClick = {
                                onSpeedSelected(spd)
                                onDismissRequest()
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun SpeedOptionItem(
    speed: Float,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        RadioButton(
            selected = isSelected,
            onClick = null,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "${speed}x" + if (speed == 1.0f) " (Normal)" else "",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PlayerSkipDurationDialog(
    currentSkipDurationMs: Long,
    onSkipDurationSelected: (Long) -> Unit,
    onDismissRequest: () -> Unit,
    skipOptions: List<Long> = listOf(5000L, 10000L, 15000L, 30000L),
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isCustomSelected = currentSkipDurationMs !in skipOptions
    var showCustomInput by remember { mutableStateOf(isCustomSelected) }
    var customInputText by remember {
        mutableStateOf(if (isCustomSelected) (currentSkipDurationMs / 1000).toString() else "")
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(R.string.player_skip_duration_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isLandscape) {
                    val half = (skipOptions.size + 1) / 2
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            skipOptions.take(half).forEach { durationMs ->
                                SkipOptionItem(
                                    durationMs = durationMs,
                                    isSelected = currentSkipDurationMs == durationMs && !showCustomInput,
                                    onClick = {
                                        onSkipDurationSelected(durationMs)
                                        onDismissRequest()
                                    },
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            skipOptions.drop(half).forEach { durationMs ->
                                SkipOptionItem(
                                    durationMs = durationMs,
                                    isSelected = currentSkipDurationMs == durationMs && !showCustomInput,
                                    onClick = {
                                        onSkipDurationSelected(durationMs)
                                        onDismissRequest()
                                    },
                                )
                            }
                        }
                    }
                } else {
                    skipOptions.forEach { durationMs ->
                        SkipOptionItem(
                            durationMs = durationMs,
                            isSelected = currentSkipDurationMs == durationMs && !showCustomInput,
                            onClick = {
                                onSkipDurationSelected(durationMs)
                                onDismissRequest()
                            },
                        )
                    }
                }

                // Opsi Kustom
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            showCustomInput = true
                            if (customInputText.isEmpty()) {
                                customInputText = (currentSkipDurationMs / 1000).toString()
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    RadioButton(
                        selected = isCustomSelected || showCustomInput,
                        onClick = {
                            showCustomInput = true
                            if (customInputText.isEmpty()) {
                                customInputText = (currentSkipDurationMs / 1000).toString()
                            }
                        },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isCustomSelected && !showCustomInput) {
                            "${stringResource(R.string.player_skip_custom)} (${currentSkipDurationMs / 1000}s)"
                        } else {
                            stringResource(R.string.player_skip_custom)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCustomSelected || showCustomInput) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCustomSelected || showCustomInput) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (showCustomInput) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = customInputText,
                            onValueChange = { newText ->
                                if (newText.all { it in '0'..'9' } && newText.length <= 3) {
                                    customInputText = newText
                                }
                            },
                            label = { Text(stringResource(R.string.player_skip_custom_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val sec = customInputText.toLongOrNull() ?: 10L
                                val validSec = sec.coerceIn(1L, 300L)
                                val finalMs = validSec * 1000L
                                onSkipDurationSelected(finalMs)
                                onDismissRequest()
                            },
                            enabled = customInputText.isNotBlank() && (customInputText.toLongOrNull() ?: 0L) > 0,
                        ) {
                            Text(stringResource(R.string.apply))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun SkipSeekIcon(
    seconds: Int,
    isForward: Boolean,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    when (seconds) {
        5 -> Icon(
            imageVector = if (isForward) Icons.Default.Forward5 else Icons.Default.Replay5,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
        10 -> Icon(
            imageVector = if (isForward) Icons.Default.Forward10 else Icons.Default.Replay10,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
        30 -> Icon(
            imageVector = if (isForward) Icons.Default.Forward30 else Icons.Default.Replay30,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
        else -> Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Replay,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isForward) Modifier.graphicsLayer(scaleX = -1f) else Modifier),
            )
            Text(
                text = seconds.toString(),
                color = tint,
                fontSize = when {
                    seconds >= 100 -> 7.sp
                    seconds >= 10 -> 8.5.sp
                    else -> 9.5.sp
                },
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun SkipOptionItem(
    durationMs: Long,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val sec = (durationMs / 1000).toInt()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        RadioButton(
            selected = isSelected,
            onClick = null,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.player_skip_seconds_format, sec),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

internal fun readSystemBrightnessNormalized(context: Context): Float {
    return try {
        val raw = android.provider.Settings.System.getInt(
            context.contentResolver,
            android.provider.Settings.System.SCREEN_BRIGHTNESS,
            128,
        )
        val maxResId = context.resources.getIdentifier(
            "config_screenBrightnessSettingMaximum",
            "integer",
            "android",
        )
        val maxSetting = if (maxResId != 0) {
            runCatching { context.resources.getInteger(maxResId) }.getOrDefault(255)
        } else {
            255
        }
        val effectiveMax = when {
            raw > maxSetting && raw <= 4095 -> 4095f
            raw > 4095 -> raw.toFloat()
            maxSetting > 0 -> maxSetting.toFloat()
            else -> 255f
        }
        (raw.toFloat() / effectiveMax).coerceIn(0.01f, 1.0f)
    } catch (_: Exception) {
        0.5f
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun applyPlayerSubtitleAppearance(
    playerView: PlayerView,
    stylePreset: SubtitleStylePreset,
    sizePreset: SubtitleSizePreset,
    colorPreset: SubtitleColorPreset = SubtitleColorPreset.WHITE,
    bottomMarginPreset: SubtitleBottomMarginPreset = SubtitleBottomMarginPreset.NORMAL,
    overrideEmbeddedStyles: Boolean = false,
) {
    val subView = playerView.subtitleView ?: return
    val (bgColor, edgeType, edgeColor) = when (stylePreset) {
        SubtitleStylePreset.OUTLINE -> Triple(
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            android.graphics.Color.BLACK,
        )
        SubtitleStylePreset.DROP_SHADOW -> Triple(
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
            android.graphics.Color.BLACK,
        )
        SubtitleStylePreset.SEMI_TRANSPARENT -> Triple(
            android.graphics.Color.argb(150, 0, 0, 0),
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
            android.graphics.Color.BLACK,
        )
        SubtitleStylePreset.BLACK_BOX -> Triple(
            android.graphics.Color.BLACK,
            CaptionStyleCompat.EDGE_TYPE_NONE,
            android.graphics.Color.TRANSPARENT,
        )
    }
    subView.setStyle(
        CaptionStyleCompat(
            colorPreset.colorInt,
            bgColor,
            android.graphics.Color.TRANSPARENT,
            edgeType,
            edgeColor,
            android.graphics.Typeface.DEFAULT_BOLD,
        )
    )
    subView.setApplyEmbeddedStyles(!overrideEmbeddedStyles)
    subView.setApplyEmbeddedFontSizes(false)
    subView.setFractionalTextSize(sizePreset.fractionalTextSize)
    subView.setBottomPaddingFraction(bottomMarginPreset.bottomPaddingFraction)
}
