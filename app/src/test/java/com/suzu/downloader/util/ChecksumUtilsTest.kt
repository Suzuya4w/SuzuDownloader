package com.suzu.downloader.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksumUtilsTest {

    @Test
    fun normalizeHash_removesPrefixesAndWhitespaces() {
        val rawSha256 = "SHA256: 7F83B165 7FF1FC53 B92DC181 48A1D65D FC2D4B1F A3D67728 4ADDD200 126D9069"
        val normalized = ChecksumUtils.normalizeHash(rawSha256)
        assertEquals("7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069", normalized)

        val rawMd5 = "MD5: e10adc3949ba59abbe56e057f20f883e"
        assertEquals("e10adc3949ba59abbe56e057f20f883e", ChecksumUtils.normalizeHash(rawMd5))

        val prefixedSha = "sha-256:abcd-ef01"
        assertEquals("abcdef01", ChecksumUtils.normalizeHash(prefixedSha))
    }

    @Test
    fun verify_detectsMatchCorrectly() {
        val mockChecksum = ChecksumResult(
            md5 = "e10adc3949ba59abbe56e057f20f883e",
            sha256 = "7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069",
        )

        assertEquals(
            ChecksumUtils.VerificationStatus.MATCH_SHA256,
            ChecksumUtils.verify("sha256: 7F83B1657FF1FC53B92DC18148A1D65DFC2D4B1FA3D677284ADDD200126D9069", mockChecksum)
        )

        assertEquals(
            ChecksumUtils.VerificationStatus.MATCH_MD5,
            ChecksumUtils.verify("E10ADC3949BA59ABBE56E057F20F883E", mockChecksum)
        )

        assertEquals(
            ChecksumUtils.VerificationStatus.MISMATCH,
            ChecksumUtils.verify("11111111111111111111111111111111", mockChecksum)
        )

        assertEquals(
            ChecksumUtils.VerificationStatus.EMPTY,
            ChecksumUtils.verify("", mockChecksum)
        )

        assertEquals(
            ChecksumUtils.VerificationStatus.EMPTY,
            ChecksumUtils.verify("123", mockChecksum)
        )
    }
}
