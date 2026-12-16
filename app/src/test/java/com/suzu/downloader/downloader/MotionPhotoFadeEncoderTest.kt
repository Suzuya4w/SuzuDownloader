package com.suzu.downloader.downloader

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPhotoFadeEncoderTest {

    @Test
    fun `smoothstep clamps boundaries and is symmetric around 0_5`() {
        assertEquals(0f, MotionPhotoFadeEncoder.smoothstep(-0.5f), 1e-6f)
        assertEquals(0f, MotionPhotoFadeEncoder.smoothstep(0f), 1e-6f)
        assertEquals(0.5f, MotionPhotoFadeEncoder.smoothstep(0.5f), 1e-6f)
        assertEquals(1f, MotionPhotoFadeEncoder.smoothstep(1f), 1e-6f)
        assertEquals(1f, MotionPhotoFadeEncoder.smoothstep(2f), 1e-6f)

        val q1 = MotionPhotoFadeEncoder.smoothstep(0.25f)
        val q3 = MotionPhotoFadeEncoder.smoothstep(0.75f)
        assertEquals(1f, q1 + q3, 1e-5f)
        assertTrue(q1 < 0.25f) // ease-in curve
        assertTrue(q3 > 0.75f) // ease-out curve
    }

    @Test
    fun `computeFadeBlend stays 0 before fade window and reaches 1 at end`() {
        val dur = 5_000_000L
        val fade = 500_000L
        assertEquals(0f, MotionPhotoFadeEncoder.computeFadeBlend(0L, dur, fade), 1e-6f)
        assertEquals(0f, MotionPhotoFadeEncoder.computeFadeBlend(4_500_000L, dur, fade), 1e-6f)
        assertEquals(0.5f, MotionPhotoFadeEncoder.computeFadeBlend(4_750_000L, dur, fade), 1e-5f)
        assertEquals(1f, MotionPhotoFadeEncoder.computeFadeBlend(5_000_000L, dur, fade), 1e-6f)
        assertEquals(1f, MotionPhotoFadeEncoder.computeFadeBlend(5_500_000L, dur, fade), 1e-6f)
    }

    @Test
    fun `computeAudioFadeGain ramps smoothly from 1 to 0 over fade window`() {
        val dur = 4_000_000L
        val fade = 500_000L
        assertEquals(1f, MotionPhotoFadeEncoder.computeAudioFadeGain(0L, dur, fade), 1e-6f)
        assertEquals(1f, MotionPhotoFadeEncoder.computeAudioFadeGain(3_500_000L, dur, fade), 1e-6f)
        assertEquals(0.5f, MotionPhotoFadeEncoder.computeAudioFadeGain(3_750_000L, dur, fade), 1e-5f)
        assertEquals(0f, MotionPhotoFadeEncoder.computeAudioFadeGain(4_000_000L, dur, fade), 1e-6f)
    }

    @Test
    fun `applyPcm16Fade attenuates samples inside fade tail and leaves earlier audio intact`() {
        val sampleRate = 1000 // 1 frame = 1000 us for easy exact math
        val channels = 1
        val pcm = ByteArray(20) // 10 samples (10 ms)
        // Isi semua sampel dengan amplitudo konstan 10000
        for (i in 0 until 10) {
            pcm[i * 2] = (10_000 and 0xFF).toByte()
            pcm[i * 2 + 1] = ((10_000 ushr 8) and 0xFF).toByte()
        }

        // motionDur = 10_000 us, fadeDur = 5_000 us (fade mulai di t = 5_000 us = sampel ke-5)
        MotionPhotoFadeEncoder.applyPcm16Fade(
            pcmBytes = pcm,
            length = pcm.size,
            frameStartPtsUs = 0L,
            sampleRate = sampleRate,
            channelCount = channels,
            motionDurationUs = 10_000L,
            fadeDurationUs = 5_000L,
        )

        fun readSample(idx: Int): Int {
            val lo = pcm[idx * 2].toInt() and 0xFF
            val hi = pcm[idx * 2 + 1].toInt()
            return (hi shl 8) or lo
        }

        assertEquals(10_000, readSample(0))
        assertEquals(10_000, readSample(4))
        assertEquals(10_000, readSample(5)) // tepat awal fade -> gain 1.0
        assertEquals(6_000, readSample(7))  // 2/5 fade -> gain 0.6
        assertEquals(2_000, readSample(9))  // 4/5 fade -> gain 0.2
    }

    @Test
    fun `computeVideoQuadUvs maps all 4 rotations and normalizes negative or wrap angles`() {
        val uv0 = MotionPhotoFadeEncoder.computeVideoQuadUvs(0)
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f), uv0, 1e-6f)

        val uv90 = MotionPhotoFadeEncoder.computeVideoQuadUvs(90)
        assertArrayEquals(floatArrayOf(1f, 0f, 1f, 1f, 0f, 0f, 0f, 1f), uv90, 1e-6f)

        val uv180 = MotionPhotoFadeEncoder.computeVideoQuadUvs(180)
        assertArrayEquals(floatArrayOf(1f, 1f, 0f, 1f, 1f, 0f, 0f, 0f), uv180, 1e-6f)

        val uv270 = MotionPhotoFadeEncoder.computeVideoQuadUvs(270)
        assertArrayEquals(floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f), uv270, 1e-6f)

        assertArrayEquals(uv270, MotionPhotoFadeEncoder.computeVideoQuadUvs(-90), 1e-6f)
        assertArrayEquals(uv90, MotionPhotoFadeEncoder.computeVideoQuadUvs(450), 1e-6f)
    }
}
