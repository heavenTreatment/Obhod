package com.heaventreat.obhod.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootSecurityTest {
    @Test
    fun shellQuoteEscapesSingleQuotesAndMetacharacters() {
        assertEquals("'plain'", RootShell.quote("plain"))
        assertEquals("'a'\\''b'", RootShell.quote("a'b"))
        assertEquals("'x; rm -rf /'", RootShell.quote("x; rm -rf /"))
        assertEquals("'line\nbreak'", RootShell.quote("line\nbreak"))
        assertEquals(RootShell.quote("a'b"), NzapretManager.quote("a'b"))
    }

    @Test
    fun ksudOnlyAcceptsKnownAbsolutePaths() {
        assertTrue(NzapretManager.isTrustedKsudPath("/data/adb/ksud"))
        assertTrue(NzapretManager.isTrustedKsudPath("/data/adb/ksu/bin/ksud"))
        assertTrue(NzapretManager.isTrustedKsudPath("/system/bin/ksud"))
        assertFalse(NzapretManager.isTrustedKsudPath("/data/local/tmp/ksud"))
        assertFalse(NzapretManager.isTrustedKsudPath("ksud"))
        assertFalse(NzapretManager.isTrustedKsudPath("/data/adb/ksud; id"))
        assertFalse(NzapretManager.isTrustedKsudPath("/data/adb/ksud'"))
        assertFalse(NzapretManager.isTrustedKsudPath("/data/adb/ksud\n"))
    }

    @Test
    fun trustedModuleInstallSummaryPinsVersionAndDigest() {
        val summary = NzapretManager.TRUSTED_RELEASE_SUMMARY
        assertTrue(summary.contains("nikitos4683/nzapret"))
        assertTrue(summary.contains("v4.0.0"))
        assertTrue(summary.contains("32ee2305a96878769ffaf210d9671bf158f5c3f21ad68b14fe92b068c5aa3679"))
    }
}
