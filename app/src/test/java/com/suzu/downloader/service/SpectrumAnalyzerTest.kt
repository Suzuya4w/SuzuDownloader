package com.suzu.downloader.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SpectrumAnalyzerTest {

    @Test
    fun computeBands_separatesLowKickFromHighPresence() {
        val sampleRate = 44100
        val analyzer = SpectrumAnalyzer(sampleRateHz = sampleRate)

        // Sinyal 65 Hz (band 1)
        for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
            val s = (0.6f * sin(2.0 * PI * 65.0 * i / sampleRate)).toFloat()
            analyzer.pushMonoSample(s)
        }
        assertTrue(analyzer.isReady())
        val lowBands = analyzer.computeBands()
        assertEquals(SpectrumAnalyzer.BAND_COUNT, lowBands.size)
        val lowPeak = lowBands.subList(0, 4).max()
        val highPeak = lowBands.subList(12, 24).max()
        assertTrue("Expected low band peak ($lowPeak) >> high bands ($highPeak)", lowPeak > highPeak * 3f)

        // Sinyal 4450 Hz (band 18)
        analyzer.reset(sampleRate)
        for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
            val s = (0.6f * sin(2.0 * PI * 4450.0 * i / sampleRate)).toFloat()
            analyzer.pushMonoSample(s)
        }
        val trebleBands = analyzer.computeBands()
        val treblePeak = trebleBands.subList(16, 21).max()
        val subBass = trebleBands.subList(0, 4).max()
        assertTrue("Expected treble peak ($treblePeak) >> sub-bass ($subBass)", treblePeak > subBass * 3f)
    }

    @Test
    fun computeBands_retainsKickPunchUnderHeavyRockMix() {
        val sampleRate = 44100
        val analyzer = SpectrumAnalyzer(sampleRateHz = sampleRate)

        // Fase 1: Gitar & cymbal padat terus-menerus (1.2 kHz + 5.5 kHz) tanpa kick
        repeat(4) { block ->
            for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
                val n = block * SpectrumAnalyzer.FFT_WINDOW + i
                val guitar = 0.38f * sin(2.0 * PI * 1200.0 * n / sampleRate).toFloat()
                val cymbal = 0.28f * sin(2.0 * PI * 5550.0 * n / sampleRate).toFloat()
                analyzer.pushMonoSample(guitar + cymbal)
            }
            analyzer.computeBands()
        }
        val beforeKick = analyzer.computeBands()
        val lowBefore = beforeKick.subList(0, 3).average()

        // Fase 2: Kick drum jatuh (65 Hz) di tengah gitar & cymbal padat
        for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
            val guitar = 0.38f * sin(2.0 * PI * 1200.0 * i / sampleRate).toFloat()
            val cymbal = 0.28f * sin(2.0 * PI * 5550.0 * i / sampleRate).toFloat()
            val kick = 0.55f * sin(2.0 * PI * 65.0 * i / sampleRate).toFloat()
            analyzer.pushMonoSample((guitar + cymbal + kick).coerceIn(-1f, 1f))
        }
        val onKick = analyzer.computeBands()
        val lowOnKick = onKick.subList(0, 3).max()
        assertTrue(
            "Expected kick drum ($lowOnKick) to punch sharply above pre-kick low ($lowBefore)",
            lowOnKick > 0.55f && lowOnKick > lowBefore + 0.35,
        )
    }

    @Test
    fun computeBands_contrastsQuietPreDropWithBeatDropAndGrandPause() {
        val sampleRate = 44100
        val analyzer = SpectrumAnalyzer(sampleRateHz = sampleRate)

        // 1. Bagian awal keras untuk menetapkan referensi puncak global
        repeat(4) { block ->
            for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
                val n = block * SpectrumAnalyzer.FFT_WINDOW + i
                val s = (0.75f * sin(2.0 * PI * 86.0 * n / sampleRate)).toFloat()
                analyzer.pushMonoSample(s)
            }
            analyzer.computeBands()
        }

        // 2. Build-up pelan (~22 dB di bawah puncak): bar harus turun tenang, tidak terdongkrak ke puncak
        repeat(4) { block ->
            for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
                val n = block * SpectrumAnalyzer.FFT_WINDOW + i
                val s = (0.025f * sin(2.0 * PI * 1050.0 * n / sampleRate)).toFloat()
                analyzer.pushMonoSample(s)
            }
            analyzer.computeBands()
        }
        val preDrop = analyzer.computeBands()
        val preDropPeak = preDrop.max()
        assertTrue("Expected quiet pre-drop peak ($preDropPeak) to stay restrained (< 0.45)", preDropPeak < 0.45f)

        // 3. Beat drop menghantam: harus melonjak jauh di atas build-up
        for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
            val kick = 0.78f * sin(2.0 * PI * 65.0 * i / sampleRate).toFloat()
            val guitar = 0.30f * sin(2.0 * PI * 1340.0 * i / sampleRate).toFloat()
            analyzer.pushMonoSample((kick + guitar).coerceIn(-1f, 1f))
        }
        val onDrop = analyzer.computeBands()
        val dropLowPeak = onDrop.subList(0, 4).max()
        assertTrue("Expected beat drop ($dropLowPeak) to surge above pre-drop ($preDropPeak)", dropLowPeak > 0.80f && dropLowPeak > preDropPeak + 0.35f)

        // 4. Grand pause (ekor reverb sangat pelan / senyap): harus jatuh bersih ke nol
        repeat(8) { block ->
            for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
                val n = block * SpectrumAnalyzer.FFT_WINDOW + i
                val tail = (0.0005f * sin(2.0 * PI * 305.0 * n / sampleRate)).toFloat()
                analyzer.pushMonoSample(tail)
            }
            analyzer.computeBands()
        }
        val grandPause = analyzer.computeBands()
        val pausePeak = grandPause.max()
        assertTrue("Expected grand pause ($pausePeak) to drop cleanly near 0", pausePeak < 0.02f)
    }

    @Test
    fun pushMonoSample_capturesBriefDrumTransientInEnvelopeAcrossLargeChunk() {
        val sampleRate = 44100
        val analyzer = SpectrumAnalyzer(sampleRateHz = sampleRate)

        // Gitar konstan sebelum chunk besar
        repeat(3) { block ->
            for (i in 0 until SpectrumAnalyzer.FFT_WINDOW) {
                val n = block * SpectrumAnalyzer.FFT_WINDOW + i
                analyzer.pushMonoSample((0.25f * sin(2.0 * PI * 1340.0 * n / sampleRate)).toFloat())
            }
            analyzer.computeBands()
        }

        // Simulasikan burst 2560 sampel (~58 ms) dengan pukulan kick singkat di 768 sampel awal lalu kembali gitar
        for (i in 0 until 2560) {
            val guitar = (0.25f * sin(2.0 * PI * 1340.0 * i / sampleRate)).toFloat()
            val kick = if (i < 768) (0.70f * sin(2.0 * PI * 65.0 * i / sampleRate)).toFloat() else 0f
            analyzer.pushMonoSample((guitar + kick).coerceIn(-1f, 1f))
        }
        val bands = analyzer.computeBands()
        val kickBand = bands.subList(0, 4).max()
        assertTrue("Expected envelope to retain early transient kick ($kickBand) across burst chunk", kickBand > 0.65f)
    }

    @Test
    fun computeBands_dualWindowSharpensSubBassSeparation() {
        val sampleRate = 44100
        val analyzer = SpectrumAnalyzer(sampleRateHz = sampleRate)

        // Isi warm-up hingga bass window 2048 aktif penuh, lalu bersihkan envelope fase transisi 1024
        for (i in 0 until SpectrumAnalyzer.BASS_FFT_WINDOW) {
            val s = (0.7f * sin(2.0 * PI * 48.0 * i / sampleRate)).toFloat()
            analyzer.pushMonoSample(s)
        }
        analyzer.computeBands()

        // Dorong 2 hop penuh berikutnya dalam mode dual-window 2048-sampel agar peluruhan startup 1024 selesai
        for (i in SpectrumAnalyzer.BASS_FFT_WINDOW until (SpectrumAnalyzer.BASS_FFT_WINDOW + SpectrumAnalyzer.HOP_SIZE * 2)) {
            val s = (0.7f * sin(2.0 * PI * 48.0 * i / sampleRate)).toFloat()
            analyzer.pushMonoSample(s)
            if ((i - SpectrumAnalyzer.BASS_FFT_WINDOW + 1) % SpectrumAnalyzer.HOP_SIZE == 0) {
                analyzer.computeBands()
            }
        }
        val bands = analyzer.computeBands()
        assertTrue(
            "Expected 48 Hz band (${bands[0]}) to separate sharply above 112 Hz band (${bands[3]})",
            bands[0] > 0.85f && bands[0] > bands[3] + 0.55f,
        )
    }

    @Test
    fun spectrumDelayQueue_delaysReleaseAndFlushesInstantlyOnBump() {
        val queue = SpectrumDelayQueue()
        val frame1 = List(PlaybackService.SPECTRUM_BAND_COUNT) { 0.8f }
        val gen1 = queue.enqueue(frame1, nowMs = 1000L, delayMs = 270L)

        val tooEarly = queue.pollDue(nowMs = 1100L)
        assertNull(tooEarly.bands)
        assertEquals(170L, tooEarly.nextWaitMs)

        val onTime = queue.pollDue(nowMs = 1270L)
        assertEquals(frame1, onTime.bands)
        assertEquals(gen1, onTime.generation)
        assertEquals(-1L, onTime.nextWaitMs)

        val frame2 = List(PlaybackService.SPECTRUM_BAND_COUNT) { 0.9f }
        val gen2 = queue.enqueue(frame2, nowMs = 2000L, delayMs = 270L)
        val genAfterFlush = queue.clearAndBumpGeneration()
        assertTrue(genAfterFlush > gen2)

        val afterFlush = queue.pollDue(nowMs = 2500L)
        assertNull(afterFlush.bands)
        assertEquals(-1L, afterFlush.nextWaitMs)
    }

    @Test
    fun resolveEffectiveLatencyMs_clampsNegativeOffsetToZero() {
        assertEquals(0L, PlaybackService.resolveEffectiveLatencyMs(baseLatencyMs = 35L, offsetMs = -100L))
        assertEquals(0L, PlaybackService.resolveEffectiveLatencyMs(baseLatencyMs = 25L, offsetMs = -25L))
        assertEquals(80L, PlaybackService.resolveEffectiveLatencyMs(baseLatencyMs = 180L, offsetMs = -100L))
        assertEquals(230L, PlaybackService.resolveEffectiveLatencyMs(baseLatencyMs = 180L, offsetMs = 50L))
    }
}
