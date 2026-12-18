package com.suzu.downloader.sniffer

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.text.TextOutput
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory

/**
 * [NextRenderersFactory] dengan dukungan offset sinkronisasi subtitle (`+/- ms`) secara real-time
 * tanpa perlu me-reload stream maupun men-seek ulang ExoPlayer.
 *
 * Bekerja seragam untuk subtitle tertanam (MKV ASS/SSA/SRT, MP4, HLS/DASH) maupun subtitle eksternal.
 */
@OptIn(UnstableApi::class)
class SubtitleDelayRenderersFactory(
    context: Context,
    private val delayMsProvider: () -> Long,
) : NextRenderersFactory(context) {

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        val rawTextRenderers = ArrayList<Renderer>()
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, rawTextRenderers)
        for (renderer in rawTextRenderers) {
            out.add(SubtitleDelayTextRenderer(renderer, delayMsProvider))
        }
    }
}

/**
 * Pembungkus [Renderer] untuk `TextRenderer` yang menggeser posisi waktu baca subtitle
 * sebesar `-delayMs`:
 * - `delayMs > 0` (+500 ms): subtitle muncul 500 ms lebih LAMBAT dari timeline video.
 * - `delayMs < 0` (-500 ms): subtitle muncul 500 ms lebih CEPAT dari timeline video.
 */
@OptIn(UnstableApi::class)
class SubtitleDelayTextRenderer(
    private val delegate: Renderer,
    private val delayMsProvider: () -> Long,
) : Renderer by delegate {

    private var streamOffsetUs: Long = C.TIME_UNSET
    private var currentTimeline: Timeline = Timeline.EMPTY
    private var currentPeriodId: MediaSource.MediaPeriodId? = null
    private var periodEndRendererPosUs: Long = C.TIME_UNSET
    private val reusablePeriod = Timeline.Period()

    override fun setTimeline(timeline: Timeline) {
        currentTimeline = timeline
        refreshPeriodEndPos()
        delegate.setTimeline(timeline)
    }

    override fun enable(
        configuration: RendererConfiguration,
        formats: Array<Format>,
        stream: SampleStream,
        positionUs: Long,
        joining: Boolean,
        mayRenderStartOfStream: Boolean,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        streamOffsetUs = offsetUs
        currentPeriodId = mediaPeriodId
        refreshPeriodEndPos()
        val adjustedPosUs = adjustPositionUs(positionUs, isCurrentStreamFinal = false)
        delegate.enable(
            configuration,
            formats,
            stream,
            adjustedPosUs,
            joining,
            mayRenderStartOfStream,
            startPositionUs,
            offsetUs,
            mediaPeriodId,
        )
    }

    override fun replaceStream(
        formats: Array<Format>,
        stream: SampleStream,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        streamOffsetUs = offsetUs
        currentPeriodId = mediaPeriodId
        refreshPeriodEndPos()
        delegate.replaceStream(formats, stream, startPositionUs, offsetUs, mediaPeriodId)
    }

    override fun resetPosition(positionUs: Long) {
        delegate.resetPosition(adjustPositionUs(positionUs, isCurrentStreamFinal = false))
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val adjustedPosUs = adjustPositionUs(positionUs, isCurrentStreamFinal = delegate.isCurrentStreamFinal)
        delegate.render(adjustedPosUs, elapsedRealtimeUs)
    }

    private fun adjustPositionUs(positionUs: Long, isCurrentStreamFinal: Boolean): Long {
        return computeAdjustedPositionUs(
            positionUs = positionUs,
            streamOffsetUs = streamOffsetUs,
            delayMs = delayMsProvider(),
            isCurrentStreamFinal = isCurrentStreamFinal,
            periodEndRendererPosUs = periodEndRendererPosUs,
        )
    }

    private fun refreshPeriodEndPos() {
        val offset = streamOffsetUs
        val periodId = currentPeriodId
        if (offset == C.TIME_UNSET || periodId == null || currentTimeline.isEmpty) {
            periodEndRendererPosUs = C.TIME_UNSET
            return
        }
        val periodIndex = currentTimeline.getIndexOfPeriod(periodId.periodUid)
        if (periodIndex == C.INDEX_UNSET) {
            periodEndRendererPosUs = C.TIME_UNSET
            return
        }
        val period = currentTimeline.getPeriod(periodIndex, reusablePeriod)
        periodEndRendererPosUs = if (period.durationUs != C.TIME_UNSET && period.durationUs > 0L) {
            offset + period.durationUs
        } else {
            C.TIME_UNSET
        }
    }

    companion object {
        /**
         * Menghitung posisi waktu efektif bagi `TextRenderer` berdasarkan offset delay.
         *
         * Menjamin dua hal:
         * 1. Tidak pernah turun di bawah `streamOffsetUs` (menghindari timestamp negatif pada `CueGroup`).
         * 2. Saat video sudah mencapai akhir episode (`positionUs >= periodEndRendererPosUs`),
         *    posisi dikembalikan normal agar `TextRenderer` tidak menahan auto-next episode.
         */
        fun computeAdjustedPositionUs(
            positionUs: Long,
            streamOffsetUs: Long,
            delayMs: Long,
            isCurrentStreamFinal: Boolean = false,
            periodEndRendererPosUs: Long = C.TIME_UNSET,
        ): Long {
            if (delayMs == 0L) return positionUs
            if (isCurrentStreamFinal &&
                periodEndRendererPosUs != C.TIME_UNSET &&
                positionUs >= periodEndRendererPosUs
            ) {
                return positionUs
            }
            val delayUs = delayMs * 1_000L
            val shifted = positionUs - delayUs
            val floorUs = if (streamOffsetUs != C.TIME_UNSET && streamOffsetUs >= 0L) {
                streamOffsetUs
            } else {
                0L
            }
            return shifted.coerceAtLeast(floorUs)
        }
    }
}
