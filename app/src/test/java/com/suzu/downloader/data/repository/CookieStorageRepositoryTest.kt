package com.suzu.downloader.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieStorageRepositoryTest {

    @Test
    fun parseNetscapeCookies_validFile_extractsCookiesProperly() {
        val sampleNetscape = """
            # Netscape HTTP Cookie File
            # This is a generated file! Do not edit.
            .instagram.com	TRUE	/	TRUE	1795329812	sessionid	123456%3Atest_token
            .instagram.com	TRUE	/	TRUE	1795329812	ds_user_id	987654321
            #HttpOnly_.instagram.com	TRUE	/	TRUE	1795329812	csrftoken	csrf_token_abc
            .youtube.com	TRUE	/	TRUE	1795329812	SID	yt_sid_value
        """.trimIndent()

        val parsed = CookieStorageRepository.parseNetscapeCookies(sampleNetscape, filterDomain = "instagram.com")

        assertTrue(parsed.contains("sessionid=123456%3Atest_token"))
        assertTrue(parsed.contains("ds_user_id=987654321"))
        assertTrue(parsed.contains("csrftoken=csrf_token_abc"))
        assertFalse("Domain youtube.com harus difilter keluar", parsed.contains("yt_sid_value"))
    }

    @Test
    fun parseNetscapeCookies_emptyOrCommentOnly_returnsEmptyString() {
        val commentOnly = """
            # Netscape HTTP Cookie File
            # Only comments here
        """.trimIndent()

        val parsed = CookieStorageRepository.parseNetscapeCookies(commentOnly)
        assertEquals("", parsed)
    }

    @Test
    fun extractCookieValue_findsValuesByKeys() {
        val cookieHeader = "rur=prn; sessionid=my_secret_session_123; ds_user_id=554433; csrftoken=token99"

        assertEquals("my_secret_session_123", CookieStorageRepository.extractCookieValue(cookieHeader, "sessionid"))
        assertEquals("554433", CookieStorageRepository.extractCookieValue(cookieHeader, "ds_user_id"))
        assertEquals("token99", CookieStorageRepository.extractCookieValue(cookieHeader, "csrftoken"))
        assertEquals("prn", CookieStorageRepository.extractCookieValue(cookieHeader, "rur"))
        assertNull(CookieStorageRepository.extractCookieValue(cookieHeader, "nonexistent"))
    }

    @Test
    fun parseNetscapeCookies_multiDomainCommaSeparated_extractsYouTubeAndGoogleCookies() {
        val sampleNetscape = """
            .instagram.com	TRUE	/	TRUE	1795329812	sessionid	ig_tok
            .youtube.com	TRUE	/	TRUE	1795329812	SAPISID	yt_sapisid
            .google.com	TRUE	/	TRUE	1795329812	SID	google_sid
            .reddit.com	TRUE	/	TRUE	1795329812	reddit_session	rd_sess
        """.trimIndent()

        val ytCookies = CookieStorageRepository.parseNetscapeCookies(sampleNetscape, filterDomain = "youtube.com,google.com")
        assertTrue(ytCookies.contains("SAPISID=yt_sapisid"))
        assertTrue(ytCookies.contains("SID=google_sid"))
        assertFalse(ytCookies.contains("ig_tok"))
        assertFalse(ytCookies.contains("rd_sess"))

        val redditCookies = CookieStorageRepository.parseNetscapeCookies(sampleNetscape, filterDomain = "reddit.com")
        assertTrue(redditCookies.contains("reddit_session=rd_sess"))
        assertFalse(redditCookies.contains("yt_sapisid"))
    }

    @Test
    fun supportedPlatforms_validateImportedAndWebSessionsForAll7Platforms() {
        assertEquals(7, CookieStorageRepository.SUPPORTED_PLATFORMS.size)

        val multiNetscape = """
            .x.com	TRUE	/	TRUE	1795329812	auth_token	x_auth_123
            .twitter.com	TRUE	/	TRUE	1795329812	ct0	x_ct0_456
            .facebook.com	TRUE	/	TRUE	1795329812	c_user	100001
            .facebook.com	TRUE	/	TRUE	1795329812	xs	fb_xs_789
            .tiktok.com	TRUE	/	TRUE	1795329812	sessionid	tt_sess_abc
            .threads.net	TRUE	/	TRUE	1795329812	sessionid	th_sess_def
            .threads.net	TRUE	/	TRUE	1795329812	ds_user_id	998877
        """.trimIndent()

        val xParsed = CookieStorageRepository.parseNetscapeCookies(
            multiNetscape,
            CookieStorageRepository.getNetscapeDomainFilter(CookieStorageRepository.PLATFORM_X),
        )
        assertTrue(CookieStorageRepository.isValidImportedSession(CookieStorageRepository.PLATFORM_X, xParsed))
        assertTrue(CookieStorageRepository.isAuthenticatedWebSession(CookieStorageRepository.PLATFORM_X, xParsed))

        val fbParsed = CookieStorageRepository.parseNetscapeCookies(
            multiNetscape,
            CookieStorageRepository.getNetscapeDomainFilter(CookieStorageRepository.PLATFORM_FACEBOOK),
        )
        assertTrue(CookieStorageRepository.isValidImportedSession(CookieStorageRepository.PLATFORM_FACEBOOK, fbParsed))
        assertTrue(CookieStorageRepository.isAuthenticatedWebSession(CookieStorageRepository.PLATFORM_FACEBOOK, fbParsed))
        assertFalse(CookieStorageRepository.isValidImportedSession(CookieStorageRepository.PLATFORM_FACEBOOK, "c_user=100001"))

        val ttParsed = CookieStorageRepository.parseNetscapeCookies(
            multiNetscape,
            CookieStorageRepository.getNetscapeDomainFilter(CookieStorageRepository.PLATFORM_TIKTOK),
        )
        assertTrue(CookieStorageRepository.isValidImportedSession(CookieStorageRepository.PLATFORM_TIKTOK, ttParsed))
        assertTrue(CookieStorageRepository.isAuthenticatedWebSession(CookieStorageRepository.PLATFORM_TIKTOK, ttParsed))

        val thParsed = CookieStorageRepository.parseNetscapeCookies(
            multiNetscape,
            CookieStorageRepository.getNetscapeDomainFilter(CookieStorageRepository.PLATFORM_THREADS),
        )
        assertTrue(CookieStorageRepository.isValidImportedSession(CookieStorageRepository.PLATFORM_THREADS, thParsed))
        assertTrue(
            CookieStorageRepository.isAuthenticatedWebSession(
                CookieStorageRepository.PLATFORM_THREADS,
                thParsed,
                "https://www.threads.net/",
            )
        )
        assertFalse(
            CookieStorageRepository.isAuthenticatedWebSession(
                CookieStorageRepository.PLATFORM_THREADS,
                thParsed,
                "https://www.instagram.com/",
            )
        )
    }
}
