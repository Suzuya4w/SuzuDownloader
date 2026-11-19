package com.suzu.downloader.ui.util

import com.suzu.downloader.data.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class LocaleHelperTest {

    @Test
    fun appLanguage_fromCode_resolvesCorrectly() {
        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromCode("id"))
        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromCode("in"))
        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromCode("ID"))
        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromCode("IN"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("en"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("EN"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromCode("unknown"))
    }

    @Test
    fun localeHelper_getLocale_returnsExpectedLocales() {
        val enLocale = LocaleHelper.getLocale(AppLanguage.ENGLISH)
        assertEquals("en", enLocale.language)

        val idLocale = LocaleHelper.getLocale(AppLanguage.INDONESIAN)
        // Indonesian locale tag should resolve to "id" or "in"
        val lang = idLocale.language
        assert(lang == "id" || lang == "in") { "Expected 'id' or 'in', but got '$lang'" }
    }
}
