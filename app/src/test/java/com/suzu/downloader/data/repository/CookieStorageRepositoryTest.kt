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
}
