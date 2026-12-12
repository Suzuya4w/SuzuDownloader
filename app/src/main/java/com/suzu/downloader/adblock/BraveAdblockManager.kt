package com.suzu.downloader.adblock

import com.suzu.downloader.R
import com.suzu.downloader.ui.util.AppStrings

import android.content.Context
import android.util.Log
import com.suzu.downloader.data.network.NetworkClientProvider
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONObject
import java.io.File

data class CosmeticResources(
    val hideSelectors: List<String>,
    val injectedScript: String,
    val genericHide: Boolean,
)

class BraveAdblockManager private constructor(context: Context) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile
    private var enginePtr: Long = 0L
    @Volatile
    private var readySignal = CompletableDeferred<Boolean>()
    private val rwLock = java.util.concurrent.locks.ReentrantReadWriteLock()
    private val initLock = Any()
    private val updateMutex = Mutex()
    private val cosmeticCache: MutableMap<String, CosmeticResources> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, CosmeticResources>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CosmeticResources>?): Boolean = size > 256
        }
    )
    private val blockDecisionCache: MutableMap<String, Boolean> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 1024
        }
    )

    init {
        scope.launch {
            initEngine(context.applicationContext)
        }
    }

    companion object {
        const val DYNAMIC_RULES_FILE = "dynamic_adblock_rules.txt"
        private const val CACHE_FILE_NAME = "adblock_rules_v2.dat"
        private const val ASSETS_RULES_FILE = "adblock_rules.txt"
        private const val ASSETS_RESOURCES_FILE = "resources.json"

        const val DOCUMENT_START_BOOTSTRAP_JS = """
(function() {
    try {
        var href = location.href || '';
        if (href.indexOf('/cdn-cgi/') !== -1 ||
            location.hostname === 'challenges.cloudflare.com' ||
            href.indexOf('/.well-known/ddos-guard') !== -1) {
            return;
        }
    } catch (e) {}

    if (window.__suzu_doc_start_installed) return;
    window.__suzu_doc_start_installed = true;

    // Anti-adblock defuser stubs + generic ad container CSS di document_start (murni lokal tanpa bridge atau override)
    try {
        window.fuckadblock = undefined;
        window.BlockAdBlock = undefined;
        window.canRunAds = true;
        window.isAdBlocked = function() { return false; };
    } catch (e) {}

    try {
        function injectBaseAdCss() {
            var target = document.head || document.documentElement;
            if (!target) {
                document.addEventListener('DOMContentLoaded', injectBaseAdCss, { once: true });
                return;
            }
            if (document.getElementById('suzu-base-ad-css')) return;
            var style = document.createElement('style');
            style.id = 'suzu-base-ad-css';
            style.type = 'text/css';
            style.textContent = 'ins.adsbygoogle, [id^="google_ads_"], [id^="div-gpt-ad"], iframe[src*="doubleclick.net"], iframe[src*="googlesyndication.com"], iframe[src*="adsterra"], iframe[src*="exoclick"], .ad-overlay, .adsbox { display: none !important; visibility: hidden !important; height: 0 !important; width: 0 !important; pointer-events: none !important; }';
            target.appendChild(style);
        }
        injectBaseAdCss();
    } catch (e) {}
})();
"""

        @Volatile
        private var INSTANCE: BraveAdblockManager? = null

        fun isChallengeUrl(url: String): Boolean {
            if (url.isBlank()) return false
            val lower = url.lowercase()
            return lower.contains("/cdn-cgi/") ||
                lower.contains("challenges.cloudflare.com") ||
                lower.contains("/.well-known/ddos-guard")
        }

        private val SEARCH_OR_COMMERCE_SOURCE_HOSTS = listOf(
            "google.",
            "bing.com",
            "duckduckgo.com",
            "yahoo.com",
            "yandex.",
            "ecosia.org",
            "search.brave.com",
            "shopee.",
            "tokopedia.",
            "lazada.",
            "blibli.",
        )

        private val POPUP_AFFILIATE_OR_AD_DOMAINS = setOf(
            "shopee.co.id",
            "s.shopee.co.id",
            "shope.ee",
            "shp.ee",
            "shopee.com",
            "tokopedia.link",
            "c.lazada.co.id",
            "invol.co",
            "goeco.mobi",
            "adf.ly",
            "ouo.io",
            "ouo.press",
            "shorte.st",
            "clk.sh",
            "linkvertise.com",
            "popads.net",
            "popcash.net",
            "exoclick.com",
            "adsterra.com",
            "propellerads.com",
            "hilltopads.net",
            "clickadu.com",
            "monetag.com",
            "acscdn.com",
            "profitablecpmrate.com",
            "highperformanceformat.com",
            "effectiveratecpm.com",
            "tsyndicate.com",
            "realsrv.com",
            "a-ads.com",
            "juicyads.com",
            "trafficjunky.com",
        )

        private fun extractHostLower(url: String): String {
            return try {
                java.net.URI(url.trim()).host?.lowercase()?.removePrefix("www.").orEmpty()
            } catch (_: Exception) {
                ""
            }
        }

        private fun hostMatchesDomain(host: String, domain: String): Boolean {
            return host == domain || host.endsWith(".$domain")
        }

        /**
         * Mendeteksi popup / redirect lintas-domain ke tautan afiliasi e-commerce (misal Shopee/Tokopedia)
         * atau domain rotator iklan saat dipicu dari halaman non-pencarian (misal klik Play video streaming).
         * Tidak memblokir jika user memang menelusuri dari mesin pencari atau membuka dari situs e-commerce itu sendiri.
         */
        fun isPopupHijackUrl(targetUrl: String, sourceUrl: String): Boolean {
            val trimmed = targetUrl.trim()
            if (trimmed.isBlank()) return false
            val lower = trimmed.lowercase()
            if (lower.startsWith("intent://") ||
                lower.startsWith("market://") ||
                lower.startsWith("shopee://") ||
                lower.startsWith("tokopedia://") ||
                lower.startsWith("lazada://")
            ) {
                return true
            }
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false

            val targetHost = extractHostLower(trimmed)
            if (targetHost.isBlank()) return false
            val sourceHost = extractHostLower(sourceUrl)

            if (sourceHost.isNotBlank()) {
                if (targetHost == sourceHost || targetHost.endsWith(".$sourceHost") || sourceHost.endsWith(".$targetHost")) {
                    return false
                }
                if (SEARCH_OR_COMMERCE_SOURCE_HOSTS.any { sourceHost.contains(it) }) {
                    return false
                }
            }

            return POPUP_AFFILIATE_OR_AD_DOMAINS.any { domain -> hostMatchesDomain(targetHost, domain) }
        }

        fun getInstance(context: Context): BraveAdblockManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: BraveAdblockManager(context).also { INSTANCE = it }
            }
        }

        /**
         * Menghasilkan script JavaScript lengkap (CSS injection + anti-adblock defusers)
         * untuk disuntikkan sebelum DOM selesai dimuat (addDocumentStartJavaScript).
         */
        fun generateCosmeticScript(cosmetic: CosmeticResources?): String {
            val selectors = cosmetic?.hideSelectors.orEmpty()
            val scriptlet = cosmetic?.injectedScript.orEmpty()

            val cssBlock = if (selectors.isNotEmpty()) {
                val safeCssRule = JSONObject.quote(
                    "${selectors.joinToString(", ")} { display: none !important; visibility: hidden !important; height: 0 !important; width: 0 !important; pointer-events: none !important; }"
                )
                """
                (function() {
                    function injectStyle() {
                        var target = document.head || document.documentElement;
                        if (target) {
                            if (document.getElementById('suzu-shield-style')) return;
                            var style = document.createElement('style');
                            style.id = 'suzu-shield-style';
                            style.type = 'text/css';
                            style.textContent = $safeCssRule;
                            target.appendChild(style);
                        } else {
                            document.addEventListener('DOMContentLoaded', injectStyle, { once: true });
                        }
                    }
                    injectStyle();
                })();
                """.trimIndent()
            } else ""

            val scriptletBlock = if (scriptlet.isNotBlank()) {
                val quotedScriptlet = JSONObject.quote(scriptlet)
                """
                if (!window.__suzu_scriptlet_injected) {
                    window.__suzu_scriptlet_injected = true;
                    try {
                        (new Function($quotedScriptlet))();
                    } catch(e) {}
                }
                """.trimIndent()
            } else ""

            // uBlock/Brave anti-adblock defuser stubs (melindungi pemutar video web dari freeze)
            val defuserBlock = """
            (function() {
                try {
                    window.fuckadblock = undefined;
                    window.BlockAdBlock = undefined;
                    window.canRunAds = true;
                    window.isAdBlocked = function() { return false; };
                } catch(e) {}
            })();
            """.trimIndent()

            return """
            (function() {
                $defuserBlock
                $cssBlock
                $scriptletBlock
            })();
            """.trimIndent()
        }
    }

    private fun initEngine(appContext: Context, forceRebuild: Boolean = false) {
        try {
            if (!BraveAdblockBridge.isAvailable()) return

            synchronized(initLock) {
                if (!forceRebuild && enginePtr != 0L) return
                if (forceRebuild && readySignal.isCompleted) {
                    readySignal = CompletableDeferred()
                }

                // Bersihkan cache lama (v1) bila ada
                val oldCache = File(appContext.filesDir, "adblock_rules.dat")
                if (oldCache.exists()) {
                    oldCache.delete()
                }

                val resourcesJson = try {
                    appContext.assets.open(ASSETS_RESOURCES_FILE)
                        .bufferedReader()
                        .use { it.readText() }
                } catch (_: Throwable) {
                    ""
                }

                val dynamicRulesFile = File(appContext.filesDir, DYNAMIC_RULES_FILE)
                val cacheFile = File(appContext.filesDir, CACHE_FILE_NAME)

                // Jika berkas aturan dinamis lebih baru dari cache serialisasi, invalidate cache
                if (cacheFile.exists() && dynamicRulesFile.exists() && dynamicRulesFile.lastModified() > cacheFile.lastModified()) {
                    cacheFile.delete()
                }

                var newPtr = 0L
                if (!forceRebuild && cacheFile.exists() && cacheFile.length() > 0) {
                    try {
                        val bytes = cacheFile.readBytes()
                        newPtr = BraveAdblockBridge.createEngineFromSerialized(bytes, resourcesJson)
                    } catch (_: Throwable) {
                        newPtr = 0L
                        cacheFile.delete()
                    }
                }

                if (newPtr == 0L) {
                    try {
                        // Prioritaskan dynamic_adblock_rules.txt jika ada dan tidak kosong, fallback ke assets
                        val rulesText = if (dynamicRulesFile.exists() && dynamicRulesFile.length() > 0) {
                            dynamicRulesFile.readText(Charsets.UTF_8)
                        } else {
                            appContext.assets.open(ASSETS_RULES_FILE)
                                .bufferedReader()
                                .use { it.readText() }
                        }
                        newPtr = BraveAdblockBridge.createEngineFromRules(rulesText, resourcesJson)

                        if (newPtr != 0L) {
                            val serialized = BraveAdblockBridge.serializeEngine(newPtr)
                            if (serialized != null && serialized.isNotEmpty()) {
                                cacheFile.writeBytes(serialized)
                            }
                        }
                    } catch (_: Throwable) {}
                }

                if (newPtr != 0L) {
                    val writeLock = rwLock.writeLock()
                    writeLock.lock()
                    val previousPtr = try {
                        val old = enginePtr
                        enginePtr = newPtr
                        old
                    } finally {
                        writeLock.unlock()
                    }
                    cosmeticCache.clear()
                    blockDecisionCache.clear()
                    if (previousPtr != 0L && previousPtr != newPtr) {
                        try {
                            BraveAdblockBridge.destroyEngine(previousPtr)
                        } catch (_: Throwable) {}
                    }
                }
            }
        } finally {
            if (!readySignal.isCompleted) {
                readySignal.complete(enginePtr != 0L)
            }
        }
    }

    /**
     * Mengunduh dan menggabungkan daftar filter terbaru dari EasyList, uBlock Filters, dan ABPindo.
     * Disimpan sementara ke file .tmp lalu di-rename secara atomik ke dynamic_adblock_rules.txt,
     * membersihkan cache .dat lama, dan menginisialisasi ulang engine Rust secara thread-safe.
     */
    suspend fun updateFilterLists(context: Context): Result<Int> = withContext(Dispatchers.IO) {
        updateMutex.withLock {
            val appContext = context.applicationContext
        val filterUrls = listOf(
            "https://easylist.to/easylist/easylist.txt",
            "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt",
            "https://raw.githubusercontent.com/abpindo/indonesianadblockrules/master/subscriptions/abpindo.txt",
        )
        val client = NetworkClientProvider.defaultClient
        val downloadedBodies = coroutineScope {
            filterUrls.map { url ->
                async(Dispatchers.IO) {
                    try {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) SuzuDownloader/1.0")
                            .build()
                        client.newCall(req).execute().use { response ->
                            if (response.isSuccessful) {
                                val body = response.body?.string()
                                if (!body.isNullOrBlank()) url to body else null
                            } else null
                        }
                    } catch (e: Exception) {
                        Log.w("BraveAdblockManager", "Gagal mengunduh filter dari $url: ${e.message}")
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val combinedRules = StringBuilder()
        var downloadedCount = 0
        for ((url, body) in downloadedBodies) {
            combinedRules.append("\n! ----- Source: $url -----\n")
            combinedRules.append(body)
            combinedRules.append("\n")
            downloadedCount++
        }

        if (downloadedCount == 0 || combinedRules.isBlank()) {
            return@withContext Result.failure(Exception(AppStrings.get(R.string.err_adblock_download_all_failed, "Failed to download adblock filters from all sources")))
        }

        val rulesString = combinedRules.toString()
        val totalValidRules = rulesString.lines().count { line ->
            val trimmed = line.trim()
            trimmed.isNotEmpty() && !trimmed.startsWith("!") && !trimmed.startsWith("[")
        }

        val tmpFile = File(appContext.filesDir, "$DYNAMIC_RULES_FILE.tmp")
        val targetFile = File(appContext.filesDir, DYNAMIC_RULES_FILE)

        try {
            tmpFile.writeText(rulesString, Charsets.UTF_8)
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
        } catch (e: Exception) {
            tmpFile.delete()
            return@withContext Result.failure(e)
        }

        // Hapus seluruh file cache adblock_rules*.dat lama
        appContext.filesDir.listFiles { _, name ->
            name.startsWith("adblock_rules") && name.endsWith(".dat")
        }?.forEach { it.delete() }

        // Inisialisasi ulang Rust Engine secara thread-safe tanpa memblokir thread UI/WebView
        initEngine(appContext, forceRebuild = true)

            UserPreferencesRepository.saveLastAdblockUpdateTimestampSync(appContext, System.currentTimeMillis())
            Result.success(totalValidRules)
        }
    }

    fun isEngineReady(): Boolean = enginePtr != 0L

    /**
     * Memeriksa apakah request jaringan harus diblokir oleh filter Brave adblock.
     * Bersifat non-blocking: bila engine masih dalam proses inisialisasi awal,
     * langsung mengembalikan false agar thread UI maupun WebView tidak macet.
     */
    fun shouldBlockRequest(
        url: String,
        sourceUrl: String,
        requestType: String = "other",
        method: String = "GET",
    ): Boolean {
        if (url.isBlank() || enginePtr == 0L) return false
        // Jangan blokir endpoint verifikasi bot / CAPTCHA (Cloudflare / DDoS-Guard)
        if (isChallengeUrl(url) || isChallengeUrl(sourceUrl)) return false
        val safeSource = if (sourceUrl.isBlank()) url else sourceUrl
        val safeType = requestType.ifBlank { "other" }
        val safeMethod = method.ifBlank { "GET" }
        val cacheKey = if (url.length <= 256) "$safeType|$safeMethod|$safeSource|$url" else null
        if (cacheKey != null) {
            blockDecisionCache[cacheKey]?.let { return it }
        }
        val readLock = rwLock.readLock()
        readLock.lock()
        val blocked = try {
            val ptr = enginePtr
            if (ptr == 0L) false
            else try {
                BraveAdblockBridge.shouldBlock(
                    enginePtr = ptr,
                    url = url,
                    sourceUrl = safeSource,
                    requestType = safeType,
                    method = safeMethod,
                )
            } catch (_: Throwable) {
                false
            }
        } finally {
            readLock.unlock()
        }
        if (cacheKey != null) {
            blockDecisionCache[cacheKey] = blocked
        }
        return blocked
    }

    suspend fun awaitAndGetCosmeticResources(url: String): CosmeticResources? {
        if (url.isBlank() || isChallengeUrl(url)) return null
        if (enginePtr == 0L && !readySignal.isCompleted) {
            withTimeoutOrNull(5000L) {
                readySignal.await()
            }
        }
        return getCosmeticResources(url)
    }

    /**
     * Mengambil sumber daya kosmetik (CSS selectors yang harus disembunyikan dan scriptlet defuser)
     * untuk halaman target.
     */
    private fun buildCosmeticCacheKey(url: String): String {
        return try {
            val uri = java.net.URI(url.trim())
            val host = uri.host?.lowercase()?.removePrefix("www.").orEmpty()
            if (host.isBlank()) return ""
            val path = uri.rawPath?.takeIf { it.isNotBlank() } ?: "/"
            "$host$path"
        } catch (_: Exception) {
            extractHostLower(url)
        }
    }

    fun getCosmeticResources(url: String): CosmeticResources? {
        if (url.isBlank() || isChallengeUrl(url) || enginePtr == 0L) return null
        val cacheKey = buildCosmeticCacheKey(url)
        if (cacheKey.isNotBlank()) {
            cosmeticCache[cacheKey]?.let { return it }
        }
        val readLock = rwLock.readLock()
        readLock.lock()
        val jsonStr = try {
            val ptr = enginePtr
            if (ptr == 0L) null
            else try {
                BraveAdblockBridge.getCosmeticResources(ptr, url)
            } catch (_: Throwable) {
                null
            }
        } finally {
            readLock.unlock()
        } ?: return null

        return try {
            val json = JSONObject(jsonStr)
            val selectorsArray = json.optJSONArray("hide_selectors")
            val selectorsList = mutableListOf<String>()
            if (selectorsArray != null) {
                for (i in 0 until selectorsArray.length()) {
                    selectorsList.add(selectorsArray.getString(i))
                }
            }
            val parsed = CosmeticResources(
                hideSelectors = selectorsList,
                injectedScript = json.optString("injected_script", ""),
                genericHide = json.optBoolean("generichide", false),
            )
            if (cacheKey.isNotBlank()) {
                cosmeticCache[cacheKey] = parsed
            }
            parsed
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Menghasilkan script JavaScript lengkap (CSS injection + anti-adblock defusers)
     * untuk disuntikkan sebelum DOM selesai dimuat (addDocumentStartJavaScript).
     */
    fun generateCosmeticScript(cosmetic: CosmeticResources?): String = Companion.generateCosmeticScript(cosmetic)
}
