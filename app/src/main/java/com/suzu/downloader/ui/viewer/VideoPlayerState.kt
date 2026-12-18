package com.suzu.downloader.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.util.Rational
import android.widget.Toast
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import com.suzu.downloader.R
import com.suzu.downloader.data.model.MediaChapter
import com.suzu.downloader.data.model.SponsorSegment
import com.suzu.downloader.data.network.DualNetworkDataSourceFactory
import com.suzu.downloader.data.preferences.PcCastPlayerPreference
import com.suzu.downloader.data.preferences.SubtitleBottomMarginPreset
import com.suzu.downloader.data.preferences.SubtitleColorPreset
import com.suzu.downloader.data.preferences.SubtitleSizePreset
import com.suzu.downloader.data.preferences.SubtitleStylePreset
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.preferences.VideoResumeMode
import com.suzu.downloader.data.repository.VideoPlaybackPositionRepository
import com.suzu.downloader.data.repository.VideoSubtitleRepository
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.service.PlaybackService
import com.suzu.downloader.sniffer.LocalLanMediaServer
import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.sniffer.ProgressiveMkvExtractor
import com.suzu.downloader.sniffer.RarRelayClient
import com.suzu.downloader.sniffer.SafeSubtitleParserFactory
import com.suzu.downloader.sniffer.SubtitleDelayRenderersFactory
import com.suzu.downloader.ui.components.launchPlaylistCastToPc
import com.suzu.downloader.util.MusicSearchHelper
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Stable
internal class VideoPlayerState(
    initialSlideIndex: Int,
    initialPositionMs: Long,
    initialSkipDurationMs: Long,
    initialCastPlayerPref: PcCastPlayerPreference,
    initialSubtitleStyle: SubtitleStylePreset,
    initialSubtitleSize: SubtitleSizePreset,
    initialSubtitleColor: SubtitleColorPreset,
    initialSubtitleBottomMargin: SubtitleBottomMarginPreset,
    initialOverrideEmbeddedSubtitleStyles: Boolean,
    initialSubtitleDelayMs: Long,
    sleepTimerDeadlineState: MutableState<Long?>,
    sleepTimerEndOfEpisodeState: MutableState<Boolean>,
    savedCastHostPortState: MutableState<String?>,
    savedCastIdState: MutableState<String?>,
) {
    var isLandscapeVideo by mutableStateOf(false)
    var currentSlideIndex by mutableIntStateOf(initialSlideIndex)

    var isPlaying by mutableStateOf(false)
    var videoAspectRational by mutableStateOf(Rational(16, 9))
    var videoSourceRect by mutableStateOf<Rect?>(null)
    var isBuffering by mutableStateOf(true)
    var hasRenderedFirstFrame by mutableStateOf(false)
    var currentPositionMs by mutableLongStateOf(0L)
    var bufferedPositionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var isControlsVisible by mutableStateOf(true)
    val controlsVisibleState = MutableTransitionState(true)
    var isDraggingSlider by mutableStateOf(false)
    var sliderPositionMs by mutableFloatStateOf(0f)

    var aspectRatioMode by mutableStateOf(VideoAspectRatio.FIT)
    var playbackSpeed by mutableFloatStateOf(1.0f)
    var showSpeedDialog by mutableStateOf(false)
    var showDualBoostDialog by mutableStateOf(false)
    var showEpisodeListSheet by mutableStateOf(false)
    var showOverflowMenu by mutableStateOf(false)
    var showSkipDurationDialog by mutableStateOf(false)
    var showTracksSheet by mutableStateOf(false)
    var showOnlineSubtitleSearchSheet by mutableStateOf(false)
    var downloadingOnlineSubId by mutableStateOf<String?>(null)
    var showAudioMixerSheet by mutableStateOf(false)
    var showCastSheet by mutableStateOf(false)
    var showSleepTimerSheet by mutableStateOf(false)
    var isSearchingMusic by mutableStateOf(false)
    var showMusicSearchHeadsetDialog by mutableStateOf(false)

    var sleepTimerDeadlineElapsedMs by sleepTimerDeadlineState
    var sleepTimerRemainingMs by mutableLongStateOf(0L)
    var sleepTimerEndOfEpisode by sleepTimerEndOfEpisodeState

    var isCastBusy by mutableStateOf(false)
    var activeCastRelay by mutableStateOf<RarRelayClient.DiscoveredRelay?>(null)
    var activeCastPlayerPref by mutableStateOf(initialCastPlayerPref)
    var castStatus by mutableStateOf<RarRelayClient.CastStatus?>(null)
    var savedCastHostPort by savedCastHostPortState
    var savedCastId by savedCastIdState
    var castResumeSyncSeq by mutableIntStateOf(0)

    var chapters by mutableStateOf<List<MediaChapter>>(emptyList())
    var showChaptersSheet by mutableStateOf(false)
    var sponsorSegments by mutableStateOf<List<SponsorSegment>>(emptyList())
    val autoSkippedSegmentUuids = mutableSetOf<String>()
    var lastSkippedSegmentBanner by mutableStateOf<SponsorSegment?>(null)
    var lastSkippedBannerSeq by mutableIntStateOf(0)
    var currentTracks by mutableStateOf(Tracks.EMPTY)
    val externalSubtitles = mutableStateMapOf<String, MediaItem.SubtitleConfiguration>()
    val externalSubtitleNames = mutableStateMapOf<String, String>()
    var subtitleDelayMs by mutableLongStateOf(initialSubtitleDelayMs)
    val subtitleDelayMsRef = AtomicLong(initialSubtitleDelayMs)

    var brightnessOverlay by mutableStateOf<Int?>(null)
    var brightnessOverlaySeq by mutableIntStateOf(0)
    var volumeOverlay by mutableStateOf<Int?>(null)
    var volumeOverlaySeq by mutableIntStateOf(0)
    var doubleTapSeekForwardSec by mutableIntStateOf(0)
    var doubleTapSeekForwardSeq by mutableIntStateOf(0)
    var doubleTapSeekBackwardSec by mutableIntStateOf(0)
    var doubleTapSeekBackwardSeq by mutableIntStateOf(0)
    var rarSeekNoticeMessage by mutableStateOf<String?>(null)
    var rarSeekNoticeSeq by mutableIntStateOf(0)
    var controlsInteractionSeq by mutableIntStateOf(0)
    var lastBurstSeekElapsedMs by mutableLongStateOf(0L)
    var lastBurstSeekTargetMs by mutableLongStateOf(0L)
    var dragStartX by mutableFloatStateOf(0f)
    var isDragInSystemEdgeZone by mutableStateOf(false)
    var volumeAccumulator by mutableFloatStateOf(0f)

    var videoScale by mutableFloatStateOf(1f)
    var videoOffset by mutableStateOf(Offset.Zero)

    var skipDurationMs by mutableLongStateOf(initialSkipDurationMs)
    var resumePromptPosMs by mutableStateOf<Long?>(null)
    var autoResumedFromMs by mutableStateOf<Long?>(null)
    var autoNextCancelledForSlide by mutableStateOf(false)
    var playbackErrorMessage by mutableStateOf<String?>(null)
    var isSwitchingRarToDevice by mutableStateOf(false)
    var preferSoftwareDecoder by mutableStateOf(false)
    var resumeSlideIndexOnDecoderSwitch by mutableIntStateOf(initialSlideIndex)
    var resumePositionMsOnDecoderSwitch by mutableLongStateOf(initialPositionMs.coerceAtLeast(0L))
    val unlockedRarSeekTokens = mutableSetOf<String>()

    var subtitleStylePreset by mutableStateOf(initialSubtitleStyle)
    var subtitleSizePreset by mutableStateOf(initialSubtitleSize)
    var subtitleColorPreset by mutableStateOf(initialSubtitleColor)
    var subtitleBottomMarginPreset by mutableStateOf(initialSubtitleBottomMargin)
    var overrideEmbeddedSubtitleStyles by mutableStateOf(initialOverrideEmbeddedSubtitleStyles)
    var isBoostDisabledState by mutableStateOf(false)
    var hasPrevious by mutableStateOf(false)
    var hasNext by mutableStateOf(false)

    val skipSeconds: Int
        get() = (skipDurationMs / 1000L).toInt().coerceAtLeast(1)

    val hasOpenPlayerModal: Boolean
        get() = showSpeedDialog ||
            showDualBoostDialog ||
            showEpisodeListSheet ||
            showChaptersSheet ||
            showOverflowMenu ||
            showSkipDurationDialog ||
            showTracksSheet ||
            showOnlineSubtitleSearchSheet ||
            showAudioMixerSheet ||
            showSleepTimerSheet ||
            showCastSheet ||
            showMusicSearchHeadsetDialog ||
            activeCastRelay != null

    fun resetPerSlideState() {
        videoScale = 1f
        videoOffset = Offset.Zero
        doubleTapSeekForwardSec = 0
        doubleTapSeekBackwardSec = 0
        brightnessOverlay = null
        volumeOverlay = null
        lastBurstSeekElapsedMs = 0L
        chapters = emptyList()
        sponsorSegments = emptyList()
        autoSkippedSegmentUuids.clear()
        lastSkippedSegmentBanner = null
        autoNextCancelledForSlide = false
    }

    fun showRarSeekBufferingNotice(
        context: Context,
        rollingProgress: LocalZipStreamServer.RollingProgress?,
        maxAvailMs: Long,
    ) {
        val relayTag = if (rollingProgress?.isPcRelay == true) " (PC)" else ""
        val pctPart = if (rollingProgress != null && rollingProgress.totalBytes > 0L && rollingProgress.writtenBytes > 0L) {
            val pct = ((rollingProgress.writtenBytes * 100L) / rollingProgress.totalBytes).coerceIn(0L, 99L)
            " $pct%"
        } else {
            ""
        }
        rarSeekNoticeMessage = if (maxAvailMs > 0L) {
            context.getString(
                R.string.player_rar_buffering_seek_avail,
                relayTag,
                pctPart,
                DownloadFormatUtils.formatDuration(maxAvailMs),
            )
        } else {
            context.getString(R.string.player_rar_buffering_wait_seek, relayTag, pctPart)
        }
        rarSeekNoticeSeq++
    }

    fun safeSeekTo(
        context: Context,
        exoPlayer: ExoPlayer,
        requestedPosMs: Long,
        seekParams: SeekParameters,
        isCurrentRarRolling: Boolean,
        currentRarToken: String?,
        rollingProgress: LocalZipStreamServer.RollingProgress?,
        streamDataSaverEnabled: Boolean,
    ): Boolean {
        val clampedReq = requestedPosMs.coerceAtLeast(0L)
        val isRollingDone = !isCurrentRarRolling ||
            LocalZipStreamServer.isRollingSessionCompleted(currentRarToken) ||
            (rollingProgress?.token == currentRarToken && rollingProgress?.isCompleted == true)

        if (isCurrentRarRolling && !isRollingDone) {
            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (!exoPlayer.isCurrentMediaItemSeekable) {
                showRarSeekBufferingNotice(context, rollingProgress, -1L)
                lastBurstSeekElapsedMs = 0L
                currentPositionMs = curPos
                return false
            }
            val maxIndexedMs = LocalZipStreamServer.getMaxIndexedTimeMs(currentRarToken)
            val maxSafeForward = if (maxIndexedMs > 2_000L) {
                (maxIndexedMs - 1_500L).coerceAtLeast(0L)
            } else {
                -1L
            }

            if (maxSafeForward < 0L || clampedReq > maxSafeForward) {
                showRarSeekBufferingNotice(context, rollingProgress, if (maxIndexedMs > 0L) maxIndexedMs else -1L)
                lastBurstSeekElapsedMs = 0L
                return if (maxSafeForward > curPos + 2_000L) {
                    exoPlayer.setSeekParameters(seekParams)
                    exoPlayer.seekTo(maxSafeForward)
                    currentPositionMs = maxSafeForward
                    true
                } else {
                    currentPositionMs = curPos
                    false
                }
            }
            if (maxIndexedMs <= 0L && clampedReq < curPos) {
                val backWindowMs = if (streamDataSaverEnabled) 8_000L else 25_000L
                val safeMinBackward = (curPos - backWindowMs).coerceAtLeast(0L)
                if (clampedReq < safeMinBackward) {
                    showRarSeekBufferingNotice(context, rollingProgress, -1L)
                    lastBurstSeekElapsedMs = 0L
                    currentPositionMs = curPos
                    return false
                }
            }
        }
        exoPlayer.setSeekParameters(seekParams)
        exoPlayer.seekTo(clampedReq)
        currentPositionMs = clampedReq
        return true
    }

    fun seekByDelta(
        context: Context,
        exoPlayer: ExoPlayer,
        deltaMs: Long,
        isCurrentRarRolling: Boolean,
        currentRarToken: String?,
        rollingProgress: LocalZipStreamServer.RollingProgress?,
        streamDataSaverEnabled: Boolean,
    ): Boolean {
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val maxPos = if (durationMs > 0L) durationMs else exoPlayer.duration
        val basePos = if (nowElapsed - lastBurstSeekElapsedMs <= 900L) {
            lastBurstSeekTargetMs
        } else {
            exoPlayer.currentPosition
        }
        val rawTarget = basePos + deltaMs
        val targetPos = if (deltaMs < 0L) {
            rawTarget.coerceAtLeast(0L)
        } else if (maxPos > 0L) {
            rawTarget.coerceAtMost(maxPos)
        } else {
            rawTarget.coerceAtLeast(0L)
        }
        lastBurstSeekElapsedMs = nowElapsed
        lastBurstSeekTargetMs = targetPos
        return safeSeekTo(
            context = context,
            exoPlayer = exoPlayer,
            requestedPosMs = targetPos,
            seekParams = SeekParameters.EXACT,
            isCurrentRarRolling = isCurrentRarRolling,
            currentRarToken = currentRarToken,
            rollingProgress = rollingProgress,
            streamDataSaverEnabled = streamDataSaverEnabled,
        )
    }

    fun startCastForSlide(
        context: Context,
        exoPlayer: ExoPlayer,
        castScope: CoroutineScope,
        slides: List<MediaSlide>,
        headersMap: Map<String, Map<String, String>>,
        relay: RarRelayClient.DiscoveredRelay,
        pref: PcCastPlayerPreference,
        targetIndex: Int,
        startPosMs: Long,
    ) {
        exoPlayer.pause()
        isCastBusy = true
        castScope.launch {
            val outcome = launchPlaylistCastToPc(
                context = context,
                relay = relay,
                slides = slides,
                initialIndex = targetIndex,
                headersMap = headersMap,
                positionMs = startPosMs,
                playerPref = pref,
            )
            isCastBusy = false
            if (outcome.status != null && outcome.status.active && outcome.errorMessage == null) {
                activeCastRelay = outcome.relay
                activeCastPlayerPref = pref
                castStatus = outcome.status
                savedCastHostPort = outcome.relay.addressLabel
                savedCastId = outcome.status.castId.takeIf { it.isNotBlank() }
            } else {
                Toast.makeText(
                    context,
                    outcome.errorMessage ?: context.getString(R.string.cast_pc_start_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun persistCastProgressToPhone(
        context: Context,
        slides: List<MediaSlide>,
        isStreaming: Boolean,
        resumeMode: VideoResumeMode,
        onPlaybackSnapshot: (Int, Long) -> Unit,
        polled: RarRelayClient.CastStatus,
    ) {
        if (slides.isEmpty()) return
        val targetIdx = if (polled.totalItems == slides.size && polled.currentIndex in slides.indices) {
            polled.currentIndex
        } else {
            currentSlideIndex.coerceIn(0, slides.lastIndex)
        }
        val posMs = (polled.positionSec * 1000.0).toLong().coerceAtLeast(0L)
        val durMs = (polled.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        if (targetIdx != currentSlideIndex) {
            currentSlideIndex = targetIdx
        }
        onPlaybackSnapshot(targetIdx, posMs)
        if (resumeMode != VideoResumeMode.OFF && durMs > 0L) {
            slides.getOrNull(targetIdx)?.let { slide ->
                VideoPlaybackPositionRepository.recordPosition(context, slide, isStreaming, posMs, durMs)
            }
        }
    }

    fun applyCastEndedOnPhone(
        context: Context,
        exoPlayer: ExoPlayer,
        slides: List<MediaSlide>,
        isStreaming: Boolean,
        resumeMode: VideoResumeMode,
        onPlaybackSnapshot: (Int, Long) -> Unit,
        isCurrentRarRolling: Boolean,
        currentRarToken: String?,
        rollingProgress: LocalZipStreamServer.RollingProgress?,
        streamDataSaverEnabled: Boolean,
        polled: RarRelayClient.CastStatus,
    ) {
        if (slides.isEmpty()) return
        val resumeMs = (polled.positionSec * 1000.0).toLong().coerceAtLeast(0L)
        val targetIdx = if (polled.totalItems == slides.size && polled.currentIndex in slides.indices) {
            polled.currentIndex
        } else {
            currentSlideIndex.coerceIn(0, slides.lastIndex)
        }
        persistCastProgressToPhone(context, slides, isStreaming, resumeMode, onPlaybackSnapshot, polled)
        activeCastRelay = null
        castStatus = null
        savedCastHostPort = null
        savedCastId = null
        currentSlideIndex = targetIdx
        if (exoPlayer.currentMediaItemIndex != targetIdx) {
            exoPlayer.seekTo(targetIdx, resumeMs)
        } else if (resumeMs > 0L) {
            safeSeekTo(
                context = context,
                exoPlayer = exoPlayer,
                requestedPosMs = resumeMs,
                seekParams = SeekParameters.EXACT,
                isCurrentRarRolling = isCurrentRarRolling,
                currentRarToken = currentRarToken,
                rollingProgress = rollingProgress,
                streamDataSaverEnabled = streamDataSaverEnabled,
            )
        }
    }

    fun stopActiveCast(
        context: Context,
        exoPlayer: ExoPlayer,
        castScope: CoroutineScope,
        slides: List<MediaSlide>,
        isStreaming: Boolean,
        resumeMode: VideoResumeMode,
        onPlaybackSnapshot: (Int, Long) -> Unit,
        isCurrentRarRolling: Boolean,
        currentRarToken: String?,
        rollingProgress: LocalZipStreamServer.RollingProgress?,
        streamDataSaverEnabled: Boolean,
        resumeOnPhone: Boolean,
    ) {
        val relay = activeCastRelay
        val fallbackPosSec = castStatus?.positionSec ?: (currentPositionMs / 1000.0)
        val fallbackIdx = castStatus?.let { st ->
            if (st.totalItems == slides.size && st.currentIndex in slides.indices) st.currentIndex else currentSlideIndex
        } ?: currentSlideIndex
        activeCastRelay = null
        castStatus = null
        savedCastHostPort = null
        savedCastId = null
        castScope.launch {
            val finalStatus = withContext(Dispatchers.IO) {
                val res = relay?.let { RarRelayClient.stopPcCast(it) }
                LocalLanMediaServer.stop()
                res
            }
            if (finalStatus != null) {
                persistCastProgressToPhone(context, slides, isStreaming, resumeMode, onPlaybackSnapshot, finalStatus)
            }
            if (resumeOnPhone) {
                val resumeSec = finalStatus?.positionSec?.takeIf { it > 0.5 } ?: fallbackPosSec
                val targetMs = (resumeSec * 1000.0).toLong().coerceAtLeast(0L)
                val targetIdx = if (finalStatus != null &&
                    finalStatus.totalItems == slides.size &&
                    finalStatus.currentIndex in slides.indices
                ) {
                    finalStatus.currentIndex
                } else {
                    fallbackIdx.coerceIn(0, slides.lastIndex)
                }
                currentSlideIndex = targetIdx
                if (exoPlayer.currentMediaItemIndex != targetIdx) {
                    exoPlayer.seekTo(targetIdx, targetMs)
                } else if (targetMs > 0L) {
                    safeSeekTo(
                        context = context,
                        exoPlayer = exoPlayer,
                        requestedPosMs = targetMs,
                        seekParams = SeekParameters.EXACT,
                        isCurrentRarRolling = isCurrentRarRolling,
                        currentRarToken = currentRarToken,
                        rollingProgress = rollingProgress,
                        streamDataSaverEnabled = streamDataSaverEnabled,
                    )
                }
                exoPlayer.play()
            }
        }
    }

    fun switchActiveRarToPhone(
        context: Context,
        exoPlayer: ExoPlayer,
        castScope: CoroutineScope,
        slidesCount: Int,
        currentRarToken: String?,
    ) {
        val tok = currentRarToken
        if (!isSwitchingRarToDevice && !tok.isNullOrBlank()) {
            isSwitchingRarToDevice = true
            val resumePosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val slideIdx = currentSlideIndex.coerceIn(0, (slidesCount - 1).coerceAtLeast(0))
            exoPlayer.pause()
            castScope.launch {
                try {
                    val switched = withContext(Dispatchers.IO) {
                        LocalZipStreamServer.switchRollingSessionToDevice(tok)
                    }
                    if (switched) {
                        playbackErrorMessage = null
                        isBuffering = true
                        exoPlayer.prepare()
                        exoPlayer.seekTo(slideIdx, resumePosMs)
                        exoPlayer.play()
                        Toast.makeText(
                            context,
                            context.getString(R.string.rar_switched_to_phone),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                } finally {
                    isSwitchingRarToDevice = false
                }
            }
        }
    }

    fun triggerIdentifySong(
        context: Context,
        activity: Activity?,
        lifecycleOwner: LifecycleOwner,
        exoPlayer: ExoPlayer,
        isInPiP: Boolean,
        onNavigatingAway: (Boolean) -> Unit,
        bypassHeadsetCheck: Boolean = false,
    ) {
        val isCasting = activeCastRelay != null
        val videoWasPlaying = exoPlayer.isPlaying
        val bgMusicWasPlaying = PlaybackService.activePlayer?.isPlaying == true
        if (!isCasting) {
            if (!videoWasPlaying && !bgMusicWasPlaying) {
                MusicSearchHelper.showLocalizedToast(context, R.string.music_search_paused_notice)
                return
            }
            if (videoWasPlaying && exoPlayer.volume <= 0.01f && !bgMusicWasPlaying) {
                MusicSearchHelper.showLocalizedToast(context, R.string.music_search_muted_notice)
                return
            }
        }
        MusicSearchHelper.launchMusicSearch(
            context = context,
            bypassHeadsetCheck = bypassHeadsetCheck || isCasting,
            onBeforeLaunch = {
                isSearchingMusic = true
                onNavigatingAway(true)
                exoPlayer.setAudioAttributes(exoPlayer.audioAttributes, false)
                PlaybackService.setSearchingMusicMode(true)
            },
            onSearchFinished = {
                isSearchingMusic = false
                onNavigatingAway(false)
                PlaybackService.setSearchingMusicMode(false)
                val isAppInBackground = !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                if (isAppInBackground) {
                    if (videoWasPlaying && activity?.isInPictureInPictureMode != true && !isInPiP) {
                        exoPlayer.pause()
                    }
                    if (bgMusicWasPlaying) {
                        PlaybackService.activePlayer?.pause()
                    }
                }
            },
            onLaunchFailed = {
                isSearchingMusic = false
                onNavigatingAway(false)
                PlaybackService.setSearchingMusicMode(false)
            },
            onHeadsetBlocked = {
                showMusicSearchHeadsetDialog = true
            },
        )
    }

    fun toggleFullscreenOrientation(activity: Activity?, isLandscape: Boolean) {
        if (activity != null) {
            activity.requestedOrientation = if (isLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }
}

@Composable
internal fun rememberVideoPlayerState(
    context: Context,
    slides: List<MediaSlide>,
    safeInitialIndex: Int,
    initialPositionMs: Long,
    isStreaming: Boolean,
): VideoPlayerState {
    val sleepTimerDeadlineState = rememberSaveable { mutableStateOf<Long?>(null) }
    val sleepTimerEndOfEpisodeState = rememberSaveable { mutableStateOf(false) }
    val savedCastHostPortState = rememberSaveable { mutableStateOf<String?>(null) }
    val savedCastIdState = rememberSaveable { mutableStateOf<String?>(null) }
    return remember(slides, isStreaming) {
        val initialSlide = slides.getOrNull(safeInitialIndex)
        val initialDelayMs = if (initialSlide != null) {
            VideoSubtitleRepository.getSavedSubtitle(context, initialSlide, isStreaming)?.delayMs ?: 0L
        } else {
            0L
        }
        val fallbackLabel = context.getString(R.string.player_subtitle_tracks_section)
        VideoPlayerState(
            initialSlideIndex = safeInitialIndex,
            initialPositionMs = initialPositionMs,
            initialSkipDurationMs = UserPreferencesRepository.getPlayerSkipDurationMsSync(context),
            initialCastPlayerPref = UserPreferencesRepository.getPcCastPlayerSync(context),
            initialSubtitleStyle = UserPreferencesRepository.getSubtitleStylePresetSync(context),
            initialSubtitleSize = UserPreferencesRepository.getSubtitleSizePresetSync(context),
            initialSubtitleColor = UserPreferencesRepository.getSubtitleColorPresetSync(context),
            initialSubtitleBottomMargin = UserPreferencesRepository.getSubtitleBottomMarginPresetSync(context),
            initialOverrideEmbeddedSubtitleStyles = UserPreferencesRepository.isSubtitleOverrideEmbeddedStylesSync(context),
            initialSubtitleDelayMs = initialDelayMs,
            sleepTimerDeadlineState = sleepTimerDeadlineState,
            sleepTimerEndOfEpisodeState = sleepTimerEndOfEpisodeState,
            savedCastHostPortState = savedCastHostPortState,
            savedCastIdState = savedCastIdState,
        ).apply {
            slides.forEach { slide ->
                val saved = VideoSubtitleRepository.getSavedSubtitle(context, slide, isStreaming)
                val path = saved?.localFilePath
                if (!path.isNullOrBlank()) {
                    val file = File(path)
                    if (file.exists()) {
                        val subConfig = PlayerTrackHelper.buildSubtitleConfiguration(
                            uri = android.net.Uri.fromFile(file),
                            displayName = saved.displayName,
                            fallbackLabel = fallbackLabel,
                            explicitMimeType = saved.mimeType,
                        )
                        externalSubtitles[slide.mediaUri] = subConfig
                        externalSubtitleNames[slide.mediaUri] = saved.displayName ?: file.name
                    }
                }
            }
        }
    }
}

internal fun buildVideoExoPlayer(
    context: Context,
    slides: List<MediaSlide>,
    safeInitialIndex: Int,
    initialPositionMs: Long,
    initialSavedResumePosMs: Long,
    resumeMode: VideoResumeMode,
    isStreaming: Boolean,
    dataSourceFactory: DualNetworkDataSourceFactory?,
    streamDataSaverEnabled: Boolean,
    rarInstantStartMkvEnabled: Boolean,
    streamVolume: Float,
    state: VideoPlayerState,
): ExoPlayer {
    val loadControlBuilder = DefaultLoadControl.Builder()
    if (isStreaming && streamDataSaverEnabled) {
        loadControlBuilder
            .setBufferDurationsMs(10_000, 25_000, 1_500, 3_000)
            .setBackBuffer(10_000, true)
    } else {
        loadControlBuilder.setBackBuffer(30_000, true)
    }
    val loadControl = loadControlBuilder.build()
    val extensionMode = if (state.preferSoftwareDecoder) {
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
    } else {
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    }
    val renderersFactory = SubtitleDelayRenderersFactory(context) {
        state.subtitleDelayMsRef.get()
    }
        .setExtensionRendererMode(extensionMode)
        .setEnableDecoderFallback(true)
    val videoAudioAttributes = androidx.media3.common.AudioAttributes.Builder()
        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    val builder = ExoPlayer.Builder(context, renderersFactory)
        .setAudioAttributes(videoAudioAttributes, /* handleAudioFocus = */ false)
        .setLoadControl(loadControl)
        .setSeekParameters(SeekParameters.CLOSEST_SYNC)
        .setSeekBackIncrementMs(state.skipDurationMs)
        .setSeekForwardIncrementMs(state.skipDurationMs)
    val safeSubtitleFactory = SafeSubtitleParserFactory()
    if (isStreaming && dataSourceFactory != null) {
        val defaultExtractors = DefaultExtractorsFactory()
            .setSubtitleParserFactory(safeSubtitleFactory)
        val instantStartExtractors = DefaultExtractorsFactory()
            .setSubtitleParserFactory(safeSubtitleFactory)
            .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
        val smartExtractorsFactory = object : ExtractorsFactory {
            override fun createExtractors() = defaultExtractors.createExtractors()
            override fun createExtractors(
                uri: android.net.Uri,
                responseHeaders: MutableMap<String, MutableList<String>>,
            ): Array<androidx.media3.extractor.Extractor> {
                val uriStr = uri.toString()
                val token = LocalZipStreamServer.extractTokenFromLocalUri(uriStr)
                val useInstantStart = rarInstantStartMkvEnabled &&
                    uriStr.contains("/rar-cache/") &&
                    (token == null || !LocalZipStreamServer.isRollingSessionCompleted(token))
                return if (useInstantStart) {
                    instantStartExtractors.createExtractors(uri, responseHeaders).map { ext ->
                        if (ext is MatroskaExtractor) {
                            ProgressiveMkvExtractor(ext, token)
                        } else {
                            ext
                        }
                    }.toTypedArray()
                } else {
                    defaultExtractors.createExtractors(uri, responseHeaders)
                }
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(context, smartExtractorsFactory)
            .setSubtitleParserFactory(safeSubtitleFactory)
            .setDataSourceFactory(DefaultDataSource.Factory(context, dataSourceFactory))
        builder.setMediaSourceFactory(mediaSourceFactory)
    } else {
        val localSafeExtractors = DefaultExtractorsFactory()
            .setSubtitleParserFactory(safeSubtitleFactory)
        val localMediaSourceFactory = DefaultMediaSourceFactory(context, localSafeExtractors)
            .setSubtitleParserFactory(safeSubtitleFactory)
        builder.setMediaSourceFactory(localMediaSourceFactory)
    }
    val startIdx = if (state.preferSoftwareDecoder) state.resumeSlideIndexOnDecoderSwitch else safeInitialIndex
    val startPos = when {
        state.preferSoftwareDecoder -> state.resumePositionMsOnDecoderSwitch
        initialPositionMs > 0L -> initialPositionMs.coerceAtLeast(0L)
        resumeMode == VideoResumeMode.AUTO_RESUME && initialSavedResumePosMs > 0L -> initialSavedResumePosMs
        else -> 0L
    }
    return builder.build().apply {
        volume = streamVolume
        setSeekParameters(SeekParameters.CLOSEST_SYNC)
        if (slides.isNotEmpty()) {
            val mediaItems = slides.map { s ->
                PlayerTrackHelper.buildMediaItem(s, state.externalSubtitles[s.mediaUri])
            }
            setMediaItems(mediaItems, startIdx.coerceIn(0, slides.lastIndex), startPos)
            repeatMode = if (mediaItems.size > 1) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        }
    }
}

internal fun createVideoPlayerListener(
    context: Context,
    exoPlayer: ExoPlayer,
    slides: List<MediaSlide>,
    state: VideoPlayerState,
    isCurrentRarRollingProvider: () -> Boolean,
    currentRarTokenProvider: () -> String?,
): Player.Listener {
    var rarTransientRetries = 0
    var lastRarRetryUri: String? = null
    return object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            state.isPlaying = playing
            if (playing) {
                state.playbackErrorMessage = null
                state.isBuffering = false
                rarTransientRetries = 0
            } else if (exoPlayer.playbackState == Player.STATE_BUFFERING) {
                state.isBuffering = true
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            state.isPlaying = exoPlayer.isPlaying
            state.isBuffering = !state.isPlaying &&
                (playbackState == Player.STATE_BUFFERING || (playbackState == Player.STATE_IDLE && exoPlayer.playWhenReady))
            if (playbackState == Player.STATE_READY) {
                state.durationMs = exoPlayer.duration.coerceAtLeast(0L)
                state.currentTracks = exoPlayer.currentTracks
                state.playbackErrorMessage = null
                state.isBuffering = false
            } else if (playbackState == Player.STATE_ENDED) {
                state.isBuffering = false
                if (state.sleepTimerEndOfEpisode) {
                    state.sleepTimerEndOfEpisode = false
                    state.sleepTimerDeadlineElapsedMs = null
                    state.sleepTimerRemainingMs = 0L
                    exoPlayer.pause()
                    Toast.makeText(
                        context,
                        context.getString(R.string.sleep_timer_triggered),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            state.hasPrevious = exoPlayer.hasPreviousMediaItem()
            state.hasNext = exoPlayer.hasNextMediaItem()
        }

        override fun onTracksChanged(tracks: Tracks) {
            state.currentTracks = tracks
        }

        override fun onRenderedFirstFrame() {
            state.hasRenderedFirstFrame = true
            state.isBuffering = false
        }

        override fun onPlayerError(error: PlaybackException) {
            if (state.isSwitchingRarToDevice) return
            val activeUri = exoPlayer.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
            val activeIsRar = activeUri.contains("/rar-cache/") || isCurrentRarRollingProvider()
            val activeToken = LocalZipStreamServer.extractTokenFromLocalUri(activeUri) ?: currentRarTokenProvider()
            val rollingErr = if (activeIsRar) {
                LocalZipStreamServer.activeRollingProgress.value
                    ?.takeIf { activeToken == null || it.token == activeToken }
                    ?.errorMessage
                    ?.takeIf { it.isNotBlank() && it != "Dibatalkan" }
            } else null

            val isDecoderFailure = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
            if (rollingErr == null && isDecoderFailure && !state.preferSoftwareDecoder) {
                state.resumeSlideIndexOnDecoderSwitch =
                    exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
                state.resumePositionMsOnDecoderSwitch = exoPlayer.currentPosition.coerceAtLeast(0L)
                state.playbackErrorMessage = null
                state.isBuffering = true
                try {
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    exoPlayer.release()
                } catch (_: Exception) {}
                state.preferSoftwareDecoder = true
                return
            }

            val isTransientLocalIo = activeIsRar && rollingErr == null && (
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                )
            if (lastRarRetryUri != activeUri) {
                lastRarRetryUri = activeUri
                rarTransientRetries = 0
            }
            if (isTransientLocalIo && rarTransientRetries < 2) {
                rarTransientRetries++
                val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                LocalZipStreamServer.resetRollingSessionIfFailed(activeToken)
                state.playbackErrorMessage = null
                state.isBuffering = true
                exoPlayer.prepare()
                if (resumePos > 0L) {
                    exoPlayer.seekTo(resumePos)
                }
                exoPlayer.play()
                return
            }

            state.isBuffering = false
            val msg = error.message.orEmpty()
            val cause = error.cause
            val isHttpTokenError = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                (cause is HttpDataSource.InvalidResponseCodeException && (cause.responseCode == 403 || cause.responseCode == 410)) ||
                msg.contains("403") || msg.contains("410")

            state.playbackErrorMessage = when {
                rollingErr != null -> rollingErr
                isHttpTokenError -> context.getString(R.string.player_error_token_expired)
                else -> {
                    val detail = (cause?.localizedMessage ?: msg).take(140)
                    if (detail.isNotBlank()) {
                        "${context.getString(R.string.player_error_playback_failed)}\n(${error.errorCodeName}: $detail)"
                    } else {
                        context.getString(R.string.player_error_playback_failed)
                    }
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && state.sleepTimerEndOfEpisode) {
                state.sleepTimerEndOfEpisode = false
                state.sleepTimerDeadlineElapsedMs = null
                state.sleepTimerRemainingMs = 0L
                exoPlayer.pause()
                Toast.makeText(
                    context,
                    context.getString(R.string.sleep_timer_triggered),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            state.hasRenderedFirstFrame = false
            val pbState = exoPlayer.playbackState
            val playingNow = exoPlayer.isPlaying
            state.isPlaying = playingNow
            state.isBuffering = !playingNow &&
                (pbState == Player.STATE_BUFFERING || (pbState == Player.STATE_IDLE && exoPlayer.playWhenReady))
            if (pbState == Player.STATE_READY) {
                state.playbackErrorMessage = null
            }
            val newIndex = exoPlayer.currentMediaItemIndex
            if (newIndex in slides.indices) {
                state.currentSlideIndex = newIndex
                state.durationMs = exoPlayer.duration.coerceAtLeast(0L)
            }
            state.hasPrevious = exoPlayer.hasPreviousMediaItem()
            state.hasNext = exoPlayer.hasNextMediaItem()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                state.isLandscapeVideo = videoSize.width > videoSize.height
                state.videoAspectRational = MediaViewerHelper.clampPiPRational(videoSize.width, videoSize.height)
            }
        }
    }
}

internal fun createVideoLifecycleObserver(
    context: Context,
    activity: Activity?,
    exoPlayer: ExoPlayer,
    slides: List<MediaSlide>,
    isStreaming: Boolean,
    resumeMode: VideoResumeMode,
    isInPiPProvider: () -> Boolean,
    state: VideoPlayerState,
    onPlaybackSnapshot: (Int, Long) -> Unit,
    onNavigatingAway: (Boolean) -> Unit,
): LifecycleEventObserver = LifecycleEventObserver { _, event ->
    val isActivityInPiP = activity?.isInPictureInPictureMode == true || isInPiPProvider()
    if (event == Lifecycle.Event.ON_RESUME) {
        if (state.isSearchingMusic) {
            state.isSearchingMusic = false
            MusicSearchHelper.stopActiveSession()
            PlaybackService.setSearchingMusicMode(false)
            onNavigatingAway(false)
        }
        if (state.activeCastRelay != null || !state.savedCastHostPort.isNullOrBlank()) {
            state.castResumeSyncSeq += 1
        }
    }
    val isCastingNow = state.activeCastRelay != null
    val curPos = if (isCastingNow) {
        ((state.castStatus?.positionSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
    } else {
        exoPlayer.currentPosition.coerceAtLeast(0L)
    }
    val curDur = if (isCastingNow) {
        ((state.castStatus?.durationSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
    } else {
        exoPlayer.duration.coerceAtLeast(0L)
    }
    val activeIdx = if (isCastingNow) {
        state.currentSlideIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
    } else {
        exoPlayer.currentMediaItemIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
    }
    onPlaybackSnapshot(activeIdx, curPos)
    if ((event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) &&
        resumeMode != VideoResumeMode.OFF && curDur > 0L
    ) {
        slides.getOrNull(activeIdx)?.let { activeSlide ->
            VideoPlaybackPositionRepository.recordPosition(context, activeSlide, isStreaming, curPos, curDur)
        }
    }
    if (event == Lifecycle.Event.ON_STOP && !isActivityInPiP && !state.isSearchingMusic) {
        exoPlayer.pause()
    }
}

internal fun buildVideoControlsCallbacks(
    context: Context,
    activity: Activity?,
    lifecycleOwner: LifecycleOwner,
    exoPlayer: ExoPlayer,
    currentSlide: MediaSlide,
    isLandscape: Boolean,
    isInPiP: Boolean,
    isCurrentRarRolling: Boolean,
    currentRarToken: String?,
    rollingProgressProvider: () -> LocalZipStreamServer.RollingProgress?,
    streamDataSaverEnabled: Boolean,
    state: VideoPlayerState,
    onBackPressed: () -> Unit,
    onPipRequested: () -> Unit,
    onInfoRequested: (MediaSlide) -> Unit,
    onShare: (MediaSlide) -> Unit,
    onOpenExternal: (MediaSlide) -> Unit,
    onPlayRequested: () -> Unit,
    onNavigatingAway: (Boolean) -> Unit,
): VideoPlayerControlsCallbacks = VideoPlayerControlsCallbacks(
    onShowOverflowMenuChange = { state.showOverflowMenu = it },
    onBackPressed = onBackPressed,
    onOpenEpisodeList = { state.showEpisodeListSheet = true },
    onOpenDualBoostDialog = { state.showDualBoostDialog = true },
    onOpenTracksSheet = { state.showTracksSheet = true },
    onOpenCastSheet = { state.showCastSheet = true },
    onCycleAspectRatio = {
        state.aspectRatioMode = when (state.aspectRatioMode) {
            VideoAspectRatio.FIT -> VideoAspectRatio.STRETCH
            VideoAspectRatio.STRETCH -> VideoAspectRatio.ZOOM
            VideoAspectRatio.ZOOM -> VideoAspectRatio.FIT
        }
        state.videoScale = 1f
        state.videoOffset = Offset.Zero
    },
    onToggleFullscreen = { state.toggleFullscreenOrientation(activity, isLandscape) },
    onOpenAudioMixer = { state.showAudioMixerSheet = true },
    onIdentifySong = {
        state.triggerIdentifySong(
            context = context,
            activity = activity,
            lifecycleOwner = lifecycleOwner,
            exoPlayer = exoPlayer,
            isInPiP = isInPiP,
            onNavigatingAway = onNavigatingAway,
            bypassHeadsetCheck = false,
        )
    },
    onOpenSpeedDialog = { state.showSpeedDialog = true },
    onOpenSkipDurationDialog = { state.showSkipDurationDialog = true },
    onOpenSleepTimer = { state.showSleepTimerSheet = true },
    onPipRequested = onPipRequested,
    onInfoRequested = { onInfoRequested(currentSlide) },
    onShare = { onShare(currentSlide) },
    onOpenExternal = { onOpenExternal(currentSlide) },
    onResetZoom = {
        state.videoScale = 1f
        state.videoOffset = Offset.Zero
    },
    onPreviousEpisode = {
        state.controlsInteractionSeq++
        if (exoPlayer.hasPreviousMediaItem()) {
            exoPlayer.seekToPreviousMediaItem()
        }
    },
    onNextEpisode = {
        state.controlsInteractionSeq++
        if (exoPlayer.hasNextMediaItem()) {
            exoPlayer.seekToNextMediaItem()
        }
    },
    onSeekDelta = { delta ->
        state.controlsInteractionSeq++
        state.seekByDelta(
            context = context,
            exoPlayer = exoPlayer,
            deltaMs = delta,
            isCurrentRarRolling = isCurrentRarRolling,
            currentRarToken = currentRarToken,
            rollingProgress = rollingProgressProvider(),
            streamDataSaverEnabled = streamDataSaverEnabled,
        )
    },
    onTogglePlayPause = {
        state.controlsInteractionSeq++
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            onPlayRequested()
            exoPlayer.play()
        }
    },
    onSkipIntro = {
        state.controlsInteractionSeq++
        if (state.seekByDelta(
                context = context,
                exoPlayer = exoPlayer,
                deltaMs = 85_000L,
                isCurrentRarRolling = isCurrentRarRolling,
                currentRarToken = currentRarToken,
                rollingProgress = rollingProgressProvider(),
                streamDataSaverEnabled = streamDataSaverEnabled,
            )
        ) {
            state.doubleTapSeekBackwardSec = 0
            state.doubleTapSeekForwardSec = 85
            state.doubleTapSeekForwardSeq++
        }
    },
    onPreviousChapter = {
        state.controlsInteractionSeq++
        val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val chs = state.chapters
        val curIdx = chs.indexOfLast { curPos >= it.startMs }
        val targetMs = when {
            curIdx >= 0 && curPos - chs[curIdx].startMs > 3_000L -> chs[curIdx].startMs
            curIdx > 0 -> chs[curIdx - 1].startMs
            else -> 0L
        }
        state.safeSeekTo(
            context = context,
            exoPlayer = exoPlayer,
            requestedPosMs = targetMs,
            seekParams = SeekParameters.CLOSEST_SYNC,
            isCurrentRarRolling = isCurrentRarRolling,
            currentRarToken = currentRarToken,
            rollingProgress = rollingProgressProvider(),
            streamDataSaverEnabled = streamDataSaverEnabled,
        )
    },
    onNextChapter = {
        state.controlsInteractionSeq++
        val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val nextCh = state.chapters.firstOrNull { it.startMs > curPos + 500L }
        if (nextCh != null) {
            state.safeSeekTo(
                context = context,
                exoPlayer = exoPlayer,
                requestedPosMs = nextCh.startMs,
                seekParams = SeekParameters.CLOSEST_SYNC,
                isCurrentRarRolling = isCurrentRarRolling,
                currentRarToken = currentRarToken,
                rollingProgress = rollingProgressProvider(),
                streamDataSaverEnabled = streamDataSaverEnabled,
            )
        }
    },
    onOpenChaptersSheet = {
        state.controlsInteractionSeq++
        state.showChaptersSheet = true
    },
    onSliderChange = { newVal ->
        state.isDraggingSlider = true
        state.sliderPositionMs = newVal
    },
    onSliderChangeFinished = {
        state.lastBurstSeekElapsedMs = 0L
        state.safeSeekTo(
            context = context,
            exoPlayer = exoPlayer,
            requestedPosMs = state.sliderPositionMs.toLong(),
            seekParams = SeekParameters.CLOSEST_SYNC,
            isCurrentRarRolling = isCurrentRarRolling,
            currentRarToken = currentRarToken,
            rollingProgress = rollingProgressProvider(),
            streamDataSaverEnabled = streamDataSaverEnabled,
        )
        state.isDraggingSlider = false
        state.controlsInteractionSeq++
    },
)
