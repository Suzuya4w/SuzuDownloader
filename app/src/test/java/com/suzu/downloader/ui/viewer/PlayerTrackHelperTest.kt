package com.suzu.downloader.ui.viewer

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerTrackHelperTest {

    @Test
    fun buildTrackDisplayLabel_formatsAudioWithChannelsAndBitrate() {
        val label = PlayerTrackHelper.buildTrackDisplayLabel(
            language = "en",
            label = null,
            channelCount = 2,
            bitrate = 128_000,
            trackType = C.TRACK_TYPE_AUDIO,
            fallbackIndex = 1,
            unknownTrackLabel = "Track",
        )
        assertTrue(label.contains("Stereo"))
        assertTrue(label.contains("128 kbps"))

        val surroundLabel = PlayerTrackHelper.buildTrackDisplayLabel(
            language = "ja",
            label = "Original",
            channelCount = 6,
            bitrate = Format.NO_VALUE,
            trackType = C.TRACK_TYPE_AUDIO,
            fallbackIndex = 2,
            unknownTrackLabel = "Track",
        )
        assertTrue(surroundLabel.contains("(Original)"))
        assertTrue(surroundLabel.contains("5.1"))
    }

    @Test
    fun buildTrackDisplayLabel_handlesUnknownLanguageAndCustomLabel() {
        assertEquals(
            "Indonesia (CC)",
            PlayerTrackHelper.buildTrackDisplayLabel(
                language = "und",
                label = "Indonesia (CC)",
                channelCount = Format.NO_VALUE,
                bitrate = Format.NO_VALUE,
                trackType = C.TRACK_TYPE_TEXT,
                fallbackIndex = 1,
                unknownTrackLabel = "Track",
            ),
        )

        assertEquals(
            "Trek 2",
            PlayerTrackHelper.buildTrackDisplayLabel(
                language = null,
                label = "",
                channelCount = Format.NO_VALUE,
                bitrate = Format.NO_VALUE,
                trackType = C.TRACK_TYPE_TEXT,
                fallbackIndex = 2,
                unknownTrackLabel = "Trek",
            ),
        )
    }

    @Test
    fun extractTrackOptions_emptyTracks_returnsEmptyList() {
        assertTrue(PlayerTrackHelper.extractTrackOptions(Tracks.EMPTY, C.TRACK_TYPE_AUDIO).isEmpty())
        assertTrue(PlayerTrackHelper.extractTrackOptions(Tracks.EMPTY, C.TRACK_TYPE_TEXT).isEmpty())
    }

    @Test
    fun resolveSubtitleMimeType_mapsCommonSubtitleFormats() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, PlayerTrackHelper.resolveSubtitleMimeType("movie.srt"))
        assertEquals(MimeTypes.TEXT_VTT, PlayerTrackHelper.resolveSubtitleMimeType("https://cdn.example.com/sub.vtt?token=1"))
        assertEquals(MimeTypes.TEXT_SSA, PlayerTrackHelper.resolveSubtitleMimeType("anime.ass"))
        assertEquals(MimeTypes.TEXT_SSA, PlayerTrackHelper.resolveSubtitleMimeType("anime.SSA"))
        assertEquals(MimeTypes.APPLICATION_TTML, PlayerTrackHelper.resolveSubtitleMimeType("caption.ttml"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, PlayerTrackHelper.resolveSubtitleMimeType("content://media/external/file/123"))
    }
}
