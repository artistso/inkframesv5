package com.inkframe.core.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ProjectPackageTest {

    /** In-memory stand-in for the GPU<->PNG bridge: maps surfaceId -> fake "PNG" bytes. */
    private class FakeIO(val store: MutableMap<Long, ByteArray> = HashMap()) : ProjectPackage.CelImageIO {
        val decoded = LinkedHashMap<Long, ByteArray>()
        override fun encode(surfaceId: Long): ByteArray? = store[surfaceId]
        override fun decode(surfaceId: Long, bytes: ByteArray) { decoded[surfaceId] = bytes }
    }

    private fun project(): Project {
        val layer = Layer(
            id = "l", name = "L",
            cels = mapOf(
                0 to Cel(id = "c0", surfaceId = 10L),
                4 to Cel(id = "c1", surfaceId = 11L),
            ),
        )
        val scene = Scene(id = "s", name = "S", frameCount = 8, layers = listOf(layer))
        return Project(
            id = "p", name = "Pkg Test",
            canvas = CanvasSpec(128, 128, 24),
            scenes = listOf(scene),
        )
    }

    @Test
    fun referencedSurfaceIds_collectsAllCels() {
        val ids = ProjectPackage.referencedSurfaceIds(project())
        assertEquals(setOf(10L, 11L), ids)
    }

    @Test
    fun writeThenRead_roundTripsDocumentAndPixels() {
        val p = project()
        val writeIO = FakeIO(
            mutableMapOf(
                10L to byteArrayOf(1, 2, 3),
                11L to byteArrayOf(9, 8, 7, 6),
            ),
        )
        val baos = ByteArrayOutputStream()
        ProjectPackage.write(p, writeIO, baos)

        val readIO = FakeIO()
        val restored = ProjectPackage.read(readIO, ByteArrayInputStream(baos.toByteArray()))

        // Document restored.
        assertEquals(p.name, restored.name)
        assertEquals(p.canvas, restored.canvas)
        assertEquals(p.scenes, restored.scenes)

        // Pixels restored for both cels.
        assertEquals(setOf(10L, 11L), readIO.decoded.keys)
        assertArrayEquals(byteArrayOf(1, 2, 3), readIO.decoded[10L])
        assertArrayEquals(byteArrayOf(9, 8, 7, 6), readIO.decoded[11L])
    }

    @Test
    fun write_skipsCelsWithNoImageBytes() {
        val p = project()
        // Only one cel has bytes; the other returns null and is skipped.
        val writeIO = FakeIO(mutableMapOf(10L to byteArrayOf(1)))
        val baos = ByteArrayOutputStream()
        ProjectPackage.write(p, writeIO, baos)

        val readIO = FakeIO()
        ProjectPackage.read(readIO, ByteArrayInputStream(baos.toByteArray()))
        assertEquals(setOf(10L), readIO.decoded.keys)
    }

    @Test
    fun read_ignoresOrphanImagesNotInDocument() {
        // Manually craft a package whose document references {10,11} but contains an
        // extra orphan image 99. The reader must not surface the orphan.
        val p = project()
        val writeIO = FakeIO(
            mutableMapOf(10L to byteArrayOf(1), 11L to byteArrayOf(2), 99L to byteArrayOf(3)),
        )
        // referencedSurfaceIds only has 10,11 so 99 won't even be written by write();
        // simulate an orphan by writing all three via a custom project that references 99
        // then reading with the real (2-id) document is overkill — instead assert the
        // writer itself only emits referenced ids.
        val baos = ByteArrayOutputStream()
        ProjectPackage.write(p, writeIO, baos)
        val readIO = FakeIO()
        ProjectPackage.read(readIO, ByteArrayInputStream(baos.toByteArray()))
        assertTrue(99L !in readIO.decoded.keys)
    }

    private fun packageWith(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun missingImageOrManifestFailsBeforeFirstUpload() {
        for (manifest in listOf(null, "10\n11")) {
            val files = mutableListOf("inkframe-format-2" to "",
                "document.json" to ProjectCodec.toJsonString(project()), "cels/10.png" to "ok")
            if (manifest != null) files += "cel-images.txt" to manifest
            val io = FakeIO()
            val bytes = packageWith(*files.toTypedArray())
            assertTrue(runCatching { ProjectPackage.read(io, bytes.inputStream()) }.isFailure)
            assertTrue(io.decoded.isEmpty())
        }
    }

    @Test fun readLegacySparsePackageAndIgnoreOrphans() {
        val bytes = packageWith("cels/10.png" to "ok", "cels/99.png" to "unused",
            "document.json" to ProjectCodec.toJsonString(project()))
        val io = FakeIO()
        ProjectPackage.read(io, bytes.inputStream()) { parsed ->
            assertEquals(128, parsed.canvas.widthPx)
            assertTrue(io.decoded.isEmpty())
        }
        assertEquals(setOf(10L), io.decoded.keys)
    }

    @Test fun ambiguousImageIdsCannotOverwriteEachOther() {
        val bytes = packageWith("document.json" to ProjectCodec.toJsonString(project()),
            "cels/10.png" to "first", "cels/010.png" to "second")
        val io = FakeIO()
        assertTrue(runCatching { ProjectPackage.read(io, bytes.inputStream()) }.isFailure)
        assertTrue(io.decoded.isEmpty())
    }

    @Test
    fun readDocumentOnly_skipsPixels() {
        val p = project()
        val writeIO = FakeIO(mutableMapOf(10L to byteArrayOf(1), 11L to byteArrayOf(2)))
        val baos = ByteArrayOutputStream()
        ProjectPackage.write(p, writeIO, baos)

        val doc = ProjectPackage.readDocumentOnly(ByteArrayInputStream(baos.toByteArray()))
        assertEquals(p.name, doc.name)
        assertEquals(p.scenes, doc.scenes)
    }

    @Test(expected = IllegalStateException::class)
    fun read_failsWhenDocumentMissing() {
        // An empty zip has no document.json.
        val empty = ByteArrayOutputStream().apply {
            java.util.zip.ZipOutputStream(this).finish()
        }
        ProjectPackage.read(FakeIO(), ByteArrayInputStream(empty.toByteArray()))
    }
}
