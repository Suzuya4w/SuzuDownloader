package com.suzu.downloader.data.model

import com.suzu.downloader.ui.components.CoverColorExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPlayerVisualConfigTest {

    @Test
    fun jsonRoundTrip_preservesAllModularFields() {
        val original = MusicPlayerVisualConfig(
            coverModule = PlayerCoverModule.VINYL_DISC,
            backdropModule = PlayerBackdropModule.SOLID_COLOR,
            backdropColorArgb = 0xFF281219L,
            backdropGradientEnabled = false,
            accentModule = PlayerAccentModule.CUSTOM_COLOR,
            customAccentArgb = 0xFFF43F5EL,
            compactLayout = true,
            cornerStyle = PlayerCornerStyle.SHARP,
        )
        val restored = MusicPlayerVisualConfig.fromJsonString(original.toJsonString())
        assertNotNull(restored)
        assertEquals(original, restored)
    }

    @Test
    fun presets_matchTheirOwnFactoryConfig() {
        for (preset in PlayerVisualPreset.entries) {
            val cfg = MusicPlayerVisualConfig.fromPreset(preset)
            assertTrue("Preset $preset should match itself", cfg.matchesPreset(preset))
        }
    }

    @Test
    fun coverColorExtractor_detectsLightVsDarkContrast() {
        assertFalse(CoverColorExtractor.isLightColor(0xFF000000L))
        assertFalse(CoverColorExtractor.isLightColor(0xFF141824L))
        assertTrue(CoverColorExtractor.isLightColor(0xFFF3EFE8L))
        assertTrue(CoverColorExtractor.isLightColor(0xFFFFFFFFL))
    }

    @Test
    fun coverColorExtractor_hslRoundTripAndPaletteExtraction() {
        val sample = 0xFF38BDF8L
        val hsl = CoverColorExtractor.argbToHsl(sample)
        val reconstructed = CoverColorExtractor.hslToArgb(hsl[0], hsl[1], hsl[2])
        val rDiff = kotlin.math.abs(((sample shr 16) and 0xFF) - ((reconstructed shr 16) and 0xFF))
        val gDiff = kotlin.math.abs(((sample shr 8) and 0xFF) - ((reconstructed shr 8) and 0xFF))
        val bDiff = kotlin.math.abs((sample and 0xFF) - (reconstructed and 0xFF))
        assertTrue(rDiff <= 2 && gDiff <= 2 && bDiff <= 2)

        val cyanPixels = IntArray(64) { 0xFF22A6F2.toInt() }
        val palette = CoverColorExtractor.extractPaletteFromArgbPixels(cyanPixels)
        // Backdrop must stay moody dark for crisp white text readability
        assertFalse(CoverColorExtractor.isLightColor(palette.backdropTopArgb))
        assertFalse(CoverColorExtractor.isLightColor(palette.backdropBottomArgb))
        // Accent on dark must be bright enough to pop
        assertTrue(CoverColorExtractor.relativeLuminance(palette.accentOnDarkArgb) > 0.35f)
    }
}
