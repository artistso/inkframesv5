package com.inkframe.core.model.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveIntegrityTest {
    private val goodJson = ArchiveIntegrity.sealJson(
        """{"v":3,"projects":[{"name":"Canvas","w":4,"h":4,"frames":[{"active":0,"layers":[]}]}]}""",
    )

    @Test
    fun goodJsonArchiveIsAccepted() {
        val decision = ArchiveIntegrity.inspect(goodJson.toByteArray())
        assertTrue(decision is ArchiveIntegrity.Decision.Accept)
        assertEquals(ArchiveSniffer.Kind.WEB_JSON, (decision as ArchiveIntegrity.Decision.Accept).kind)
    }

    @Test
    fun truncatedJsonIsQuarantined() {
        val truncated = goodJson.take(24).toByteArray()
        val decision = ArchiveIntegrity.inspect(truncated)
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertTrue((decision as ArchiveIntegrity.Decision.Quarantine).reason.contains("Malformed JSON"))
    }

    @Test
    fun badChecksumIsQuarantinedWithoutThrowing() {
        val tampered = goodJson.replaceRange(
            goodJson.indexOf("\"inkframeSha256\":\"") + "\"inkframeSha256\":\"".length,
            goodJson.indexOf("\"inkframeSha256\":\"") + "\"inkframeSha256\":\"".length + 64,
            "a".repeat(64),
        )
        val decision = ArchiveIntegrity.inspect(tampered.toByteArray())
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertEquals("Checksum does not match", (decision as ArchiveIntegrity.Decision.Quarantine).reason)
    }

    @Test
    fun malformedJsonIsQuarantined() {
        val decision = ArchiveIntegrity.inspect("{not json".toByteArray())
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertTrue((decision as ArchiveIntegrity.Decision.Quarantine).reason.startsWith("Malformed JSON"))
    }

    @Test
    fun goodZipIsAcceptedAndADamagedZipIsQuarantined() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        val document = """{"format":"inkframe-project","version":2,"scenes":[]}""".toByteArray()
        val entries = mapOf("document.json" to document, "cels/1.png" to png)
        val good = ArchiveIntegrity.sealZip(entries)
        val accepted = ArchiveIntegrity.inspect(good)
        assertTrue(accepted is ArchiveIntegrity.Decision.Accept)

        val truncated = ArchiveIntegrity.inspect(good.copyOf(good.size / 2))
        assertTrue(truncated is ArchiveIntegrity.Decision.Quarantine)
        assertEquals(
            "Truncated or damaged archive",
            (truncated as ArchiveIntegrity.Decision.Quarantine).reason,
        )

        val badChecksum = ArchiveIntegrity.zipBytes(
            entries + (
                ArchiveIntegrity.ZIP_CHECKSUM_ENTRY to
                    ("${"ab".repeat(32)}  document.json\n${"cd".repeat(32)}  cels/1.png").toByteArray()
                ),
        )
        val mismatch = ArchiveIntegrity.inspect(badChecksum)
        assertTrue(mismatch is ArchiveIntegrity.Decision.Quarantine)
        assertEquals("Checksum does not match", (mismatch as ArchiveIntegrity.Decision.Quarantine).reason)
    }

    @Test
    fun oversizedArchiveIsQuarantined() {
        val decision = ArchiveIntegrity.inspect(ByteArray(ArchiveSniffer.MAX_BYTES + 1))
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertTrue((decision as ArchiveIntegrity.Decision.Quarantine).reason.contains("exceeds"))
    }
}
