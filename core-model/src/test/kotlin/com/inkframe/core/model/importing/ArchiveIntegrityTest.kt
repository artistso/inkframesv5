package com.inkframe.core.model.importing

import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.Layer
import com.inkframe.core.model.Project
import com.inkframe.core.model.ProjectCodec
import com.inkframe.core.model.Scene
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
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
        val png = pngBytes()
        val entries = mapOf("document.json" to validDocument(surfaceId = 1), "cels/1.png" to png)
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
    fun zipTruncatedBetweenLocalEntriesIsQuarantined() {
        val complete = zipInOrder(
            listOf(
                "document.json" to validDocument(surfaceId = 1),
                "cels/1.png" to pngBytes(),
            ),
        )
        val secondHeader = indexOfLocalHeader(complete, occurrence = 1)
        assertTrue(secondHeader > 0)
        val cut = complete.copyOf(secondHeader)
        val decision = ArchiveIntegrity.inspect(cut)
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertEquals(
            "Truncated or damaged archive",
            (decision as ArchiveIntegrity.Decision.Quarantine).reason,
        )
    }

    @Test
    fun zipMissingReferencedCelIsQuarantined() {
        val archive = ArchiveIntegrity.sealZip(mapOf("document.json" to validDocument(surfaceId = 7)))
        val decision = ArchiveIntegrity.inspect(archive)
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertEquals(
            "Archive is missing cel cels/7.png",
            (decision as ArchiveIntegrity.Decision.Quarantine).reason,
        )
    }

    @Test
    fun oversizedDecompressedZipIsQuarantined() {
        val bomb = ByteArray(ArchiveIntegrity.MAX_DECOMPRESSED_ENTRY_BYTES + 1)
        val archive = ArchiveIntegrity.zipBytes(
            mapOf(
                "document.json" to validDocument(),
                "bomb.bin" to bomb,
            ),
        )
        assertTrue(archive.size < ArchiveSniffer.MAX_BYTES)
        val decision = ArchiveIntegrity.inspect(archive)
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertEquals(
            "Archive entry exceeds decompressed size limit",
            (decision as ArchiveIntegrity.Decision.Quarantine).reason,
        )
    }

    @Test
    fun emptyScenesAreQuarantined() {
        val document = """
            {"format":"inkframe-project","version":2,"id":"p","name":"Canvas",
             "canvas":{"width":4,"height":4,"fps":12},"scenes":[]}
        """.trimIndent().toByteArray()
        val archive = ArchiveIntegrity.sealZip(mapOf("document.json" to document))
        val decision = ArchiveIntegrity.inspect(archive)
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertEquals("Project has no scenes", (decision as ArchiveIntegrity.Decision.Quarantine).reason)
    }

    @Test
    fun oversizedArchiveIsQuarantined() {
        val decision = ArchiveIntegrity.inspect(ByteArray(ArchiveSniffer.MAX_BYTES + 1))
        assertTrue(decision is ArchiveIntegrity.Decision.Quarantine)
        assertTrue((decision as ArchiveIntegrity.Decision.Quarantine).reason.contains("exceeds"))
    }

    private fun validDocument(surfaceId: Long? = null): ByteArray {
        val layer = if (surfaceId == null) {
            Layer(id = "layer", name = "Layer")
        } else {
            Layer(id = "layer", name = "Layer", cels = mapOf(0 to Cel(id = "cel", surfaceId = surfaceId)))
        }
        val scene = Scene(id = "scene", name = "Scene", frameCount = 1, layers = listOf(layer))
        val project = Project(
            id = "project",
            name = "Canvas",
            canvas = CanvasSpec(4, 4, 12),
            scenes = listOf(scene),
            activeSceneId = scene.id,
        )
        return ProjectCodec.toJsonString(project, pretty = false).toByteArray()
    }

    private fun pngBytes(): ByteArray =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)

    private fun zipInOrder(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun indexOfLocalHeader(bytes: ByteArray, occurrence: Int): Int {
        var seen = 0
        var index = 0
        while (index + 3 < bytes.size) {
            if (bytes[index] == 0x50.toByte() && bytes[index + 1] == 0x4b.toByte() &&
                bytes[index + 2] == 0x03.toByte() && bytes[index + 3] == 0x04.toByte()
            ) {
                if (seen == occurrence) return index
                seen++
            }
            index++
        }
        return -1
    }
}
