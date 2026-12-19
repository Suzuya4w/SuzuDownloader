package com.suzu.downloader.ui.viewer

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Computer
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MediaChapter
import com.suzu.downloader.data.model.SponsorSegment
import com.suzu.downloader.data.preferences.SubtitleBottomMarginPreset
import com.suzu.downloader.data.preferences.SubtitleColorPreset
import com.suzu.downloader.data.preferences.SubtitleSizePreset
import com.suzu.downloader.data.preferences.SubtitleStylePreset
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.ui.browser.BrowserActivity
import com.suzu.downloader.ui.components.formatSleepTimerCountdown
import com.suzu.downloader.ui.components.preventSheetBounceOnScroll
import com.suzu.downloader.downloader.DownloadFormatUtils
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BoxScope.VideoGestureFeedbackOverlays(
    isInPiP: Boolean,
    brightnessOverlay: Int?,
    volumeOverlay: Int?,
    doubleTapSeekBackwardSec: Int,
    doubleTapSeekForwardSec: Int,
    skipSeconds: Int,
) {
    if (isInPiP) return

    // Brightness indicator overlay
    if (brightnessOverlay != null) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.Black.copy(alpha = 0.75f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.BrightnessMedium,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.player_brightness, brightnessOverlay),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    // Volume indicator overlay
    if (volumeOverlay != null) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.Black.copy(alpha = 0.75f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.player_volume, volumeOverlay),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    // Double Tap Feedback Left
    if (doubleTapSeekBackwardSec > 0) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.4f)
                .fillMaxSize(0.6f)
                .align(Alignment.CenterStart)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkipSeekIcon(
                    seconds = skipSeconds,
                    isForward = false,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("-${doubleTapSeekBackwardSec}s", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }

    // Double Tap Feedback Right
    if (doubleTapSeekForwardSec > 0) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.4f)
                .fillMaxSize(0.6f)
                .align(Alignment.CenterEnd)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("+${doubleTapSeekForwardSec}s", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.width(4.dp))
                SkipSeekIcon(
                    seconds = skipSeconds,
                    isForward = true,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.VideoRarStatusOverlays(
    isInPiP: Boolean,
    isBuffering: Boolean,
    isCurrentRarRolling: Boolean,
    playbackErrorMessage: String?,
    controlsVisibleState: MutableTransitionState<Boolean>,
    rollingProgress: LocalZipStreamServer.RollingProgress?,
    liveRarProg: LocalZipStreamServer.RollingProgress?,
    liveRarFraction: Float,
    liveRarPct: Long,
    liveRarRelayTag: String,
    rarSeekNoticeMessage: String?,
    isSwitchingRarToDevice: Boolean,
    onSwitchRarToPhone: () -> Unit,
) {
    if (isInPiP) return

    if (liveRarProg != null && !isBuffering && !controlsVisibleState.targetState) {
        val isSlowTopChip = liveRarProg.isPcRelay && liveRarProg.isSlowPcDetected
        Surface(
            shape = RoundedCornerShape(50),
            color = if (isSlowTopChip) Color(0xCC5A3000) else Color.Black.copy(alpha = 0.58f),
            border = if (isSlowTopChip) BorderStroke(1.dp, Color(0xFFFFB74D).copy(alpha = 0.65f)) else null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(
                    WindowInsets.displayCutout.only(
                        WindowInsetsSides.Top + WindowInsetsSides.End
                    )
                )
                .padding(top = 14.dp, end = 14.dp)
                .then(
                    if (isSlowTopChip) {
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = !isSwitchingRarToDevice) { onSwitchRarToPhone() }
                    } else {
                        Modifier
                    }
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (liveRarProg.totalBytes > 0L && liveRarProg.writtenBytes > 0L) {
                    CircularProgressIndicator(
                        progress = { liveRarFraction },
                        color = if (isSlowTopChip) Color(0xFFFFB74D) else MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.22f),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(13.dp),
                    )
                } else {
                    CircularProgressIndicator(
                        color = if (isSlowTopChip) Color(0xFFFFB74D) else MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(13.dp),
                    )
                }
                val compactLabel = when {
                    isSlowTopChip -> {
                        val spdLabel = DownloadFormatUtils.formatSpeed(liveRarProg.speedBytesPerSec)
                        "PC $spdLabel • ${stringResource(R.string.rar_switch_to_phone)}"
                    }
                    liveRarProg.writtenBytes > 0L && liveRarProg.totalBytes > 0L ->
                        "RAR$liveRarRelayTag $liveRarPct%"
                    liveRarProg.downloadedBytes > 0L -> {
                        val dlMb = String.format(Locale.US, "%.0f", liveRarProg.downloadedBytes / (1024f * 1024f))
                        "RAR$liveRarRelayTag ${dlMb}MB"
                    }
                    else -> "RAR$liveRarRelayTag…"
                }
                Text(
                    text = compactLabel,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    // Notifikasi singkat saat user mencoba skip melampaui buffer pada mode Instant-Start MKV
    if (!rarSeekNoticeMessage.isNullOrBlank()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.Black.copy(alpha = 0.78f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp, start = 16.dp, end = 16.dp),
        ) {
            Text(
                text = rarSeekNoticeMessage,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }

    // Buffering Indicator (hanya tampil setelah kontrol benar-benar selesai fade-out agar tidak double spinner)
    val isControlsFullyHidden = !controlsVisibleState.currentState && !controlsVisibleState.targetState
    if (isBuffering && playbackErrorMessage == null) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isControlsFullyHidden) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp),
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(64.dp))
            }
            if (isCurrentRarRolling) {
                Spacer(modifier = Modifier.height(26.dp))
                val prog = rollingProgress
                val relayTag = if (prog?.isPcRelay == true) {
                    val hostLabel = prog.relayHostName?.takeIf { it.isNotBlank() }?.take(18)
                    if (hostLabel != null) " (PC: $hostLabel)" else " (PC)"
                } else {
                    ""
                }
                val statusText = when {
                    prog == null || (prog.writtenBytes <= 0L && prog.downloadedBytes <= 0L) -> {
                        stringResource(R.string.player_rar_preparing_stream, relayTag)
                    }
                    prog.writtenBytes <= 0L && prog.downloadedBytes > 0L -> {
                        val dlMb = String.format(Locale.US, "%.1f", prog.downloadedBytes / (1024f * 1024f))
                        stringResource(R.string.player_rar_downloading, relayTag, dlMb)
                    }
                    prog.isCompleted -> {
                        val totalMb = String.format(Locale.US, "%.1f", maxOf(prog.writtenBytes, prog.totalBytes) / (1024f * 1024f))
                        stringResource(R.string.player_rar_loading_stream, relayTag, totalMb)
                    }
                    prog.totalBytes > 0L -> {
                        val writtenMb = String.format(Locale.US, "%.1f", prog.writtenBytes / (1024f * 1024f))
                        val totalMb = String.format(Locale.US, "%.1f", prog.totalBytes / (1024f * 1024f))
                        val pct = ((prog.writtenBytes * 100L) / prog.totalBytes).coerceIn(0L, 100L)
                        stringResource(R.string.player_rar_buffering_progress, relayTag, writtenMb, totalMb, pct)
                    }
                    else -> {
                        val writtenMb = String.format(Locale.US, "%.1f", prog.writtenBytes / (1024f * 1024f))
                        stringResource(R.string.player_rar_buffering_mb, relayTag, writtenMb)
                    }
                }
                val speedSuffix = if (prog != null && !prog.isCompleted && prog.speedBytesPerSec > 0L) {
                    " · ${DownloadFormatUtils.formatSpeed(prog.speedBytesPerSec)}"
                } else {
                    ""
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                ) {
                    Text(
                        text = statusText + speedSuffix,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                if (prog != null && prog.isPcRelay && !prog.isCompleted && prog.isSlowPcDetected) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val spdLabel = DownloadFormatUtils.formatSpeed(prog.speedBytesPerSec)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xE64B2800),
                        border = BorderStroke(1.dp, Color(0xFFFFB74D).copy(alpha = 0.75f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.rar_pc_slow_detected, spdLabel),
                                color = Color(0xFFFFE0B2),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFFFFB74D),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(enabled = !isSwitchingRarToDevice) {
                                        onSwitchRarToPhone()
                                    },
                            ) {
                                Text(
                                    text = stringResource(R.string.rar_switch_to_phone),
                                    color = Color(0xFF1A1200),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal data class VideoPlayerControlsState(
    val controlsVisibleState: MutableTransitionState<Boolean>,
    val slidesCount: Int,
    val currentSlideIndex: Int,
    val currentSlide: MediaSlide,
    val isDualBoostVisible: Boolean,
    val hasSelectableAudioTracks: Boolean,
    val hasSubtitleTracks: Boolean,
    val hasActiveSubtitle: Boolean,
    val isCastActive: Boolean,
    val aspectRatioMode: VideoAspectRatio,
    val isLandscape: Boolean,
    val isLandscapeVideo: Boolean,
    val showOverflowMenu: Boolean,
    val isMixerHighlighted: Boolean,
    val playbackSpeed: Float,
    val skipDurationMs: Long,
    val skipSeconds: Int,
    val sleepTimerDeadlineElapsedMs: Long?,
    val sleepTimerRemainingMs: Long,
    val sleepTimerEndOfEpisode: Boolean,
    val isCurrentRarRolling: Boolean,
    val currentRarToken: String?,
    val videoScale: Float,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val playbackErrorMessage: String?,
    val liveRarProg: LocalZipStreamServer.RollingProgress?,
    val liveRarFraction: Float,
    val liveRarPct: Long,
    val liveRarRelayTag: String,
    val isCurrentMediaItemSeekable: Boolean,
    val isDraggingSlider: Boolean,
    val sliderPositionMs: Float,
    val currentPositionMs: Long,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long,
    val chapters: List<MediaChapter> = emptyList(),
    val activeChapter: MediaChapter? = null,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
)

internal class VideoPlayerControlsCallbacks(
    val onShowOverflowMenuChange: (Boolean) -> Unit,
    val onBackPressed: () -> Unit,
    val onOpenEpisodeList: () -> Unit,
    val onOpenDualBoostDialog: () -> Unit,
    val onOpenTracksSheet: () -> Unit,
    val onOpenCastSheet: () -> Unit,
    val onCycleAspectRatio: () -> Unit,
    val onToggleFullscreen: () -> Unit,
    val onOpenAudioMixer: () -> Unit,
    val onIdentifySong: () -> Unit = {},
    val onOpenSpeedDialog: () -> Unit,
    val onOpenSkipDurationDialog: () -> Unit,
    val onOpenSleepTimer: () -> Unit,
    val onPipRequested: () -> Unit,
    val onInfoRequested: () -> Unit,
    val onShare: () -> Unit,
    val onOpenExternal: () -> Unit,
    val onResetZoom: () -> Unit,
    val onPreviousEpisode: () -> Unit,
    val onNextEpisode: () -> Unit,
    val onSeekDelta: (Long) -> Unit,
    val onTogglePlayPause: () -> Unit,
    val onSkipIntro: () -> Unit,
    val onPreviousChapter: () -> Unit = {},
    val onNextChapter: () -> Unit = {},
    val onOpenChaptersSheet: () -> Unit = {},
    val onSliderChange: (Float) -> Unit,
    val onSliderChangeFinished: () -> Unit,
)

@Composable
internal fun VideoPlayerControlsOverlay(
    state: VideoPlayerControlsState,
    callbacks: VideoPlayerControlsCallbacks,
) {
    val controlsVisibleState = state.controlsVisibleState
    val slidesCount = state.slidesCount
    val currentSlideIndex = state.currentSlideIndex
    val currentSlide = state.currentSlide
    val isDualBoostVisible = state.isDualBoostVisible
    val hasSelectableAudioTracks = state.hasSelectableAudioTracks
    val hasSubtitleTracks = state.hasSubtitleTracks
    val hasActiveSubtitle = state.hasActiveSubtitle
    val isCastActive = state.isCastActive
    val aspectRatioMode = state.aspectRatioMode
    val isLandscape = state.isLandscape
    val isLandscapeVideo = state.isLandscapeVideo
    val showOverflowMenu = state.showOverflowMenu
    val isMixerHighlighted = state.isMixerHighlighted
    val playbackSpeed = state.playbackSpeed
    val skipDurationMs = state.skipDurationMs
    val skipSeconds = state.skipSeconds
    val sleepTimerDeadlineElapsedMs = state.sleepTimerDeadlineElapsedMs
    val sleepTimerRemainingMs = state.sleepTimerRemainingMs
    val sleepTimerEndOfEpisode = state.sleepTimerEndOfEpisode
    val isCurrentRarRolling = state.isCurrentRarRolling
    val currentRarToken = state.currentRarToken
    val videoScale = state.videoScale
    val hasPrevious = state.hasPrevious
    val hasNext = state.hasNext
    val isPlaying = state.isPlaying
    val isBuffering = state.isBuffering
    val playbackErrorMessage = state.playbackErrorMessage
    val liveRarProg = state.liveRarProg
    val liveRarFraction = state.liveRarFraction
    val liveRarPct = state.liveRarPct
    val liveRarRelayTag = state.liveRarRelayTag
    val isCurrentMediaItemSeekable = state.isCurrentMediaItemSeekable
    val isDraggingSlider = state.isDraggingSlider
    val sliderPositionMs = state.sliderPositionMs
    val currentPositionMs = state.currentPositionMs
    val durationMs = state.durationMs
    val chapters = state.chapters
    val activeChapter = state.activeChapter
    val sponsorSegments = state.sponsorSegments
    val onShowOverflowMenuChange = callbacks.onShowOverflowMenuChange
    val onBackPressed = callbacks.onBackPressed
    val onOpenEpisodeList = callbacks.onOpenEpisodeList
    val onOpenDualBoostDialog = callbacks.onOpenDualBoostDialog
    val onOpenTracksSheet = callbacks.onOpenTracksSheet
    val onOpenCastSheet = callbacks.onOpenCastSheet
    val onCycleAspectRatio = callbacks.onCycleAspectRatio
    val onToggleFullscreen = callbacks.onToggleFullscreen
    val onOpenAudioMixer = callbacks.onOpenAudioMixer
    val onIdentifySong = callbacks.onIdentifySong
    val onOpenSpeedDialog = callbacks.onOpenSpeedDialog
    val onOpenSkipDurationDialog = callbacks.onOpenSkipDurationDialog
    val onOpenSleepTimer = callbacks.onOpenSleepTimer
    val onPipRequested = callbacks.onPipRequested
    val onInfoRequested = callbacks.onInfoRequested
    val onShare = callbacks.onShare
    val onOpenExternal = callbacks.onOpenExternal
    val onResetZoom = callbacks.onResetZoom
    val onPreviousEpisode = callbacks.onPreviousEpisode
    val onNextEpisode = callbacks.onNextEpisode
    val onSeekDelta = callbacks.onSeekDelta
    val onTogglePlayPause = callbacks.onTogglePlayPause
    val onSkipIntro = callbacks.onSkipIntro
    val onSliderChange = callbacks.onSliderChange
    val onSliderChangeFinished = callbacks.onSliderChangeFinished
    val context = LocalContext.current
    val saveScope = rememberCoroutineScope()

    AnimatedVisibility(
        visibleState = controlsVisibleState,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.7f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.8f),
                        ),
                    )
                ),
        ) {
            // Top App Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBackPressed) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = Color.White,
                    )
                }

                val titleText = if (slidesCount > 1) {
                    "(${currentSlideIndex + 1}/$slidesCount) ${currentSlide.fileName}"
                } else {
                    currentSlide.fileName
                }

                Text(
                    text = titleText,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (slidesCount > 1) {
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onOpenEpisodeList() }
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )

                if (slidesCount > 1) {
                    IconButton(onClick = onOpenEpisodeList) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                            contentDescription = stringResource(R.string.player_episode_list_title, slidesCount),
                            tint = Color.White,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                if (isDualBoostVisible) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenDualBoostDialog() },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = stringResource(R.string.player_smart_buffer_boost),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = stringResource(R.string.player_dual_boost_badge),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                if (currentSlide.isVideo || hasSubtitleTracks) {
                    IconButton(onClick = onOpenTracksSheet) {
                        Icon(
                            imageVector = Icons.Outlined.Subtitles,
                            contentDescription = stringResource(R.string.player_tracks_title),
                            tint = when {
                                hasActiveSubtitle -> MaterialTheme.colorScheme.primary
                                hasSubtitleTracks -> Color.White
                                else -> Color.White.copy(alpha = 0.78f)
                            },
                        )
                    }
                }

                IconButton(onClick = onOpenCastSheet) {
                    Icon(
                        imageVector = if (isCastActive) Icons.Default.CastConnected else Icons.Default.Cast,
                        contentDescription = stringResource(R.string.cast_pc_title),
                        tint = if (isCastActive) MaterialTheme.colorScheme.primary else Color.White,
                    )
                }

                IconButton(onClick = onCycleAspectRatio) {
                    Icon(
                        imageVector = Icons.Outlined.AspectRatio,
                        contentDescription = stringResource(aspectRatioMode.labelRes),
                        tint = if (aspectRatioMode != VideoAspectRatio.FIT) MaterialTheme.colorScheme.primary else Color.White,
                    )
                }

                IconButton(onClick = onToggleFullscreen) {
                    Icon(
                        imageVector = if (isLandscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = stringResource(
                            if (isLandscape) R.string.player_exit_fullscreen else R.string.player_fullscreen
                        ),
                        tint = if (isLandscapeVideo || isLandscape) MaterialTheme.colorScheme.primary else Color.White,
                    )
                }

                Box {
                    IconButton(onClick = { onShowOverflowMenuChange(true) }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.more_options),
                            tint = Color.White,
                        )
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { onShowOverflowMenuChange(false) },
                    ) {
                        if (currentSlide.isVideo || hasSelectableAudioTracks || hasSubtitleTracks) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.player_tracks_title)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Subtitles,
                                        contentDescription = null,
                                        tint = if (hasActiveSubtitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                },
                                onClick = {
                                    onShowOverflowMenuChange(false)
                                    onOpenTracksSheet()
                                },
                            )
                        }

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.audio_mixer_title)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = if (isMixerHighlighted) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onOpenAudioMixer()
                            },
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_identify_song)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onIdentifySong()
                            },
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.player_speed_label, playbackSpeed)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Speed,
                                    contentDescription = null,
                                    tint = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onOpenSpeedDialog()
                            },
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.player_skip_duration_title) + " (${skipDurationMs / 1000}s)") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.FastForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onOpenSkipDurationDialog()
                            },
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.cast_pc_title)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isCastActive) Icons.Default.CastConnected else Icons.Default.Cast,
                                    contentDescription = null,
                                    tint = if (isCastActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onOpenCastSheet()
                            },
                        )

                        DropdownMenuItem(
                            text = {
                                val baseLabel = stringResource(R.string.sleep_timer_title)
                                Text(
                                    text = when {
                                        sleepTimerDeadlineElapsedMs != null ->
                                            "$baseLabel (${formatSleepTimerCountdown(sleepTimerRemainingMs)})"
                                        sleepTimerEndOfEpisode -> "$baseLabel (1)"
                                        else -> baseLabel
                                    },
                                )
                            },
                            leadingIcon = {
                                val isTimerArmed = sleepTimerDeadlineElapsedMs != null || sleepTimerEndOfEpisode
                                Icon(
                                    imageVector = Icons.Default.Bedtime,
                                    contentDescription = null,
                                    tint = if (isTimerArmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onOpenSleepTimer()
                            },
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_pip)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.PictureInPictureAlt,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onPipRequested()
                            },
                        )

                        val isCurrentRarSaveReady = isCurrentRarRolling &&
                            currentRarToken != null &&
                            LocalZipStreamServer.isRollingSessionCompleted(currentRarToken)
                        if (isCurrentRarSaveReady) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.player_save_rar_episode)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                onClick = {
                                    onShowOverflowMenuChange(false)
                                    val tok = currentRarToken
                                    val name = currentSlide.fileName
                                    val isVid = currentSlide.isVideo
                                    val savingMsg = context.getString(R.string.player_save_rar_episode_saving)
                                    val savedFmt = context.getString(R.string.player_save_rar_episode_saved, name)
                                    val failedMsg = context.getString(R.string.player_save_rar_episode_failed)
                                    android.widget.Toast.makeText(context, savingMsg, android.widget.Toast.LENGTH_SHORT).show()
                                    saveScope.launch(Dispatchers.IO) {
                                        val savedUri = LocalZipStreamServer
                                            .saveRollingEpisodeToStorage(context, tok, name, isVid)
                                        withContext(Dispatchers.Main) {
                                            android.widget.Toast.makeText(
                                                context,
                                                if (savedUri != null) savedFmt else failedMsg,
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                },
                            )
                        }

                        val isCurrentRarSaveToPcEligible = isCurrentRarRolling &&
                            currentRarToken != null &&
                            (isCurrentRarSaveReady || liveRarProg?.isPcRelay == true)
                        if (isCurrentRarSaveToPcEligible) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.player_save_rar_episode_pc)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Computer,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                onClick = {
                                    onShowOverflowMenuChange(false)
                                    val tok = currentRarToken
                                    val name = currentSlide.fileName
                                    val savingMsg = context.getString(R.string.player_save_rar_episode_pc_saving)
                                    android.widget.Toast.makeText(context, savingMsg, android.widget.Toast.LENGTH_SHORT).show()
                                    saveScope.launch(Dispatchers.IO) {
                                        val res = LocalZipStreamServer.saveRollingEpisodeToPc(context, tok, name)
                                        withContext(Dispatchers.Main) {
                                            val hostLabel = res.hostName.ifBlank { "PC" }
                                            val savedName = res.filename.ifBlank { name }
                                            val msg = when {
                                                res.ok && res.immediate -> context.getString(
                                                    R.string.player_save_rar_episode_pc_saved,
                                                    hostLabel,
                                                    savedName,
                                                )
                                                res.ok -> context.getString(
                                                    R.string.player_save_rar_episode_pc_queued,
                                                    hostLabel,
                                                )
                                                else -> context.getString(
                                                    R.string.player_save_rar_episode_pc_failed,
                                                    res.error ?: "Error",
                                                )
                                            }
                                            android.widget.Toast.makeText(
                                                context,
                                                msg,
                                                android.widget.Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                },
                            )
                        }

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_file_info)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onInfoRequested()
                            },
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_share)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onShare()
                            },
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_open_external)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                onShowOverflowMenuChange(false)
                                onOpenExternal()
                            },
                        )
                    }
                }
            }

            // Zoom indicator badge
            if (videoScale > 1.05f) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.75f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
                        .padding(top = 58.dp)
                        .clickable { onResetZoom() },
                ) {
                    Text(
                        text = stringResource(
                            R.string.player_zoom_reset,
                            String.format(Locale.US, "%.1f", videoScale),
                        ),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            // Center Play / Pause / Replay / Forward / Next / Previous Controls
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (slidesCount > 1) {
                    IconButton(
                        onClick = onPreviousEpisode,
                        enabled = hasPrevious,
                        modifier = Modifier
                            .size(48.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = stringResource(R.string.player_previous_episode),
                            tint = if (hasPrevious) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                IconButton(
                    onClick = { onSeekDelta(-skipDurationMs) },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    SkipSeekIcon(
                        seconds = skipSeconds,
                        isForward = false,
                        contentDescription = stringResource(R.string.player_rewind_seconds, skipSeconds),
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(64.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                ) {
                    if (isBuffering && playbackErrorMessage == null && !isPlaying) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(30.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) R.string.action_pause else R.string.watch_queue_play
                            ),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }

                IconButton(
                    onClick = { onSeekDelta(skipDurationMs) },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    SkipSeekIcon(
                        seconds = skipSeconds,
                        isForward = true,
                        contentDescription = stringResource(R.string.player_forward_seconds, skipSeconds),
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }

                if (slidesCount > 1) {
                    IconButton(
                        onClick = onNextEpisode,
                        enabled = hasNext,
                        modifier = Modifier
                            .size(48.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = stringResource(R.string.player_next_episode),
                            tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }

            // Bottom Seekbar & Timer Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                if (liveRarProg != null) {
                    val writtenMb = String.format(Locale.US, "%.1f", liveRarProg.writtenBytes / (1024f * 1024f))
                    val totalMb = String.format(Locale.US, "%.1f", liveRarProg.totalBytes / (1024f * 1024f))
                    val detailText = when {
                        liveRarProg.writtenBytes > 0L && liveRarProg.totalBytes > 0L ->
                            stringResource(R.string.player_rar_buffering_progress, liveRarRelayTag, writtenMb, totalMb, liveRarPct)
                        liveRarProg.downloadedBytes > 0L -> {
                            val dlMb = String.format(Locale.US, "%.1f", liveRarProg.downloadedBytes / (1024f * 1024f))
                            stringResource(R.string.player_rar_downloading, liveRarRelayTag, dlMb)
                        }
                        else -> stringResource(R.string.player_rar_preparing_buffer, liveRarRelayTag)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = detailText,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val maxSeekAvailMs = LocalZipStreamServer.getMaxIndexedTimeMs(currentRarToken)
                        val seekHintLabel = when {
                            isCurrentMediaItemSeekable && maxSeekAvailMs > 0L ->
                                stringResource(R.string.player_rar_seek_up_to, DownloadFormatUtils.formatDuration(maxSeekAvailMs))
                            !isCurrentMediaItemSeekable ->
                                stringResource(R.string.player_rar_full_seek_at_100)
                            else -> null
                        }
                        if (seekHintLabel != null) {
                            Text(
                                text = seekHintLabel,
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 11.sp,
                            )
                        }
                    }
                    if (liveRarProg.totalBytes > 0L && liveRarProg.writtenBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { liveRarFraction },
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            trackColor = Color.White.copy(alpha = 0.2f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        )
                    } else {
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            trackColor = Color.White.copy(alpha = 0.2f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = DownloadFormatUtils.formatDuration(
                            if (isDraggingSlider) sliderPositionMs.toLong() else currentPositionMs
                        ),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = DownloadFormatUtils.formatDuration(durationMs),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )

                        Spacer(modifier = Modifier.width(8.dp))

                        if (durationMs >= 120_000L) {
                            Surface(
                                onClick = onSkipIntro,
                                shape = RoundedCornerShape(50),
                                color = Color.White.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            ) {
                                Text(
                                    text = stringResource(R.string.player_skip_intro_short),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))
                        }

                        IconButton(
                            onClick = onOpenAudioMixer,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = stringResource(R.string.audio_mixer_title),
                                tint = if (isMixerHighlighted) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        IconButton(
                            onClick = onToggleFullscreen,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = if (isLandscape) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = stringResource(
                                    if (isLandscape) R.string.player_exit_fullscreen else R.string.player_fullscreen
                                ),
                                tint = if (isLandscapeVideo || isLandscape) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                if (chapters.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    VideoChapterNavigationBar(
                        chapters = chapters,
                        activeChapter = activeChapter,
                        onPreviousChapter = callbacks.onPreviousChapter,
                        onNextChapter = callbacks.onNextChapter,
                        onOpenChaptersSheet = callbacks.onOpenChaptersSheet,
                    )
                }

                ChapterSponsorVideoSeekBar(
                    valueMs = if (isDraggingSlider) sliderPositionMs else currentPositionMs.toFloat(),
                    durationMs = durationMs,
                    bufferedPositionMs = state.bufferedPositionMs,
                    chapters = chapters,
                    sponsorSegments = sponsorSegments,
                    onValueChange = onSliderChange,
                    onValueChangeFinished = onSliderChangeFinished,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.VideoResumeAndAutoNextOverlays(
    isInPiP: Boolean,
    playbackErrorMessage: String?,
    controlsVisibleState: MutableTransitionState<Boolean>,
    resumePromptPosMs: Long?,
    autoResumedFromMs: Long?,
    durationMs: Long,
    currentPositionMs: Long,
    nextSlide: MediaSlide?,
    autoNextCancelledForSlide: Boolean,
    hasNext: Boolean,
    isPlaying: Boolean,
    onResumeFromSaved: (Long) -> Unit,
    onDismissResumePrompt: () -> Unit,
    onRestartFromBeginning: () -> Unit,
    onDismissRestartPrompt: () -> Unit,
    onPlayNextNow: () -> Unit,
    onCancelAutoNext: () -> Unit,
) {
    val showResumeBanner = !isInPiP && playbackErrorMessage == null &&
        (resumePromptPosMs != null || autoResumedFromMs != null)
    val pillBottomOffset by animateDpAsState(
        targetValue = if (controlsVisibleState.targetState) 118.dp else 28.dp,
        animationSpec = tween(durationMillis = 200),
        label = "resume_pill_bottom_offset",
    )
    AnimatedVisibility(
        visible = showResumeBanner,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(180)),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(150)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = pillBottomOffset, start = 16.dp, end = 16.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = Color(0xDE0E1018),
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (resumePromptPosMs != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onResumeFromSaved(resumePromptPosMs) }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                R.string.player_resume_pill_action,
                                DownloadFormatUtils.formatDuration(resumePromptPosMs),
                            ),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(
                        onClick = onDismissResumePrompt,
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cancel),
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                } else if (autoResumedFromMs != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onRestartFromBeginning() }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.player_restart_pill_action),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(
                        onClick = onDismissRestartPrompt,
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cancel),
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }

    val remainingMs = (durationMs - currentPositionMs).coerceAtLeast(0L)
    val showAutoNextCountdown = !isInPiP &&
        playbackErrorMessage == null &&
        !showResumeBanner &&
        !autoNextCancelledForSlide &&
        hasNext &&
        nextSlide != null &&
        isPlaying &&
        durationMs >= 30_000L &&
        remainingMs in 1L..5_500L
    val autoNextSeconds = ((remainingMs + 999L) / 1000L).toInt().coerceIn(1, 5)
    AnimatedVisibility(
        visible = showAutoNextCountdown,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(180)),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(150)),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(bottom = pillBottomOffset, start = 16.dp, end = 16.dp),
    ) {
        if (nextSlide != null) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xDE0E1018),
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.widthIn(max = 180.dp)) {
                        Text(
                            text = stringResource(R.string.player_auto_next_countdown, autoNextSeconds),
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = nextSlide.fileName.substringBeforeLast('.'),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        onClick = onPlayNextNow,
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = stringResource(R.string.player_auto_next_play_now),
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = onCancelAutoNext,
                        modifier = Modifier.size(26.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cancel),
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VideoPlaybackErrorOverlay(
    errorMessage: String,
    sourcePage: String?,
    onOpenSourceUrl: ((String) -> Unit)?,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth(0.88f),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(44.dp),
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (!sourcePage.isNullOrBlank()) {
                        Button(
                            onClick = {
                                if (onOpenSourceUrl != null) {
                                    onOpenSourceUrl(sourcePage)
                                } else {
                                    val mainAct = context.findMainActivity()
                                    if (mainAct != null) {
                                        MediaViewerHelper.openSourceUrl(mainAct, sourcePage) {
                                            mainAct.isNavigatingAwayFromViewer = it
                                        }
                                    } else {
                                        val intent = BrowserActivity.createIntent(context, sourcePage).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.player_open_source_page),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onRetry,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun VideoTracksSelectionSheet(
    exoPlayer: ExoPlayer,
    currentTracks: Tracks,
    audioTracks: List<MediaTrackOption>,
    subtitleTracks: List<MediaTrackOption>,
    hasActiveSubtitle: Boolean,
    isVideoSlide: Boolean,
    subtitleStylePreset: SubtitleStylePreset,
    subtitleSizePreset: SubtitleSizePreset,
    subtitleColorPreset: SubtitleColorPreset,
    subtitleBottomMarginPreset: SubtitleBottomMarginPreset,
    overrideEmbeddedSubtitleStyles: Boolean,
    subtitleDelayMs: Long,
    externalSubtitleName: String?,
    onSubtitleStyleSelected: (SubtitleStylePreset) -> Unit,
    onSubtitleSizeSelected: (SubtitleSizePreset) -> Unit,
    onSubtitleColorSelected: (SubtitleColorPreset) -> Unit,
    onSubtitleBottomMarginSelected: (SubtitleBottomMarginPreset) -> Unit,
    onOverrideEmbeddedStylesChanged: (Boolean) -> Unit,
    onSubtitleDelayChanged: (Long) -> Unit,
    onRemoveExternalSubtitle: () -> Unit,
    onOpenOnlineSubtitleSearch: () -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val tracksSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val tracksScrollState = rememberScrollState()
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = tracksSheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .preventSheetBounceOnScroll { tracksScrollState.canScrollBackward }
                .verticalScroll(
                    state = tracksScrollState,
                    overscrollEffect = null,
                )
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 14.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Subtitles,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.player_tracks_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (audioTracks.size > 1) {
                Text(
                    text = stringResource(R.string.player_audio_tracks_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                audioTracks.forEach { track ->
                    val selectAudio = {
                        PlayerTrackHelper.applyTrackSelection(
                            player = exoPlayer,
                            tracks = currentTracks,
                            trackType = C.TRACK_TYPE_AUDIO,
                            option = track,
                        )
                        onDismiss()
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = selectAudio)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = track.isSelected, onClick = selectAudio)
                        Text(
                            text = track.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }

            if (audioTracks.size > 1 && subtitleTracks.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            }

            if (subtitleTracks.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.player_subtitle_tracks_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                val isSubOff = !hasActiveSubtitle
                val disableSub = {
                    PlayerTrackHelper.applyTrackSelection(
                        player = exoPlayer,
                        tracks = currentTracks,
                        trackType = C.TRACK_TYPE_TEXT,
                        option = null,
                    )
                    onDismiss()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = disableSub)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = isSubOff, onClick = disableSub)
                    Text(
                        text = stringResource(R.string.player_subtitle_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                subtitleTracks.forEach { track ->
                    val selectSub = {
                        PlayerTrackHelper.applyTrackSelection(
                            player = exoPlayer,
                            tracks = currentTracks,
                            trackType = C.TRACK_TYPE_TEXT,
                            option = track,
                        )
                        onDismiss()
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = selectSub)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = track.isSelected, onClick = selectSub)
                        Text(
                            text = track.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }

            if (isVideoSlide) {
                if (!externalSubtitleName.isNullOrBlank()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Subtitles,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.player_external_subtitle_attached),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = externalSubtitleName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = onRemoveExternalSubtitle) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.player_external_subtitle_remove),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                Text(
                    text = stringResource(R.string.player_subtitle_sync_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val delaySteps = listOf(-500L to "-500", -100L to "-100")
                    delaySteps.forEach { (delta, label) ->
                        OutlinedButton(
                            onClick = { onSubtitleDelayChanged(subtitleDelayMs + delta) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (subtitleDelayMs != 0L) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .weight(1.35f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = subtitleDelayMs != 0L) { onSubtitleDelayChanged(0L) },
                    ) {
                        val formattedDelay = when {
                            subtitleDelayMs > 0L -> "+${subtitleDelayMs} ms"
                            subtitleDelayMs < 0L -> "${subtitleDelayMs} ms"
                            else -> "0 ms"
                        }
                        Text(
                            text = formattedDelay,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (subtitleDelayMs != 0L) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                        )
                    }
                    listOf(100L to "+100", 500L to "+500").forEach { (delta, label) ->
                        OutlinedButton(
                            onClick = { onSubtitleDelayChanged(subtitleDelayMs + delta) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
                if (subtitleDelayMs != 0L) {
                    Text(
                        text = stringResource(R.string.player_subtitle_sync_reset_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                Text(
                    text = stringResource(R.string.player_subtitle_appearance_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val styleOptions = listOf(
                        SubtitleStylePreset.OUTLINE to R.string.player_subtitle_style_outline,
                        SubtitleStylePreset.DROP_SHADOW to R.string.player_subtitle_style_shadow,
                        SubtitleStylePreset.SEMI_TRANSPARENT to R.string.player_subtitle_style_semi,
                        SubtitleStylePreset.BLACK_BOX to R.string.player_subtitle_style_box,
                    )
                    styleOptions.forEach { (preset, labelRes) ->
                        FilterChip(
                            selected = subtitleStylePreset == preset,
                            onClick = {
                                onSubtitleStyleSelected(preset)
                                UserPreferencesRepository.saveSubtitleStylePresetSync(context, preset)
                            },
                            label = { Text(stringResource(labelRes), maxLines = 1) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val sizeOptions = listOf(
                        SubtitleSizePreset.SMALL to R.string.player_subtitle_size_small,
                        SubtitleSizePreset.MEDIUM to R.string.player_subtitle_size_medium,
                        SubtitleSizePreset.LARGE to R.string.player_subtitle_size_large,
                        SubtitleSizePreset.EXTRA_LARGE to R.string.player_subtitle_size_xl,
                    )
                    sizeOptions.forEach { (preset, labelRes) ->
                        FilterChip(
                            selected = subtitleSizePreset == preset,
                            onClick = {
                                onSubtitleSizeSelected(preset)
                                UserPreferencesRepository.saveSubtitleSizePresetSync(context, preset)
                            },
                            label = { Text(stringResource(labelRes), maxLines = 1) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val colorOptions = listOf(
                        SubtitleColorPreset.WHITE to R.string.player_subtitle_color_white,
                        SubtitleColorPreset.YELLOW to R.string.player_subtitle_color_yellow,
                        SubtitleColorPreset.CYAN to R.string.player_subtitle_color_cyan,
                        SubtitleColorPreset.GREEN to R.string.player_subtitle_color_green,
                    )
                    colorOptions.forEach { (preset, labelRes) ->
                        FilterChip(
                            selected = subtitleColorPreset == preset,
                            onClick = {
                                onSubtitleColorSelected(preset)
                                UserPreferencesRepository.saveSubtitleColorPresetSync(context, preset)
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.colorInt))
                                )
                            },
                            label = { Text(stringResource(labelRes), maxLines = 1) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val marginOptions = listOf(
                        SubtitleBottomMarginPreset.LOW to R.string.player_subtitle_pos_low,
                        SubtitleBottomMarginPreset.NORMAL to R.string.player_subtitle_pos_normal,
                        SubtitleBottomMarginPreset.HIGH to R.string.player_subtitle_pos_high,
                        SubtitleBottomMarginPreset.EXTRA_HIGH to R.string.player_subtitle_pos_extra_high,
                    )
                    marginOptions.forEach { (preset, labelRes) ->
                        FilterChip(
                            selected = subtitleBottomMarginPreset == preset,
                            onClick = {
                                onSubtitleBottomMarginSelected(preset)
                                UserPreferencesRepository.saveSubtitleBottomMarginPresetSync(context, preset)
                            },
                            label = { Text(stringResource(labelRes), maxLines = 1) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            val next = !overrideEmbeddedSubtitleStyles
                            onOverrideEmbeddedStylesChanged(next)
                            UserPreferencesRepository.saveSubtitleOverrideEmbeddedStylesSync(context, next)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.player_subtitle_override_embedded_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.player_subtitle_override_embedded_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = overrideEmbeddedSubtitleStyles,
                        onCheckedChange = { checked ->
                            onOverrideEmbeddedStylesChanged(checked)
                            UserPreferencesRepository.saveSubtitleOverrideEmbeddedStylesSync(context, checked)
                        },
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                Button(
                    onClick = onOpenOnlineSubtitleSearch,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.player_search_online_subtitle))
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onPickExternalSubtitle,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Subtitles,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.player_load_external_subtitle))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun VideoEpisodeListSheet(
    slides: List<MediaSlide>,
    currentSlideIndex: Int,
    onEpisodeSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val episodeSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentSlideIndex.coerceAtLeast(0))
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val maxSheetHeight = (screenHeightDp * 0.85f).dp
    val maxEpisodeListHeight = minOf(420.dp, (screenHeightDp * 0.62f).dp)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = episodeSheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 14.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = stringResource(R.string.player_episode_list_title, slides.size),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${stringResource(R.string.player_now_playing)}: #${currentSlideIndex + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxEpisodeListHeight)
                    .preventSheetBounceOnScroll { listState.canScrollBackward },
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                itemsIndexed(slides) { idx, epSlide ->
                    val isCurrent = idx == currentSlideIndex
                    Card(
                        onClick = { onEpisodeSelected(idx) },
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 64.dp, height = 44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (epSlide.isVideo) Icons.Default.Videocam else Icons.Default.Audiotrack,
                                    contentDescription = null,
                                    tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp),
                                )
                                if (!epSlide.thumbnailUri.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(epSlide.thumbnailUri)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop,
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            text = "#${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    if (isCurrent) {
                                        Text(
                                            text = stringResource(R.string.player_now_playing),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (epSlide.fileSize > 0L) {
                                        Text(
                                            text = DownloadFormatUtils.formatBytes(epSlide.fileSize),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = epSlide.fileName,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (isCurrent) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DualBoostInfoDialog(
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
        },
        title = {
            Text(
                text = stringResource(R.string.dual_boost_dialog_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.dual_boost_dialog_status_active),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.dual_boost_dialog_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 20.sp,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(stringResource(R.string.dual_boost_dialog_btn))
            }
        },
    )
}
