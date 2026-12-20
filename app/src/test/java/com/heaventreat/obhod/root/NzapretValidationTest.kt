package com.heaventreat.obhod.root

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NzapretValidationTest {
    private val pinnedDigest =
        "32ee2305a96878769ffaf210d9671bf158f5c3f21ad68b14fe92b068c5aa3679"

    @Test
    fun acceptsOnlyPinnedReleaseDigest() {
        assertEquals(pinnedDigest, NzapretManager.pinnedDigest("sha256:$pinnedDigest"))
        assertEquals(pinnedDigest, NzapretManager.pinnedDigest("sha256:${pinnedDigest.uppercase()}"))
        assertNull(NzapretManager.pinnedDigest(pinnedDigest))
        assertNull(NzapretManager.pinnedDigest("sha256:" + "0".repeat(64)))
        assertNull(NzapretManager.pinnedDigest("sha256:xyz"))
        assertNull(NzapretManager.pinnedDigest(null))
    }

    @Test
    fun allowsOnlyExpectedDownloadHosts() {
        assertTrue(NzapretManager.isAllowedHost("api.github.com"))
        assertTrue(NzapretManager.isAllowedHost("github.com"))
        assertTrue(NzapretManager.isAllowedHost("objects.githubusercontent.com"))
        assertFalse(NzapretManager.isAllowedHost("api.github.com.evil.example"))
        assertFalse(NzapretManager.isAllowedHost("evilgithubusercontent.com"))
        assertFalse(NzapretManager.isAllowedHost("example.com"))
    }

    @Test
    fun acceptsOnlyPinnedAssetUrl() {
        val valid = "https://github.com/nikitos4683/nzapret/releases/download/" +
            "v4.0.0/nzapret-v4.0.0.zip"
        assertTrue(NzapretManager.isAllowedAssetUrl(valid))
        assertFalse(NzapretManager.isAllowedAssetUrl(valid.replace("v4.0.0", "v4.0.1")))
        assertFalse(NzapretManager.isAllowedAssetUrl("http://${valid.removePrefix("https://")}"))
        assertFalse(NzapretManager.isAllowedAssetUrl(valid.replace("github.com", "github.com.evil.example")))
        assertFalse(NzapretManager.isAllowedAssetUrl(valid.replace("nikitos4683", "attacker")))
        assertFalse(NzapretManager.isAllowedAssetUrl("$valid/extra"))
    }

    @Test
    fun validatesModuleArchive() {
        val valid = archive(
            "module.prop" to "id=nzapret\n".toByteArray(),
            "service.sh" to "#!/system/bin/sh\n".toByteArray(),
            "system/bin/nzapret" to elfHeader(183)
        )
        NzapretManager.validateModuleArchive(valid, listOf("arm64-v8a"))

        assertArchiveFailure(
            "id=other\n".toByteArray()
        )
        assertArchiveFailure(
            "id=nzapret\n".toByteArray(),
            service = null
        )
        assertArchiveFailure(
            "id=nzapret\n".toByteArray(),
            elf = "not-elf".toByteArray()
        )
        assertArchiveFailure(
            "id=nzapret\n".toByteArray(),
            elf = elfHeader(62)
        )
    }

    private fun assertArchiveFailure(
        moduleProp: ByteArray,
        service: ByteArray? = "#!/system/bin/sh\n".toByteArray(),
        elf: ByteArray = elfHeader(183)
    ) {
        val entries = mutableMapOf(
            "module.prop" to moduleProp,
            "system/bin/nzapret" to elf
        )
        if (service != null) entries["service.sh"] = service
        val zip = archive(*entries.map { it.key to it.value }.toTypedArray())
        val failed = try {
            NzapretManager.validateModuleArchive(zip, listOf("arm64-v8a"))
            false
        } catch (_: Throwable) {
            true
        }
        assertTrue("Expected archive validation failure", failed)
    }

    private fun archive(vararg entries: Pair<String, ByteArray>): File {
        val file = File.createTempFile("nzapret-test", ".zip")
        file.deleteOnExit()
        ZipOutputStream(FileOutputStream(file)).use { output ->
            entries.forEach { (name, data) ->
                output.putNextEntry(ZipEntry(name))
                output.write(data)
                output.closeEntry()
            }
        }
        return file
    }

    private fun elfHeader(machine: Int): ByteArray {
        val header = ByteArray(20)
        header[0] = 0x7f
        header[1] = 'E'.code.toByte()
        header[2] = 'L'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[18] = (machine and 0xff).toByte()
        header[19] = ((machine shr 8) and 0xff).toByte()
        return header
    }
}
