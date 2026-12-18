package com.suzu.downloader.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.util.Rational
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.suzu.downloader.R
import com.suzu.downloader.data.model.SponsorCategory
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.preferences.VideoResumeMode
import com.suzu.downloader.data.repository.VideoPlaybackPositionRepository
import com.suzu.downloader.data.repository.VideoSubtitleRepository
import com.suzu.downloader.music.SponsorBlockClient
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.sniffer.LocalLanMediaServer
import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.sniffer.MediaChapterParser
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.util.MusicSearchHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

@Composable
internal fun VideoPlayerUiTimersEffects(
    context: Context,
    state: VideoPlayerState,
    currentSlide: MediaSlide,
    safeSlideIndex: Int,
    headersMap: Map<String, Map<String, String>>,
    chapterMarkersEnabled: Boolean,
    sponsorBlockEnabled: Boolean,
    sponsorBlockCategories: Set<SponsorCategory>,
    isCurrentRarRolling: Boolean,
    currentRarToken: String?,
    isCurrentRarCompleted: Boolean,
    rollingProgress: LocalZipStreamServer.RollingProgress?,
    onSlideChanged: (MediaSlide) -> Unit,
) {
    LaunchedEffect(safeSlideIndex, currentSlide.mediaUri) {
        state.autoNextCancelledForSlide = false
        onSlideChanged(currentSlide)
    }

    LaunchedEffect(state.isControlsVisible) {
        state.controlsVisibleState.targetState = state.isControlsVisible
    }

    LaunchedEffect(currentSlide.mediaUri) {
        state.resetPerSlideState()
    }

    LaunchedEffect(state.brightnessOverlaySeq) {
        if (state.brightnessOverlaySeq > 0 && state.brightnessOverlay != null) {
            delay(1500L)
            state.brightnessOverlay = null
        }
    }

    LaunchedEffect(state.volumeOverlaySeq) {
        if (state.volumeOverlaySeq > 0 && state.volumeOverlay != null) {
            delay(1500L)
            state.volumeOverlay = null
        }
    }

    LaunchedEffect(state.doubleTapSeekForwardSeq) {
        if (state.doubleTapSeekForwardSeq > 0 && state.doubleTapSeekForwardSec > 0) {
            delay(800L)
            state.doubleTapSeekForwardSec = 0
        }
    }

    LaunchedEffect(state.doubleTapSeekBackwardSeq) {
        if (state.doubleTapSeekBackwardSeq > 0 && state.doubleTapSeekBackwardSec > 0) {
            delay(800L)
            state.doubleTapSeekBackwardSec = 0
        }
    }

    LaunchedEffect(state.rarSeekNoticeSeq) {
        if (state.rarSeekNoticeSeq > 0 && state.rarSeekNoticeMessage != null) {
            delay(2200L)
            state.rarSeekNoticeMessage = null
        }
    }

    LaunchedEffect(state.lastSkippedBannerSeq) {
        if (state.lastSkippedBannerSeq > 0 && state.lastSkippedSegmentBanner != null) {
            delay(4500L)
            state.lastSkippedSegmentBanner = null
        }
    }

    LaunchedEffect(currentSlide.mediaUri, currentSlide.sourceUrl, sponsorBlockEnabled, sponsorBlockCategories) {
        if (!sponsorBlockEnabled || sponsorBlockCategories.isEmpty()) {
            state.sponsorSegments = emptyList()
            return@LaunchedEffect
        }
        val videoId = SponsorBlockClient.extractYouTubeVideoId(currentSlide.sourceUrl, currentSlide.mediaUri)
        if (videoId == null) {
            state.sponsorSegments = emptyList()
            return@LaunchedEffect
        }
        state.sponsorSegments = SponsorBlockClient.fetchSegments(
            videoId = videoId,
            enabledCategories = sponsorBlockCategories,
        )
    }

    LaunchedEffect(currentSlide.mediaUri, chapterMarkersEnabled, state.durationMs, isCurrentRarCompleted) {
        if (!chapterMarkersEnabled || !currentSlide.isVideo) {
            state.chapters = emptyList()
            return@LaunchedEffect
        }
        val slideHeaders = headersMap[currentSlide.mediaUri].orEmpty()
        state.chapters = MediaChapterParser.extractChapters(
            context = context,
            mediaUri = currentSlide.mediaUri,
            headers = slideHeaders,
            durationHintMs = state.durationMs,
            forceRefresh = isCurrentRarCompleted,
        )
    }

    LaunchedEffect(currentRarToken, isCurrentRarRolling) {
        LocalZipStreamServer.setActivePlaybackToken(
            if (isCurrentRarRolling) currentRarToken else null
        )
    }

    LaunchedEffect(rollingProgress, isCurrentRarRolling, currentRarToken) {
        val progress = rollingProgress
        val matchesCurrent = currentRarToken == null || progress?.token == currentRarToken
        val err = if (matchesCurrent) progress?.errorMessage else null
        if (isCurrentRarRolling && !err.isNullOrBlank() && state.playbackErrorMessage == null && err != "Dibatalkan") {
            state.playbackErrorMessage = err
            state.isBuffering = false
        }
    }
}

