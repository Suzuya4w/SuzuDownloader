package com.suzu.downloader.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BraveAdblockManagerTest {

    @Test
    fun generateCosmeticScript_containsSelectorsAndDefuser() {
        val cosmetic = CosmeticResources(
            hideSelectors = listOf(".ad-banner", "#sponsor-box"),
            injectedScript = "console.log('defuser');",
            genericHide = false,
        )

        val script = BraveAdblockManager.generateCosmeticScript(cosmetic)

        assertTrue(script.contains(".ad-banner, #sponsor-box"))
        assertTrue(script.contains("display: none !important"))
        assertTrue(script.contains("canRunAds = true"))
        assertTrue(script.contains("window.fuckadblock = undefined"))
        assertTrue(script.contains("console.log('defuser')"))
    }

    @Test
    fun documentStartBootstrapJs_containsBridgeCallAndWindowOpenGuard() {
        val js = BraveAdblockManager.DOCUMENT_START_BOOTSTRAP_JS
        assertTrue(js.contains("__suzu_doc_start_installed"))
        assertTrue(js.contains("SuzuShieldBridge.getCosmeticPayload"))
        assertTrue(js.contains("window.open = function"))
    }

    @Test
    fun dynamicRulesFileName_matchesExpected() {
        assertEquals("dynamic_adblock_rules.txt", BraveAdblockManager.DYNAMIC_RULES_FILE)
    }
}
