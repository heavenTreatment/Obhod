package com.heaventreat.obhod.update.install

import android.app.PendingIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateInstallFlowTest {
    @Test
    fun acceptsOnlyPositiveBoundedDownloadSizes() {
        assertTrue(UpdateInstallFlow.isAcceptableDownloadedSize(1))
        assertTrue(UpdateInstallFlow.isAcceptableDownloadedSize(512L * 1024 * 1024))
        assertFalse(UpdateInstallFlow.isAcceptableDownloadedSize(0))
        assertFalse(UpdateInstallFlow.isAcceptableDownloadedSize(-1))
        assertFalse(UpdateInstallFlow.isAcceptableDownloadedSize(512L * 1024 * 1024 + 1))
    }

    @Test
    fun validatesReleaseAndInstalledVersions() {
        UpdateInstallFlow.validateApkVersion("v2.4", "2.4", "2.3")
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.4", "2.5", "2.3") }
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.4", "2.3", "2.3") }
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.4", "2.3", "2.4") }
        assertFailure { UpdateInstallFlow.validateApkVersion("bad-tag", "2.4", "2.3") }
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.4", "bad", "2.3") }
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.4", "2.4", "bad") }
    }

    @Test
    fun validatesWildcardReleaseVersions() {
        UpdateInstallFlow.validateApkVersion("v2.3.x", "2.3.1", "2.3.0")
        UpdateInstallFlow.validateApkVersion("2.3.x", "2.3", "2.2.9")
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.3.x", "2.3.1", "2.3.1") }
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.3.x", "2.4.0", "2.3.0") }
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.3.2", "2.3.2", "2.3.x") }
        assertFailure { UpdateInstallFlow.validateApkVersion("v2.3.x", "2.3.x", "2.3.0") }
    }

    @Test
    fun requiresDownloadedCertificateToMatchInstalledHistory() {
        val current = listOf<Byte>(1, 2, 3)
        val older = listOf<Byte>(4, 5, 6)
        val foreign = listOf<Byte>(7, 8, 9)
        assertTrue(UpdateInstallFlow.certificatesMatch(setOf(current), setOf(current, older)))
        assertFalse(UpdateInstallFlow.certificatesMatch(setOf(current), setOf(older)))
        assertFalse(UpdateInstallFlow.certificatesMatch(setOf(current, foreign), setOf(current)))
        assertFalse(UpdateInstallFlow.certificatesMatch(emptySet(), setOf(current)))
        assertFalse(UpdateInstallFlow.certificatesMatch(null, setOf(current)))
        assertFalse(UpdateInstallFlow.certificatesMatch(setOf(current), null))
    }

    @Test
    fun usesImmutablePendingIntentForInstallerStatus() {
        val flags = UpdateInstallFlow.installStatusPendingIntentFlags()
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE, flags)
        assertEquals(0, flags and PendingIntent.FLAG_MUTABLE)
        assertTrue(flags and PendingIntent.FLAG_IMMUTABLE != 0)
    }

    private fun assertFailure(block: () -> Unit) {
        val failed = try {
            block()
            false
        } catch (_: Throwable) {
            true
        }
        assertTrue("Expected validation failure", failed)
    }
}
