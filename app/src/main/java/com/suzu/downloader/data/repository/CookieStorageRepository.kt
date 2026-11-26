package com.suzu.downloader.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.suzu.downloader.data.security.SecureCryptoHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Penyimpanan dan pengelola session cookies lokal per platform (Instagram, dll.).
 * Mendukung pembacaan sinkron untuk scraper thread serta parsing file format Netscape (cookies.txt).
 * Cookie disimpan terenkripsi menggunakan AES-256-GCM (AndroidKeyStore) dengan auto-migrasi plaintext lama.
 */
class CookieStorageRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _instagramCookieFlow = MutableStateFlow(getCookie(PLATFORM_INSTAGRAM))
    val instagramCookieFlow: StateFlow<String?> = _instagramCookieFlow.asStateFlow()

    private val _youtubeCookieFlow = MutableStateFlow(getCookie(PLATFORM_YOUTUBE))
    val youtubeCookieFlow: StateFlow<String?> = _youtubeCookieFlow.asStateFlow()

    private val _redditCookieFlow = MutableStateFlow(getCookie(PLATFORM_REDDIT))
    val redditCookieFlow: StateFlow<String?> = _redditCookieFlow.asStateFlow()

    private val _platformLoginStatesFlow = MutableStateFlow(buildLoginStatesMap())
    val platformLoginStatesFlow: StateFlow<Map<String, Boolean>> = _platformLoginStatesFlow.asStateFlow()

    private fun buildLoginStatesMap(): Map<String, Boolean> {
        return SUPPORTED_PLATFORMS.associate { it.id to hasCookie(it.id) }
    }

    fun getCookie(platform: String): String? {
        val key = getKey(platform)
        val raw = prefs.getString(key, null) ?: return null
        if (raw.isBlank()) return null

        val result = SecureCryptoHelper.decrypt(raw)
        if (result.needsMigration && result.plaintext.isNotBlank()) {
            val encrypted = SecureCryptoHelper.encrypt(result.plaintext)
            if (encrypted != raw) {
                prefs.edit().putString(key, encrypted).apply()
            }
        }
        return result.plaintext.takeIf { it.isNotBlank() }
    }

    fun saveCookie(platform: String, cookieHeader: String) {
        val clean = cookieHeader.trim()
        val stored = if (clean.isEmpty()) "" else SecureCryptoHelper.encrypt(clean)
        prefs.edit().putString(getKey(platform), stored).apply()
        updatePlatformFlow(platform, clean.takeIf { it.isNotBlank() })
    }

    fun clearCookie(platform: String) {
        prefs.edit().remove(getKey(platform)).apply()
        updatePlatformFlow(platform, null)
    }

    private fun updatePlatformFlow(platform: String, value: String?) {
        when {
            platform.equals(PLATFORM_INSTAGRAM, ignoreCase = true) -> _instagramCookieFlow.value = value
            platform.equals(PLATFORM_YOUTUBE, ignoreCase = true) -> _youtubeCookieFlow.value = value
            platform.equals(PLATFORM_REDDIT, ignoreCase = true) -> _redditCookieFlow.value = value
        }
        val canonicalId = findPlatformSpec(platform)?.id ?: platform
        _platformLoginStatesFlow.value = _platformLoginStatesFlow.value.toMutableMap().apply {
            this[canonicalId] = !value.isNullOrBlank()
        }
    }

    fun hasCookie(platform: String): Boolean {
        return !getCookie(platform).isNullOrBlank()
    }

    private fun getKey(platform: String): String = "cookie_${platform.lowercase().trim()}"

    data class CookiePlatformSpec(
        val id: String,
        val loginUrl: String,
        val netscapeDomainFilter: String,
        val primaryCookieDomains: List<String>,
    )

    companion object {
        const val PREFS_NAME = "suzu_auth_cookies"
        const val PLATFORM_INSTAGRAM = "Instagram"
        const val PLATFORM_YOUTUBE = "YouTube"
        const val PLATFORM_REDDIT = "Reddit"
        const val PLATFORM_X = "X"
        const val PLATFORM_FACEBOOK = "Facebook"
        const val PLATFORM_TIKTOK = "TikTok"
        const val PLATFORM_THREADS = "Threads"

        val SUPPORTED_PLATFORMS: List<CookiePlatformSpec> = listOf(
            CookiePlatformSpec(
                id = PLATFORM_INSTAGRAM,
                loginUrl = "https://www.instagram.com/",
                netscapeDomainFilter = "instagram.com",
                primaryCookieDomains = listOf("https://www.instagram.com/"),
            ),
            CookiePlatformSpec(
                id = PLATFORM_YOUTUBE,
                loginUrl = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F",
                netscapeDomainFilter = "youtube.com,google.com",
                primaryCookieDomains = listOf("https://www.youtube.com/"),
            ),
            CookiePlatformSpec(
                id = PLATFORM_REDDIT,
                loginUrl = "https://www.reddit.com/login/",
                netscapeDomainFilter = "reddit.com",
                primaryCookieDomains = listOf("https://www.reddit.com/"),
            ),
            CookiePlatformSpec(
                id = PLATFORM_X,
                loginUrl = "https://x.com/i/flow/login",
                netscapeDomainFilter = "x.com,twitter.com",
                primaryCookieDomains = listOf("https://x.com/", "https://twitter.com/"),
            ),
            CookiePlatformSpec(
                id = PLATFORM_FACEBOOK,
                loginUrl = "https://www.facebook.com/login/",
                netscapeDomainFilter = "facebook.com",
                primaryCookieDomains = listOf("https://www.facebook.com/"),
            ),
            CookiePlatformSpec(
                id = PLATFORM_TIKTOK,
                loginUrl = "https://www.tiktok.com/login",
                netscapeDomainFilter = "tiktok.com",
                primaryCookieDomains = listOf("https://www.tiktok.com/"),
            ),
            CookiePlatformSpec(
                id = PLATFORM_THREADS,
                loginUrl = "https://www.threads.net/login",
                netscapeDomainFilter = "threads.net,threads.com,instagram.com",
                primaryCookieDomains = listOf("https://www.threads.net/", "https://www.threads.com/"),
            ),
        )

        fun findPlatformSpec(platform: String): CookiePlatformSpec? {
            return SUPPORTED_PLATFORMS.firstOrNull { it.id.equals(platform.trim(), ignoreCase = true) }
        }

        fun getNetscapeDomainFilter(platform: String): String? {
            return findPlatformSpec(platform)?.netscapeDomainFilter
        }

        fun isValidImportedSession(platform: String, cookieHeader: String): Boolean {
            if (cookieHeader.isBlank()) return false
            return when {
                platform.equals(PLATFORM_INSTAGRAM, ignoreCase = true) ->
                    cookieHeader.contains("sessionid=") || cookieHeader.contains("ds_user_id=")
                platform.equals(PLATFORM_YOUTUBE, ignoreCase = true) ->
                    cookieHeader.contains("SAPISID=") ||
                        cookieHeader.contains("__Secure-3PAPISID=") ||
                        cookieHeader.contains("SID=") ||
                        cookieHeader.contains("LOGIN_INFO=")
                platform.equals(PLATFORM_REDDIT, ignoreCase = true) ->
                    cookieHeader.contains("reddit_session=") || cookieHeader.contains("token_v2=")
                platform.equals(PLATFORM_X, ignoreCase = true) ->
                    cookieHeader.contains("auth_token=")
                platform.equals(PLATFORM_FACEBOOK, ignoreCase = true) ->
                    cookieHeader.contains("c_user=") && cookieHeader.contains("xs=")
                platform.equals(PLATFORM_TIKTOK, ignoreCase = true) ->
                    cookieHeader.contains("sessionid=") ||
                        cookieHeader.contains("sid_tt=") ||
                        cookieHeader.contains("sessionid_ss=")
                platform.equals(PLATFORM_THREADS, ignoreCase = true) ->
                    cookieHeader.contains("sessionid=") || cookieHeader.contains("ds_user_id=")
                else -> true
            }
        }

        fun isAuthenticatedWebSession(platform: String, cookieHeader: String, currentUrl: String = ""): Boolean {
            if (cookieHeader.isBlank()) return false
            return when {
                platform.equals(PLATFORM_INSTAGRAM, ignoreCase = true) ->
                    cookieHeader.contains("sessionid=") &&
                        (cookieHeader.contains("ds_user_id=") || cookieHeader.contains("csrftoken="))
                platform.equals(PLATFORM_YOUTUBE, ignoreCase = true) -> {
                    val hasAuth = cookieHeader.contains("SAPISID=") ||
                        cookieHeader.contains("__Secure-3PAPISID=") ||
                        (cookieHeader.contains("SID=") && cookieHeader.contains("SSID="))
                    hasAuth && currentUrl.contains("youtube.com", ignoreCase = true)
                }
                platform.equals(PLATFORM_REDDIT, ignoreCase = true) ->
                    cookieHeader.contains("reddit_session=") || cookieHeader.contains("token_v2=")
                platform.equals(PLATFORM_X, ignoreCase = true) ->
                    cookieHeader.contains("auth_token=") && cookieHeader.contains("ct0=")
                platform.equals(PLATFORM_FACEBOOK, ignoreCase = true) ->
                    cookieHeader.contains("c_user=") && cookieHeader.contains("xs=")
                platform.equals(PLATFORM_TIKTOK, ignoreCase = true) ->
                    cookieHeader.contains("sessionid=") ||
                        cookieHeader.contains("sid_tt=") ||
                        cookieHeader.contains("sessionid_ss=")
                platform.equals(PLATFORM_THREADS, ignoreCase = true) -> {
                    val hasAuth = cookieHeader.contains("sessionid=") &&
                        (cookieHeader.contains("ds_user_id=") || cookieHeader.contains("csrftoken="))
                    val onThreadsHost = currentUrl.contains("threads.net", ignoreCase = true) ||
                        currentUrl.contains("threads.com", ignoreCase = true)
                    hasAuth && onThreadsHost
                }
                else -> false
            }
        }

        @Volatile
        private var INSTANCE: CookieStorageRepository? = null

        fun getInstance(context: Context): CookieStorageRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: CookieStorageRepository(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun getSavedCookie(platform: String): String? {
            return INSTANCE?.getCookie(platform)
        }

        /**
         * Parsing file cookies.txt format Netscape/Mozilla standar.
         * Mendukung baris komentar (#), #HttpOnly_, dan format tab-separated.
         */
        fun parseNetscapeCookies(fileContent: String, filterDomain: String? = null): String {
            val cookies = mutableMapOf<String, String>()
            val lines = fileContent.lineSequence()

            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue

                // Komentar atau prefix HttpOnly
                val cleanLine = if (line.startsWith("#HttpOnly_")) {
                    line.removePrefix("#HttpOnly_")
                } else if (line.startsWith("#")) {
                    continue
                } else {
                    line
                }

                // Format Netscape memiliki 7 kolom: domain, includeSub, path, secure, expiry, name, value
                val parts = cleanLine.split(Regex("\\t+")).map { it.trim() }
                if (parts.size >= 7) {
                    val domain = parts[0].lowercase()
                    val name = parts[5]
                    val value = parts[6]

                    val domainFilters = filterDomain
                        ?.split(",")
                        ?.map { it.trim().lowercase() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()

                    val domainMatches = domainFilters.isEmpty() || domainFilters.any { target ->
                        domain == target || domain.endsWith(".$target") || domain.contains(target)
                    }

                    if (domainMatches && name.isNotBlank() && value.isNotBlank()) {
                        cookies[name] = value
                    }
                }
            }

            return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        /**
         * Mengambil nilai parameter tertentu dari raw cookie string header.
         */
        fun extractCookieValue(cookieHeader: String?, key: String): String? {
            if (cookieHeader.isNullOrBlank()) return null
            val pattern = Regex("(?:^|;\\s*)${Regex.escape(key)}=([^;]*)")
            val match = pattern.find(cookieHeader)
            return match?.groupValues?.getOrNull(1)?.trim()
        }
    }
}
