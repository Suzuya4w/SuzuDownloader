package com.suzu.downloader.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun documentStartBootstrapJs_skipsChallengeAndAvoidsBridgeOrWindowOpenTampering() {
        val js = BraveAdblockManager.DOCUMENT_START_BOOTSTRAP_JS
        assertTrue(js.contains("__suzu_doc_start_installed"))
        assertTrue(js.contains("/cdn-cgi/"))
        assertTrue(js.contains("challenges.cloudflare.com"))
        assertTrue(js.contains("suzu-base-ad-css"))
        assertFalse(js.contains("SuzuShieldBridge"))
        assertFalse(js.contains("window.open ="))
    }

    @Test
    fun isChallengeUrl_matchesCloudflareAndDdosGuardEndpoints() {
        assertTrue(BraveAdblockManager.isChallengeUrl("https://example.com/cdn-cgi/bm/cv/result"))
        assertTrue(BraveAdblockManager.isChallengeUrl("https://challenges.cloudflare.com/turnstile/v0/api.js"))
        assertTrue(BraveAdblockManager.isChallengeUrl("https://example.com/.well-known/ddos-guard/check"))
        assertFalse(BraveAdblockManager.isChallengeUrl("https://example.com/ads/banner.js"))
    }

    @Test
    fun dynamicRulesFileName_matchesExpected() {
        assertEquals("dynamic_adblock_rules.txt", BraveAdblockManager.DYNAMIC_RULES_FILE)
    }

    @Test
    fun isPopupHijackUrl_blocksAffiliateAndAdRedirectsFromStreamingButAllowsSearchAndSameOrigin() {
        // Cross-origin popup to Shopee / affiliate / popunder from a streaming site must be blocked
        assertTrue(
            BraveAdblockManager.isPopupHijackUrl(
                targetUrl = "https://s.shopee.co.id/9f0abc123",
                sourceUrl = "https://stream-site.example.com/watch/ep1",
            )
        )
        assertTrue(
            BraveAdblockManager.isPopupHijackUrl(
                targetUrl = "https://shope.ee/xyz",
                sourceUrl = "https://stream-site.example.com/watch/ep1",
            )
        )
        assertTrue(
            BraveAdblockManager.isPopupHijackUrl(
                targetUrl = "intent://scan/#Intent;scheme=shopee;end",
                sourceUrl = "https://stream-site.example.com/watch/ep1",
            )
        )

        // Clicking Shopee from Google Search or navigating inside Shopee itself must be allowed
        assertFalse(
            BraveAdblockManager.isPopupHijackUrl(
                targetUrl = "https://shopee.co.id/product/123",
                sourceUrl = "https://www.google.com/search?q=laptop",
            )
        )
        assertFalse(
            BraveAdblockManager.isPopupHijackUrl(
                targetUrl = "https://s.shopee.co.id/promo",
                sourceUrl = "https://shopee.co.id/flash_sale",
            )
        )
        // Normal same-site or unrelated site navigation must be allowed
        assertFalse(
            BraveAdblockManager.isPopupHijackUrl(
                targetUrl = "https://drive.google.com/file/d/123/view",
                sourceUrl = "https://stream-site.example.com/watch/ep1",
            )
        )
    }
}
