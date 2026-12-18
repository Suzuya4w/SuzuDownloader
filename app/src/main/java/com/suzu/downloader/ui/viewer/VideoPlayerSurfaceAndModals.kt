package com.suzu.downloader.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.media.AudioManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.PlayerView
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MediaChapter
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.preferences.VideoResumeMode
import com.suzu.downloader.data.repository.VideoSubtitleRepository
import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.sniffer.OnlineSubtitleSearchClient
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.ui.components.AudioMixerBottomSheet
import com.suzu.downloader.ui.components.MusicSearchHeadsetWarningDialog
import com.suzu.downloader.ui.components.PcCastPickerBottomSheet
import com.suzu.downloader.ui.components.PcCastRemoteOverlay
import com.suzu.downloader.ui.components.SleepTimerBottomSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun VideoPlayerSurfaceAndGestures(
    context: Context,
    activity: Activity?,
    exoPlayer: ExoPlayer,
    currentSlide: MediaSlide,
    isInPiP: Boolean,
    isCurrentRarRolling: Boolean,
    currentRarToken: String?,
    rollingProgress: LocalZipStreamServer.RollingProgress?,
    streamDataSaverEnabled: Boolean,
    state: VideoPlayerState,
) {
    val videoTransformState = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (state.videoScale * zoomChange).coerceIn(1f, 4f)
        state.videoScale = newScale
        state.videoOffset = if (newScale > 1.05f) {
            val maxOffsetX = 800f * (newScale - 1f)
            val maxOffsetY = 800f * (newScale - 1f)
            Offset(
                x = (state.videoOffset.x + panChange.x).coerceIn(-maxOffsetX, maxOffsetX),
                y = (state.videoOffset.y + panChange.y).coerceIn(-maxOffsetY, maxOffsetY),
            )
        } else {
            Offset.Zero
        }
    }

    AndroidView(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (!isInPiP) {
                    val b = coords.boundsInWindow()
                    val w = (b.right - b.left).roundToInt()
                    val h = (b.bottom - b.top).roundToInt()
                    if (w > 0 && h > 0) {
                        state.videoSourceRect = Rect(
                            b.left.roundToInt(),
                            b.top.roundToInt(),
                            b.right.roundToInt(),
                            b.bottom.roundToInt(),
                        )
                    }
                }
            }
            .graphicsLayer(
                scaleX = state.videoScale,
                scaleY = state.videoScale,
                translationX = state.videoOffset.x,
                translationY = state.videoOffset.y,
            ),
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = state.aspectRatioMode.resizeMode
                player = exoPlayer
                applyPlayerSubtitleAppearance(
                    playerView = this,
                    stylePreset = state.subtitleStylePreset,
                    sizePreset = state.subtitleSizePreset,
                    colorPreset = state.subtitleColorPreset,
                    bottomMarginPreset = state.subtitleBottomMarginPreset,
                    overrideEmbeddedStyles = state.overrideEmbeddedSubtitleStyles,
                )
            }
        },
        update = { pv ->
            pv.player = exoPlayer
            pv.resizeMode = state.aspectRatioMode.resizeMode
            applyPlayerSubtitleAppearance(
                playerView = pv,
                stylePreset = state.subtitleStylePreset,
                sizePreset = state.subtitleSizePreset,
                colorPreset = state.subtitleColorPreset,
                bottomMarginPreset = state.subtitleBottomMarginPreset,
                overrideEmbeddedStyles = state.overrideEmbeddedSubtitleStyles,
            )
        },
        onRelease = { pv ->
            pv.player = null
        },
    )

    if (!currentSlide.isVideo) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                modifier = Modifier.size(110.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Audiotrack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(54.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = currentSlide.fileName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .transformable(
                state = videoTransformState,
                canPan = { state.videoScale > 1.05f },
            )
            .pointerInput(isInPiP, state.videoScale) {
                if (isInPiP) return@pointerInput
                detectTapGestures(
                    onTap = {
                        state.isControlsVisible = !state.isControlsVisible
                        if (state.isControlsVisible) {
                            state.controlsInteractionSeq++
                        }
                    },
                    onDoubleTap = { offset ->
                        if (state.videoScale > 1.05f) {
                            state.videoScale = 1f
                            state.videoOffset = Offset.Zero
                        } else {
                            val isLeft = offset.x < size.width / 2
                            val stepSec = (state.skipDurationMs / 1000L).toInt().coerceAtLeast(1)
                            if (isLeft) {
                                if (state.seekByDelta(
                                        context = context,
                                        exoPlayer = exoPlayer,
                                        deltaMs = -state.skipDurationMs,
                                        isCurrentRarRolling = isCurrentRarRolling,
                                        currentRarToken = currentRarToken,
                                        rollingProgress = rollingProgress,
                                        streamDataSaverEnabled = streamDataSaverEnabled,
                                    )
                                ) {
                                    state.doubleTapSeekForwardSec = 0
                                    state.doubleTapSeekBackwardSec += stepSec
                                    state.doubleTapSeekBackwardSeq++
                                }
                            } else {
                                if (state.seekByDelta(
                                        context = context,
                                        exoPlayer = exoPlayer,
                                        deltaMs = state.skipDurationMs,
                                        isCurrentRarRolling = isCurrentRarRolling,
                                        currentRarToken = currentRarToken,
                                        rollingProgress = rollingProgress,
                                        streamDataSaverEnabled = streamDataSaverEnabled,
                                    )
                                ) {
                                    state.doubleTapSeekBackwardSec = 0
                                    state.doubleTapSeekForwardSec += stepSec
                                    state.doubleTapSeekForwardSeq++
                                }
                            }
                            if (state.isControlsVisible) {
                                state.controlsInteractionSeq++
                            }
                        }
                    }
                )
            }
            .pointerInput(isInPiP, state.videoScale) {
                if (isInPiP || state.videoScale > 1.05f) return@pointerInput
                val edgeExclusionPx = 56.dp.toPx()
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        state.dragStartX = offset.x
                        state.volumeAccumulator = 0f
                        state.isDragInSystemEdgeZone =
                            offset.y < edgeExclusionPx || offset.y > (size.height - edgeExclusionPx)
                    },
                    onDragEnd = {
                        state.volumeAccumulator = 0f
                        state.isDragInSystemEdgeZone = false
                    },
                    onDragCancel = {
                        state.volumeAccumulator = 0f
                        state.isDragInSystemEdgeZone = false
                    },
                    onVerticalDrag = { change, dragAmount ->
                        if (state.isDragInSystemEdgeZone) return@detectVerticalDragGestures
                        change.consume()
                        val isLeft = state.dragStartX < size.width / 2
                        if (isLeft) {
                            val window = activity?.window
                            if (window != null) {
                                val lp = window.attributes
                                val currentB = if (lp.screenBrightness < 0f) {
                                    readSystemBrightnessNormalized(context)
                                } else {
                                    lp.screenBrightness
                                }
                                val delta = (-dragAmount / size.height.toFloat()) * 0.65f
                                val newB = (currentB + delta).coerceIn(0.01f, 1.0f)
                                lp.screenBrightness = newB
                                window.attributes = lp
                                state.volumeOverlay = null
                                state.brightnessOverlay = (newB * 100).toInt()
                                state.brightnessOverlaySeq++
                            }
                        } else {
                            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                            if (audioManager != null) {
                                val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                val currentV = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                state.volumeAccumulator += -dragAmount
                                val stepThreshold = (size.height / (maxOf(maxV, 1) * 1.6f)).coerceIn(28f, 70f)
                                var updatedV = currentV
                                while (state.volumeAccumulator >= stepThreshold) {
                                    state.volumeAccumulator -= stepThreshold
                                    updatedV = (updatedV + 1).coerceAtMost(maxV)
                                }
                                while (state.volumeAccumulator <= -stepThreshold) {
                                    state.volumeAccumulator += stepThreshold
                                    updatedV = (updatedV - 1).coerceAtLeast(0)
                                }
                                if (updatedV != currentV) {
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, updatedV, 0)
                                }
                                state.brightnessOverlay = null
                                state.volumeOverlay = (updatedV * 100 / maxOf(maxV, 1))
                                state.volumeOverlaySeq++
                            }
                        }
                    }
                )
            }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoPlayerModalsHost(
    context: Context,
    activity: Activity?,
    lifecycleOwner: LifecycleOwner,
    exoPlayer: ExoPlayer,
    castScope: CoroutineScope,
    slides: List<MediaSlide>,
    currentSlide: MediaSlide,
    headersMap: Map<String, Map<String, String>>,
    isInPiP: Boolean,
    isStreaming: Boolean,
    resumeMode: VideoResumeMode,
    isCurrentRarRolling: Boolean,
    currentRarToken: String?,
    rollingProgress: LocalZipStreamServer.RollingProgress?,
    streamDataSaverEnabled: Boolean,
    audioTracks: List<MediaTrackOption>,
    subtitleTracks: List<MediaTrackOption>,
    hasActiveSubtitle: Boolean,
    activeChapter: MediaChapter?,
    state: VideoPlayerState,
    onPlaybackSnapshot: (Int, Long) -> Unit,
    onNavigatingAway: (Boolean) -> Unit,
) {
    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { subUri ->
        if (subUri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.takePersistableUriPermission(subUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}

        val targetSlide = currentSlide
        castScope.launch {
            val displayName = withContext(Dispatchers.IO) {
                PlayerTrackHelper.resolveDisplayName(context, subUri)
            }
            val outcome = withContext(Dispatchers.IO) {
                VideoSubtitleRepository.importAndSaveExternalSubtitle(
                    context = context,
                    slide = targetSlide,
                    isStreaming = isStreaming,
                    sourceUri = subUri,
                    displayName = displayName,
                )
            }
            if (outcome == null || outcome.entry.localFilePath.isNullOrBlank()) {
                Toast.makeText(
                    context,
                    context.getString(R.string.player_subtitle_import_failed),
                    Toast.LENGTH_SHORT,
                ).show()
                return@launch
            }
            val localFile = java.io.File(outcome.entry.localFilePath)
            val finalLabel = outcome.entry.displayName ?: displayName
            val subConfig = PlayerTrackHelper.buildSubtitleConfiguration(
                uri = Uri.fromFile(localFile),
                displayName = finalLabel,
                fallbackLabel = context.getString(R.string.player_subtitle_tracks_section),
                explicitMimeType = outcome.entry.mimeType,
            )
            state.externalSubtitles[targetSlide.mediaUri] = subConfig
            state.externalSubtitleNames[targetSlide.mediaUri] = finalLabel ?: localFile.name

            val idx = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
            val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.playWhenReady
            val updatedItems = slides.map { s ->
                PlayerTrackHelper.buildMediaItem(s, state.externalSubtitles[s.mediaUri])
            }
            exoPlayer.setMediaItems(updatedItems, idx, resumePos)
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
            state.showTracksSheet = false

            if (outcome.wasConvertedToUtf8) {
                Toast.makeText(
                    context,
                    context.getString(R.string.player_subtitle_converted_utf8, outcome.detectedCharset),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            val activeCast = state.activeCastRelay
            if (activeCast != null) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val text = localFile.readText(Charsets.UTF_8)
                        RarRelayClient.uploadCastSubtitle(
                            relay = activeCast,
                            fileName = finalLabel ?: localFile.name,
                            utf8Content = text,
                            itemIndex = state.currentSlideIndex,
                            delayMs = state.subtitleDelayMs,
                        )
                    }
                }
            }
        }
    }

    val currentRelayForUi = state.activeCastRelay
    val currentCastStatusForUi = state.castStatus
    if (currentRelayForUi != null && currentCastStatusForUi != null && !isInPiP) {
        PcCastRemoteOverlay(
            relay = currentRelayForUi,
            status = currentCastStatusForUi,
            slideTitle = currentSlide.fileName,
            episodeIndex = state.currentSlideIndex,
            totalEpisodes = slides.size,
            onTogglePlayPause = {
                castScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "toggle")
                    }
                    if (updated != null) state.castStatus = updated
                }
            },
            onSeekToSec = { targetSec ->
                castScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "seek", targetSec)
                    }
                    if (updated != null) state.castStatus = updated
                }
            },
            onSeekDeltaSec = { deltaSec ->
                castScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "seek_delta", deltaSec)
                    }
                    if (updated != null) state.castStatus = updated
                }
            },
            onPreviousEpisode = if (state.currentSlideIndex > 0) {
                {
                    val prevIdx = state.currentSlideIndex - 1
                    state.currentSlideIndex = prevIdx
                    if (currentCastStatusForUi.totalItems > 1) {
                        castScope.launch {
                            val updated = withContext(Dispatchers.IO) {
                                RarRelayClient.sendPcCastCommand(currentRelayForUi, "prev")
                            }
                            if (updated != null) state.castStatus = updated
                        }
                    } else {
                        state.startCastForSlide(
                            context = context,
                            exoPlayer = exoPlayer,
                            castScope = castScope,
                            slides = slides,
                            headersMap = headersMap,
                            relay = currentRelayForUi,
                            pref = state.activeCastPlayerPref,
                            targetIndex = prevIdx,
                            startPosMs = 0L,
                        )
                    }
                }
            } else null,
            onNextEpisode = if (state.currentSlideIndex < slides.lastIndex) {
                {
                    val nextIdx = state.currentSlideIndex + 1
                    state.currentSlideIndex = nextIdx
                    if (currentCastStatusForUi.totalItems > 1) {
                        castScope.launch {
                            val updated = withContext(Dispatchers.IO) {
                                RarRelayClient.sendPcCastCommand(currentRelayForUi, "next")
                            }
                            if (updated != null) state.castStatus = updated
                        }
                    } else {
                        state.startCastForSlide(
                            context = context,
                            exoPlayer = exoPlayer,
                            castScope = castScope,
                            slides = slides,
                            headersMap = headersMap,
                            relay = currentRelayForUi,
                            pref = state.activeCastPlayerPref,
                            targetIndex = nextIdx,
                            startPosMs = 0L,
                        )
                    }
                }
            } else null,
            onVolumeChange = { vol ->
                castScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "volume", vol)
                    }
                    if (updated != null) state.castStatus = updated
                }
            },
            onToggleMute = {
                castScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "mute")
                    }
                    if (updated != null) state.castStatus = updated
                }
            },
            onTogglePcFullscreen = {
                castScope.launch {
                    withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "fullscreen")
                    }
                }
            },
            onSetSpeed = { spd ->
                castScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "speed", spd)
                    }
                    if (updated != null) state.castStatus = updated
                }
            },
            onSelectSubTrack = { sid ->
                castScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "sub_track", sid)
                    }
                    if (updated != null) state.castStatus = updated
                }
            },
            onSelectAudioTrack = { aid ->
                castScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(currentRelayForUi, "audio_track", aid)
                    }
                    if (updated != null) state.castStatus = updated
                }
            },
            onOpenCastPicker = { state.showCastSheet = true },
            onDisconnect = {
                state.stopActiveCast(
                    context = context,
                    exoPlayer = exoPlayer,
                    castScope = castScope,
                    slides = slides,
                    isStreaming = isStreaming,
                    resumeMode = resumeMode,
                    onPlaybackSnapshot = onPlaybackSnapshot,
                    isCurrentRarRolling = isCurrentRarRolling,
                    currentRarToken = currentRarToken,
                    rollingProgress = rollingProgress,
                    streamDataSaverEnabled = streamDataSaverEnabled,
                    resumeOnPhone = true,
                )
            },
        )
    }

    if (state.showCastSheet) {
        PcCastPickerBottomSheet(
            activeRelay = state.activeCastRelay,
            activePlayer = state.castStatus?.player,
            isBusy = state.isCastBusy,
            onDismiss = { state.showCastSheet = false },
            onStartCast = { relay, pref ->
                val resumeFromMs = if (state.activeCastRelay != null && state.castStatus != null) {
                    ((state.castStatus?.positionSec ?: 0.0) * 1000.0).toLong()
                } else {
                    exoPlayer.currentPosition.coerceAtLeast(0L)
                }
                state.startCastForSlide(
                    context = context,
                    exoPlayer = exoPlayer,
                    castScope = castScope,
                    slides = slides,
                    headersMap = headersMap,
                    relay = relay,
                    pref = pref,
                    targetIndex = state.currentSlideIndex,
                    startPosMs = resumeFromMs,
                )
            },
            onStopCast = {
                state.stopActiveCast(
                    context = context,
                    exoPlayer = exoPlayer,
                    castScope = castScope,
                    slides = slides,
                    isStreaming = isStreaming,
                    resumeMode = resumeMode,
                    onPlaybackSnapshot = onPlaybackSnapshot,
                    isCurrentRarRolling = isCurrentRarRolling,
                    currentRarToken = currentRarToken,
                    rollingProgress = rollingProgress,
                    streamDataSaverEnabled = streamDataSaverEnabled,
                    resumeOnPhone = true,
                )
            },
        )
    }

    if (state.showSpeedDialog) {
        PlaybackSpeedDialog(
            playbackSpeed = state.playbackSpeed,
            onSpeedSelected = { spd ->
                state.playbackSpeed = spd
                exoPlayer.setPlaybackSpeed(spd)
            },
            onDismissRequest = { state.showSpeedDialog = false },
        )
    }

    if (state.showAudioMixerSheet) {
        AudioMixerBottomSheet(
            onDismiss = { state.showAudioMixerSheet = false },
            onStreamVolumeChanged = { vol -> exoPlayer.volume = vol },
        )
    }

    if (state.showTracksSheet) {
        VideoTracksSelectionSheet(
            exoPlayer = exoPlayer,
            currentTracks = state.currentTracks,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            hasActiveSubtitle = hasActiveSubtitle,
            isVideoSlide = currentSlide.isVideo,
            subtitleStylePreset = state.subtitleStylePreset,
            subtitleSizePreset = state.subtitleSizePreset,
            subtitleColorPreset = state.subtitleColorPreset,
            subtitleBottomMarginPreset = state.subtitleBottomMarginPreset,
            overrideEmbeddedSubtitleStyles = state.overrideEmbeddedSubtitleStyles,
            subtitleDelayMs = state.subtitleDelayMs,
            externalSubtitleName = state.externalSubtitleNames[currentSlide.mediaUri],
            onSubtitleStyleSelected = { state.subtitleStylePreset = it },
            onSubtitleSizeSelected = { state.subtitleSizePreset = it },
            onSubtitleColorSelected = { state.subtitleColorPreset = it },
            onSubtitleBottomMarginSelected = { state.subtitleBottomMarginPreset = it },
            onOverrideEmbeddedStylesChanged = { state.overrideEmbeddedSubtitleStyles = it },
            onSubtitleDelayChanged = { newDelayMs ->
                val clamped = VideoSubtitleRepository.clampDelayMs(newDelayMs)
                state.subtitleDelayMs = clamped
                state.subtitleDelayMsRef.set(clamped)
                val targetSlide = currentSlide
                val activeCast = state.activeCastRelay
                castScope.launch(Dispatchers.IO) {
                    VideoSubtitleRepository.saveDelayMs(context, targetSlide, isStreaming, clamped)
                    if (activeCast != null) {
                        RarRelayClient.sendPcCastCommand(activeCast, "sub_delay", clamped / 1000.0)
                    }
                }
            },
            onRemoveExternalSubtitle = {
                val targetSlide = currentSlide
                state.externalSubtitles.remove(targetSlide.mediaUri)
                state.externalSubtitleNames.remove(targetSlide.mediaUri)
                castScope.launch(Dispatchers.IO) {
                    VideoSubtitleRepository.clearExternalSubtitle(context, targetSlide, isStreaming)
                }
                val idx = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
                val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val wasPlaying = exoPlayer.playWhenReady
                val updatedItems = slides.map { s ->
                    PlayerTrackHelper.buildMediaItem(s, state.externalSubtitles[s.mediaUri])
                }
                exoPlayer.setMediaItems(updatedItems, idx, resumePos)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = wasPlaying
            },
            onOpenOnlineSubtitleSearch = {
                state.showTracksSheet = false
                state.showOnlineSubtitleSearchSheet = true
            },
            onPickExternalSubtitle = {
                subtitlePickerLauncher.launch(
                    arrayOf(
                        "application/x-subrip",
                        "text/vtt",
                        "text/plain",
                        "application/octet-stream",
                        "*/*",
                    )
                )
            },
            onDismiss = { state.showTracksSheet = false },
        )
    }

    if (state.showOnlineSubtitleSearchSheet) {
        OnlineSubtitleSearchSheet(
            videoFileName = currentSlide.fileName,
            downloadingId = state.downloadingOnlineSubId,
            onDownloadAndAttach = { candidate ->
                val targetSlide = currentSlide
                state.downloadingOnlineSubId = candidate.id
                castScope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        val rawBytes = OnlineSubtitleSearchClient.downloadSubtitleBytes(candidate.downloadUrl)
                            ?: return@withContext null
                        VideoSubtitleRepository.saveNormalizedExternalSubtitleBytes(
                            context = context,
                            slide = targetSlide,
                            isStreaming = isStreaming,
                            rawBytes = rawBytes,
                            displayName = candidate.fileName,
                        )
                    }
                    state.downloadingOnlineSubId = null
                    if (outcome == null || outcome.entry.localFilePath.isNullOrBlank()) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.player_subtitle_search_download_failed),
                            Toast.LENGTH_SHORT,
                        ).show()
                        return@launch
                    }
                    val localFile = java.io.File(outcome.entry.localFilePath)
                    val finalLabel = outcome.entry.displayName ?: candidate.fileName
                    val subConfig = PlayerTrackHelper.buildSubtitleConfiguration(
                        uri = Uri.fromFile(localFile),
                        displayName = finalLabel,
                        fallbackLabel = context.getString(R.string.player_subtitle_tracks_section),
                        explicitMimeType = outcome.entry.mimeType,
                    )
                    state.externalSubtitles[targetSlide.mediaUri] = subConfig
                    state.externalSubtitleNames[targetSlide.mediaUri] = finalLabel

                    val idx = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
                    val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val wasPlaying = exoPlayer.playWhenReady
                    val updatedItems = slides.map { s ->
                        PlayerTrackHelper.buildMediaItem(s, state.externalSubtitles[s.mediaUri])
                    }
                    exoPlayer.setMediaItems(updatedItems, idx, resumePos)
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .build()
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = wasPlaying
                    state.showOnlineSubtitleSearchSheet = false

                    Toast.makeText(
                        context,
                        context.getString(R.string.player_subtitle_search_applied, finalLabel),
                        Toast.LENGTH_SHORT,
                    ).show()

                    val activeCast = state.activeCastRelay
                    if (activeCast != null) {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val text = localFile.readText(Charsets.UTF_8)
                                RarRelayClient.uploadCastSubtitle(
                                    relay = activeCast,
                                    fileName = finalLabel,
                                    utf8Content = text,
                                    itemIndex = state.currentSlideIndex,
                                    delayMs = state.subtitleDelayMs,
                                )
                            }
                        }
                    }
                }
            },
            onDismiss = {
                if (state.downloadingOnlineSubId == null) {
                    state.showOnlineSubtitleSearchSheet = false
                }
            },
        )
    }

    if (state.showChaptersSheet && state.chapters.isNotEmpty()) {
        VideoChaptersBottomSheet(
            chapters = state.chapters,
            activeChapterIndex = activeChapter?.index ?: 0,
            onChapterSelected = { selectedChapter ->
                state.safeSeekTo(
                    context = context,
                    exoPlayer = exoPlayer,
                    requestedPosMs = selectedChapter.startMs,
                    seekParams = SeekParameters.CLOSEST_SYNC,
                    isCurrentRarRolling = isCurrentRarRolling,
                    currentRarToken = currentRarToken,
                    rollingProgress = rollingProgress,
                    streamDataSaverEnabled = streamDataSaverEnabled,
                )
                state.showChaptersSheet = false
            },
            onDismiss = { state.showChaptersSheet = false },
        )
    }

    if (state.showEpisodeListSheet && slides.size > 1) {
        VideoEpisodeListSheet(
            slides = slides,
            currentSlideIndex = state.currentSlideIndex,
            onEpisodeSelected = { idx ->
                exoPlayer.seekTo(idx, 0L)
                exoPlayer.prepare()
                exoPlayer.play()
                state.currentSlideIndex = idx
                state.playbackErrorMessage = null
                state.showEpisodeListSheet = false
            },
            onDismiss = { state.showEpisodeListSheet = false },
        )
    }

    if (state.showDualBoostDialog) {
        DualBoostInfoDialog(
            onDismiss = { state.showDualBoostDialog = false },
        )
    }

    if (state.showSleepTimerSheet) {
        val isTimerArmed = state.sleepTimerDeadlineElapsedMs != null || state.sleepTimerEndOfEpisode
        SleepTimerBottomSheet(
            isActive = isTimerArmed,
            remainingMs = state.sleepTimerRemainingMs,
            endOfCurrentItem = state.sleepTimerEndOfEpisode,
            endOfItemLabel = stringResource(R.string.sleep_timer_end_of_episode),
            onSelectMinutes = { minutes ->
                state.sleepTimerEndOfEpisode = false
                val durMs = minutes.coerceIn(1, 720) * 60_000L
                state.sleepTimerDeadlineElapsedMs = android.os.SystemClock.elapsedRealtime() + durMs
                state.sleepTimerRemainingMs = durMs
            },
            onExtend5Minutes = {
                val now = android.os.SystemClock.elapsedRealtime()
                val base = maxOf(now, state.sleepTimerDeadlineElapsedMs ?: now)
                val nextDeadline = base + 5 * 60_000L
                state.sleepTimerEndOfEpisode = false
                state.sleepTimerDeadlineElapsedMs = nextDeadline
                state.sleepTimerRemainingMs = (nextDeadline - now).coerceAtLeast(0L)
            },
            onSelectEndOfItem = {
                state.sleepTimerDeadlineElapsedMs = null
                state.sleepTimerRemainingMs = 0L
                state.sleepTimerEndOfEpisode = true
            },
            onCancelTimer = {
                state.sleepTimerDeadlineElapsedMs = null
                state.sleepTimerRemainingMs = 0L
                state.sleepTimerEndOfEpisode = false
            },
            onDismiss = { state.showSleepTimerSheet = false },
        )
    }

    if (state.showSkipDurationDialog) {
        PlayerSkipDurationDialog(
            currentSkipDurationMs = state.skipDurationMs,
            onSkipDurationSelected = { durationMs ->
                state.skipDurationMs = durationMs
                UserPreferencesRepository.savePlayerSkipDurationMsSync(context, durationMs)
            },
            onDismissRequest = { state.showSkipDurationDialog = false },
        )
    }

    if (state.showMusicSearchHeadsetDialog) {
        MusicSearchHeadsetWarningDialog(
            onDismiss = { state.showMusicSearchHeadsetDialog = false },
            onContinueAnyway = {
                state.showMusicSearchHeadsetDialog = false
                state.triggerIdentifySong(
                    context = context,
                    activity = activity,
                    lifecycleOwner = lifecycleOwner,
                    exoPlayer = exoPlayer,
                    isInPiP = isInPiP,
                    onNavigatingAway = onNavigatingAway,
                    bypassHeadsetCheck = true,
                )
            },
        )
    }
}
