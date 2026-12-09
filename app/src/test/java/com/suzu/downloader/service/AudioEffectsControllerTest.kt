package com.suzu.downloader.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AudioEffectsControllerTest {

    @Before
    fun setUp() {
        AudioEffectsController.resetForTest()
    }

    @Test
    fun presetCurveForBands_adaptsToDifferentBandCountsAndClampsToRange() {
        val fiveBands = AudioEffectsController.presetCurveForBands(AudioEqPreset.BASS_BOOST, 5, -1200, 1200)
        assertEquals(listOf(550, 350, 0, 100, 150), fiveBands)

        val tenBands = AudioEffectsController.presetCurveForBands(AudioEqPreset.ROCK, 10, -400, 400)
        assertEquals(10, tenBands.size)
        assertTrue(tenBands.all { it in -400..400 })
    }

    @Test
    fun applyPresetAndBandAdjustment_switchesToCustomAndUpdatesState() {
        AudioEffectsController.applyPreset(AudioEqPreset.BASS_BOOST)
        assertTrue(AudioEffectsController.state.value.enabled)
        assertEquals(AudioEqPreset.BASS_BOOST, AudioEffectsController.state.value.preset)
        assertEquals(450, AudioEffectsController.state.value.bassBoostStrength)

        AudioEffectsController.setBandLevel(0, 800)
        assertEquals(AudioEqPreset.CUSTOM, AudioEffectsController.state.value.preset)
        assertEquals(800, AudioEffectsController.state.value.bandLevelsMb[0])

        AudioEffectsController.setLoudnessGain(1500) // clamped to 1000
        assertEquals(AudioEffectsController.MAX_LOUDNESS_GAIN_MB, AudioEffectsController.state.value.loudnessGainMb)

        AudioEffectsController.reset()
        assertFalse(AudioEffectsController.state.value.enabled)
        assertEquals(AudioEqPreset.FLAT, AudioEffectsController.state.value.preset)
        assertEquals(0, AudioEffectsController.state.value.bassBoostStrength)
        assertEquals(0, AudioEffectsController.state.value.loudnessGainMb)
    }

    @Test
    fun serializeAndParseState_roundTripsCorrectly() {
        val sample = AudioEffectsState(
            enabled = true,
            preset = AudioEqPreset.VOCAL,
            bandLevelsMb = listOf(-150, 100, 450, 350, 100),
            bassBoostStrength = 300,
            loudnessGainMb = 500,
        )
        val raw = AudioEffectsController.serializeState(sample)
        val restored = AudioEffectsController.parseState(raw)

        assertTrue(restored.enabled)
        assertEquals(AudioEqPreset.VOCAL, restored.preset)
        assertEquals(sample.bandLevelsMb, restored.bandLevelsMb)
        assertEquals(300, restored.bassBoostStrength)
        assertEquals(500, restored.loudnessGainMb)
    }

    @Test
    fun formatFrequencyLabel_formatsHzAndKhzCleanly() {
        assertEquals("60Hz", AudioEffectsController.formatFrequencyLabel(60))
        assertEquals("910Hz", AudioEffectsController.formatFrequencyLabel(910))
        assertEquals("1kHz", AudioEffectsController.formatFrequencyLabel(1000))
        assertEquals("3.6kHz", AudioEffectsController.formatFrequencyLabel(3600))
        assertEquals("14kHz", AudioEffectsController.formatFrequencyLabel(14000))
    }
}