@Composable
internal fun VideoPlayerPlaybackEffects(
    context: Context,
    activity: Activity?,
    lifecycleOwner: LifecycleOwner,
    exoPlayer: ExoPlayer,
    slides: List<MediaSlide>,
    safeInitialIndex: Int,
    currentSlide: MediaSlide,
    isInPiP: Boolean,
    isStreaming: Boolean,
    forcePause: Boolean,
    initialPositionMs: Long,
    initialPlayWhenReady: Boolean,
    resumeMode: VideoResumeMode,
    streamVolume: Float,
    streamDataSaverEnabled: Boolean,
    rarInstantStartMkvEnabled: Boolean,
    sponsorBlockEnabled: Boolean,
    sponsorBlockAutoSkip: Boolean,
    isCurrentRarRolling: Boolean,
    currentRarToken: String?,
    rollingProgress: LocalZipStreamServer.RollingProgress?,
    dataSourceFactory: DualNetworkDataSourceFactory?,
    bufferedDurationMs: AtomicLong,
    state: VideoPlayerState,
    onPlaybackSnapshot: (Int, Long) -> Unit,
    onPiPConfigChanged: (Boolean, Rational, Rect?) -> Unit,
    onNavigatingAway: (Boolean) -> Unit,
) {
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                val lp = win.attributes
                if (lp.screenBrightness >= 0f) {
                    lp.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    win.attributes = lp
                }
            }
        }
    }

    LaunchedEffect(currentSlide.mediaUri, isStreaming) {
        val savedDelay = VideoSubtitleRepository.getSavedSubtitle(context, currentSlide, isStreaming)?.delayMs ?: 0L
        state.subtitleDelayMs = savedDelay
        state.subtitleDelayMsRef.set(savedDelay)
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            val buf = exoPlayer.totalBufferedDuration.coerceAtLeast(0L)
            bufferedDurationMs.set(buf)
            if (state.isBuffering && (exoPlayer.isPlaying || exoPlayer.playbackState == Player.STATE_READY)) {
                state.isBuffering = false
            }
            if (dataSourceFactory?.isBoostDisabled?.get() == true && !state.isBoostDisabledState) {
                state.isBoostDisabledState = true
            }
            delay(500)
        }
    }

    LaunchedEffect(
        rollingProgress?.isCompleted,
        currentRarToken,
        isCurrentRarRolling,
        rarInstantStartMkvEnabled,
        state.currentSlideIndex,
        slides,
    ) {
        val tok = currentRarToken ?: return@LaunchedEffect
        val prog = rollingProgress
        val isDone = (prog != null && prog.token == tok && prog.isCompleted) ||
            LocalZipStreamServer.isRollingSessionCompleted(tok)
        if (isCurrentRarRolling && isDone) {
            val nextSlideUri = slides.getOrNull(state.currentSlideIndex + 1)?.mediaUri
            if (nextSlideUri != null && nextSlideUri.contains("/rar-cache/")) {
                val nextTok = LocalZipStreamServer.extractTokenFromLocalUri(nextSlideUri)
                LocalZipStreamServer.triggerMarathonPreload(
                    nextToken = nextTok,
                    expectedActiveToken = tok,
                )
            }
        }
        if (isCurrentRarRolling &&
            rarInstantStartMkvEnabled &&
            isDone &&
            state.unlockedRarSeekTokens.add(tok)
        ) {
            val idx = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.playWhenReady
            val updatedItems = slides.map { s ->
                PlayerTrackHelper.buildMediaItem(s, state.externalSubtitles[s.mediaUri])
            }
            exoPlayer.setMediaItems(updatedItems, idx, pos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
            state.rarSeekNoticeMessage = context.getString(R.string.player_rar_buffering_done)
            state.rarSeekNoticeSeq++
        }
    }

    LaunchedEffect(forcePause) {
        if (forcePause) {
            exoPlayer.pause()
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val listener = createVideoPlayerListener(
            context = context,
            exoPlayer = exoPlayer,
            slides = slides,
            state = state,
            isCurrentRarRollingProvider = { isCurrentRarRolling },
            currentRarTokenProvider = { currentRarToken },
        )
        exoPlayer.addListener(listener)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = initialPlayWhenReady && state.activeCastRelay == null && state.savedCastHostPort.isNullOrBlank()

        val observer = createVideoLifecycleObserver(
            context = context,
            activity = activity,
            exoPlayer = exoPlayer,
            slides = slides,
            isStreaming = isStreaming,
            resumeMode = resumeMode,
            isInPiPProvider = { isInPiP },
            state = state,
            onPlaybackSnapshot = onPlaybackSnapshot,
            onNavigatingAway = onNavigatingAway,
        )
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            if (resumeMode != VideoResumeMode.OFF) {
                val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val curDur = exoPlayer.duration.coerceAtLeast(0L)
                val activeIdx = exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
                if (curDur > 0L) {
                    slides.getOrNull(activeIdx)?.let { activeSlide ->
                        VideoPlaybackPositionRepository.recordPosition(context, activeSlide, isStreaming, curPos, curDur)
                    }
                }
            }
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(
        state.isPlaying,
        currentSlide.isVideo,
        isStreaming,
        state.videoAspectRational,
        state.videoSourceRect,
        isInPiP,
        state.isSearchingMusic,
    ) {
        val allowAutoPiP = (currentSlide.isVideo || isStreaming) && state.isPlaying && !isInPiP && !state.isSearchingMusic
        onPiPConfigChanged(allowAutoPiP, state.videoAspectRational, state.videoSourceRect)
    }

    DisposableEffect(Unit) {
        LocalZipStreamServer.cancelDeferredRollingCleanup()
        onDispose {
            if (state.isSearchingMusic) {
                state.isSearchingMusic = false
                MusicSearchHelper.stopActiveSession()
                PlaybackService.setSearchingMusicMode(false)
                onNavigatingAway(false)
            }
            onPiPConfigChanged(false, Rational(16, 9), null)
            LocalZipStreamServer.scheduleDeferredRollingCleanup()
        }
    }

    LaunchedEffect(isInPiP, lifecycleOwner, state.isSearchingMusic) {
        if (!isInPiP && !state.isSearchingMusic && !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            exoPlayer.pause()
        }
    }

    LaunchedEffect(
        exoPlayer,
        state.currentSlideIndex,
        state.isBuffering,
        state.hasRenderedFirstFrame,
        state.playbackErrorMessage,
    ) {
        if (!state.isBuffering && !state.hasRenderedFirstFrame && state.playbackErrorMessage == null &&
            exoPlayer.playbackState == Player.STATE_READY && exoPlayer.playWhenReady
        ) {
            delay(900)
            if (exoPlayer.playbackState == Player.STATE_READY && exoPlayer.playWhenReady &&
                !state.hasRenderedFirstFrame && exoPlayer.currentPosition <= 50L
            ) {
                exoPlayer.setSeekParameters(SeekParameters.NEXT_SYNC)
                exoPlayer.seekTo(1L)
                exoPlayer.play()
                delay(500)
                exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
            }
        }
    }

    LaunchedEffect(exoPlayer, streamVolume) {
        exoPlayer.volume = streamVolume
    }

    LaunchedEffect(state.sleepTimerDeadlineElapsedMs, state.activeCastRelay) {
        val deadline = state.sleepTimerDeadlineElapsedMs ?: run {
            state.sleepTimerRemainingMs = 0L
            return@LaunchedEffect
        }
        while (true) {
            val rem = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            state.sleepTimerRemainingMs = rem
            if (rem <= 0L) {
                state.sleepTimerDeadlineElapsedMs = null
                state.sleepTimerEndOfEpisode = false
                val relay = state.activeCastRelay
                if (relay != null) {
                    val updated = withContext(Dispatchers.IO) {
                        RarRelayClient.sendPcCastCommand(relay, "pause")
                    }
                    if (updated != null) state.castStatus = updated
                } else {
                    val baseVol = streamVolume
                    if (exoPlayer.isPlaying && baseVol > 0.05f) {
                        for (step in 8 downTo 1) {
                            exoPlayer.volume = baseVol * (step.toFloat() / 8f)
                            delay(200L)
                        }
                    }
                    exoPlayer.pause()
                    exoPlayer.volume = baseVol
                }
                Toast.makeText(
                    context,
                    context.getString(R.string.sleep_timer_triggered),
                    Toast.LENGTH_SHORT,
                ).show()
                break
            }
            delay(minOf(1000L, rem))
        }
    }

    LaunchedEffect(
        state.isControlsVisible,
        state.controlsInteractionSeq,
        state.isPlaying,
        state.isBuffering,
        state.isDraggingSlider,
        isInPiP,
        state.hasOpenPlayerModal,
    ) {
        if (state.isControlsVisible &&
            state.isPlaying &&
            !state.isBuffering &&
            !state.isDraggingSlider &&
            !isInPiP &&
            !state.hasOpenPlayerModal
        ) {
            delay(3500L)
            state.isControlsVisible = false
        }
    }

    LaunchedEffect(currentSlide.mediaUri, isStreaming, resumeMode, initialPositionMs) {
        exoPlayer.pauseAtEndOfMediaItems = false
        state.resumePromptPosMs = null
        state.autoResumedFromMs = null
        if (initialPositionMs > 0L || resumeMode == VideoResumeMode.OFF) return@LaunchedEffect

        val saved = VideoPlaybackPositionRepository.getSavedPositionMs(context, currentSlide, isStreaming)
        if (saved <= 0L) return@LaunchedEffect

        if (resumeMode == VideoResumeMode.ASK_PILL) {
            state.resumePromptPosMs = saved
            delay(6500L)
            state.resumePromptPosMs = null
        } else if (resumeMode == VideoResumeMode.AUTO_RESUME) {
            if (state.currentSlideIndex != safeInitialIndex &&
                exoPlayer.currentPosition < 4_000L &&
                exoPlayer.isCurrentMediaItemSeekable
            ) {
                exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                exoPlayer.seekTo(saved)
            }
            state.autoResumedFromMs = saved
            delay(5000L)
            state.autoResumedFromMs = null
        }
    }

    LaunchedEffect(state.isPlaying, state.isDraggingSlider) {
        var lastPersistElapsedMs = 0L
        while (state.isPlaying && !state.isDraggingSlider) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            state.currentPositionMs = pos
            state.bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(pos)
            onPlaybackSnapshot(state.currentSlideIndex, pos)
            if (state.durationMs <= 0L && exoPlayer.duration > 0) {
                state.durationMs = exoPlayer.duration
            }
            if (sponsorBlockEnabled && sponsorBlockAutoSkip && state.sponsorSegments.isNotEmpty() && state.activeCastRelay == null) {
                val hitSegment = state.sponsorSegments.firstOrNull { seg ->
                    seg.uuid !in state.autoSkippedSegmentUuids &&
                        pos >= seg.startMs &&
                        pos < (seg.endMs - 300L)
                }
                if (hitSegment != null) {
                    state.autoSkippedSegmentUuids.add(hitSegment.uuid)
                    if (state.safeSeekTo(
                            context = context,
                            exoPlayer = exoPlayer,
                            requestedPosMs = hitSegment.endMs,
                            seekParams = SeekParameters.CLOSEST_SYNC,
                            isCurrentRarRolling = isCurrentRarRolling,
                            currentRarToken = currentRarToken,
                            rollingProgress = rollingProgress,
                            streamDataSaverEnabled = streamDataSaverEnabled,
                        )
                    ) {
                        state.lastSkippedSegmentBanner = hitSegment
                        state.lastSkippedBannerSeq++
                    }
                }
            }
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            val effectiveDur = if (state.durationMs > 0L) state.durationMs else exoPlayer.duration
            if (resumeMode != VideoResumeMode.OFF &&
                effectiveDur > 0L &&
                nowElapsed - lastPersistElapsedMs >= 5000L
            ) {
                lastPersistElapsedMs = nowElapsed
                VideoPlaybackPositionRepository.recordPosition(context, currentSlide, isStreaming, pos, effectiveDur)
            }
            delay(250)
        }
    }
}

@Composable
internal fun VideoPlayerCastEffects(
    context: Context,
    activity: Activity?,
    exoPlayer: ExoPlayer,
    slides: List<MediaSlide>,
    isStreaming: Boolean,
    resumeMode: VideoResumeMode,
    isCurrentRarRolling: Boolean,
    currentRarToken: String?,
    rollingProgress: LocalZipStreamServer.RollingProgress?,
    streamDataSaverEnabled: Boolean,
    state: VideoPlayerState,
    onPlaybackSnapshot: (Int, Long) -> Unit,
) {
    LaunchedEffect(state.castResumeSyncSeq) {
        val knownHostPort = state.activeCastRelay?.addressLabel ?: state.savedCastHostPort ?: return@LaunchedEffect
        val parsed = RarRelayClient.parseHostAndPort(knownHostPort) ?: return@LaunchedEffect
        val retryDelays = longArrayOf(0L, 800L, 1800L)
        var synced = false
        for (waitMs in retryDelays) {
            if (waitMs > 0L) delay(waitMs)
            val relay = state.activeCastRelay ?: withContext(Dispatchers.IO) {
                RarRelayClient.pingRelay(parsed.first, parsed.second, timeoutMs = 1500)
            } ?: continue
            val polled = withContext(Dispatchers.IO) { RarRelayClient.getPcCastStatus(relay) } ?: continue
            val matchesThisPlaylist = polled.totalItems == slides.size &&
                polled.currentIndex in slides.indices &&
                (state.savedCastId.isNullOrBlank() || polled.castId == state.savedCastId || slides[polled.currentIndex].fileName == polled.title)
            if (polled.active && (state.activeCastRelay != null || matchesThisPlaylist)) {
                exoPlayer.pause()
                state.activeCastRelay = relay
                state.castStatus = polled
                if (polled.castId.isNotBlank()) state.savedCastId = polled.castId
                state.persistCastProgressToPhone(context, slides, isStreaming, resumeMode, onPlaybackSnapshot, polled)
                synced = true
                break
            } else if (!polled.active && (state.activeCastRelay != null || matchesThisPlaylist)) {
                withContext(Dispatchers.IO) { LocalLanMediaServer.stop() }
                state.applyCastEndedOnPhone(
                    context = context,
                    exoPlayer = exoPlayer,
                    slides = slides,
                    isStreaming = isStreaming,
                    resumeMode = resumeMode,
                    onPlaybackSnapshot = onPlaybackSnapshot,
                    isCurrentRarRolling = isCurrentRarRolling,
                    currentRarToken = currentRarToken,
                    rollingProgress = rollingProgress,
                    streamDataSaverEnabled = streamDataSaverEnabled,
                    polled = polled,
                )
                synced = true
                break
            }
        }
        if (!synced && state.activeCastRelay == null && !state.savedCastHostPort.isNullOrBlank()) {
            withContext(Dispatchers.IO) { LocalLanMediaServer.stop() }
            state.savedCastHostPort = null
            state.savedCastId = null
        }
    }

    LaunchedEffect(state.activeCastRelay) {
        val relay = state.activeCastRelay ?: return@LaunchedEffect
        var observedActiveOnce = state.castStatus?.active == true
        var lastPersistCastMs = 0L
        while (state.activeCastRelay == relay) {
            delay(1000L)
            val polled = withContext(Dispatchers.IO) { RarRelayClient.getPcCastStatus(relay) }
            if (polled != null) {
                if (polled.active) {
                    observedActiveOnce = true
                    state.castStatus = polled
                    if (polled.castId.isNotBlank()) state.savedCastId = polled.castId
                    val idxChanged = polled.totalItems == slides.size &&
                        polled.currentIndex in slides.indices &&
                        polled.currentIndex != state.currentSlideIndex
                    if (state.sleepTimerEndOfEpisode && (polled.ended || (idxChanged && polled.currentIndex == state.currentSlideIndex + 1))) {
                        state.sleepTimerEndOfEpisode = false
                        state.sleepTimerDeadlineElapsedMs = null
                        state.sleepTimerRemainingMs = 0L
                        val pausedStatus = withContext(Dispatchers.IO) {
                            RarRelayClient.sendPcCastCommand(relay, "pause")
                        }
                        if (pausedStatus != null) state.castStatus = pausedStatus
                        Toast.makeText(
                            context,
                            context.getString(R.string.sleep_timer_triggered),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    val nowEl = android.os.SystemClock.elapsedRealtime()
                    if (idxChanged || nowEl - lastPersistCastMs >= 5000L) {
                        lastPersistCastMs = nowEl
                        state.persistCastProgressToPhone(context, slides, isStreaming, resumeMode, onPlaybackSnapshot, polled)
                    }
                } else if (observedActiveOnce) {
                    withContext(Dispatchers.IO) { LocalLanMediaServer.stop() }
                    state.applyCastEndedOnPhone(
                        context = context,
                        exoPlayer = exoPlayer,
                        slides = slides,
                        isStreaming = isStreaming,
                        resumeMode = resumeMode,
                        onPlaybackSnapshot = onPlaybackSnapshot,
                        isCurrentRarRolling = isCurrentRarRolling,
                        currentRarToken = currentRarToken,
                        rollingProgress = rollingProgress,
                        streamDataSaverEnabled = streamDataSaverEnabled,
                        polled = polled,
                    )
                    break
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (activity?.isChangingConfigurations == true) return@onDispose
            val relay = state.activeCastRelay
            CoroutineScope(Dispatchers.IO).launch {
                if (relay != null) {
                    try {
                        RarRelayClient.stopPcCast(relay)
                    } catch (_: Exception) {}
                }
                LocalLanMediaServer.stop()
            }
        }
    }
}
