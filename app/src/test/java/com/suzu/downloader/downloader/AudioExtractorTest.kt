package com.suzu.downloader.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioExtractorTest {

    @Test
    fun isSupportedMp4AudioMime_aacFormats_returnsTrue() {
        assertTrue(AudioExtractor.isSupportedMp4AudioMime("audio/mp4a-latm"))
        assertTrue(AudioExtractor.isSupportedMp4AudioMime("AUDIO/MP4A-LATM"))
        assertTrue(AudioExtractor.isSupportedMp4AudioMime("audio/aac"))
        assertTrue(AudioExtractor.isSupportedMp4AudioMime("AUDIO/AAC"))
    }

    @Test
    fun isSupportedMp4AudioMime_amrFormats_returnsTrue() {
        assertTrue(AudioExtractor.isSupportedMp4AudioMime("audio/3gpp"))
        assertTrue(AudioExtractor.isSupportedMp4AudioMime("audio/amr-wb"))
    }

    @Test
    fun isSupportedMp4AudioMime_unsupportedFormats_returnsFalse() {
        // Opus (YouTube WebM DASH stream)
        assertFalse(AudioExtractor.isSupportedMp4AudioMime("audio/opus"))
        assertFalse(AudioExtractor.isSupportedMp4AudioMime("audio/x-opus"))
        // Vorbis (YouTube WebM DASH stream)
        assertFalse(AudioExtractor.isSupportedMp4AudioMime("audio/vorbis"))
        // Others
        assertFalse(AudioExtractor.isSupportedMp4AudioMime("audio/flac"))
        assertFalse(AudioExtractor.isSupportedMp4AudioMime("audio/webm"))
        assertFalse(AudioExtractor.isSupportedMp4AudioMime("audio/x-matroska"))
        assertFalse(AudioExtractor.isSupportedMp4AudioMime(null))
        assertFalse(AudioExtractor.isSupportedMp4AudioMime(""))
        assertFalse(AudioExtractor.isSupportedMp4AudioMime("   "))
    }

    @Test
    fun canRemuxOpusToOgg_acceptsOpusAndOggOnApi29Plus_rejectsM4aOrOlderSdk() {
        assertTrue(AudioExtractor.canRemuxOpusToOgg("audio/opus", "track.opus", sdkInt = 29))
        assertTrue(AudioExtractor.canRemuxOpusToOgg("audio/x-opus", "track.ogg", sdkInt = 34))
        assertFalse(AudioExtractor.canRemuxOpusToOgg("audio/opus", "track.m4a", sdkInt = 34))
        assertFalse(AudioExtractor.canRemuxOpusToOgg("audio/opus", "track.opus", sdkInt = 28))
        assertFalse(AudioExtractor.canRemuxOpusToOgg("audio/vorbis", "track.ogg", sdkInt = 34))
        assertFalse(AudioExtractor.canRemuxOpusToOgg("audio/mp4a-latm", "track.opus", sdkInt = 34))
    }

    @Test
    fun mapExtractorFlagsToBufferFlags_mapsSyncAndPartialFlagsSafely() {
        assertEquals(0, AudioExtractor.mapExtractorFlagsToBufferFlags(0))
        assertEquals(
            MediaCodec.BUFFER_FLAG_KEY_FRAME,
            AudioExtractor.mapExtractorFlagsToBufferFlags(MediaExtractor.SAMPLE_FLAG_SYNC),
        )
        assertEquals(
            MediaCodec.BUFFER_FLAG_PARTIAL_FRAME,
            AudioExtractor.mapExtractorFlagsToBufferFlags(MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME),
        )
        assertEquals(
            MediaCodec.BUFFER_FLAG_KEY_FRAME or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME,
            AudioExtractor.mapExtractorFlagsToBufferFlags(
                MediaExtractor.SAMPLE_FLAG_SYNC or
                    MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME or
                    MediaExtractor.SAMPLE_FLAG_ENCRYPTED
            ),
        )
    }
}
