package com.inkframe.engine.gl

import com.inkframe.core.model.*
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class ArchiveStageTest {
    private class Images : ProjectPackage.CelImageIO, AutoCloseable {
        val pixels = linkedMapOf<Long, ByteArray>()
        var released = false
        var stagedAtClose: Set<Long> = emptySet()
        override fun encode(surfaceId: Long) = pixels[surfaceId]
        override fun decode(surfaceId: Long, bytes: ByteArray) {
            if (surfaceId == 11L) error("Second upload failed")
            pixels[surfaceId] = bytes
        }
        override fun close() {
            stagedAtClose = pixels.keys.toSet()
            released = true
            pixels.clear()
        }
    }

    @Test fun failureOnSecondCelReleasesOnlyTheCandidateAndOldArchiveStillSaves() {
        val a = Project(name = "A", canvas = CanvasSpec(1024, 768), scenes = listOf(
            Scene(name = "scene", frameCount = 2, layers = listOf(
                Layer(name = "layer", cels = mapOf(0 to Cel(surfaceId = 10), 1 to Cel(surfaceId = 11))),
            )),
        ))
        val live = Images().apply { pixels[10] = byteArrayOf(1) }
        val incoming = Images().apply {
            pixels[10] = byteArrayOf(2)
            pixels[11] = byteArrayOf(3)
        }
        fun archive(project: Project, io: Images) = ByteArrayOutputStream().also {
            ProjectPackage.write(project, io, it)
        }.toByteArray().inputStream()

        for (size in listOf(a.canvas, CanvasSpec(512, 512))) {
            val candidate = Images()
            val failure = runCatching {
                readStage(archive(a.copy(name = "B", canvas = size), incoming), { candidate }, { it })
            }.exceptionOrNull()
            assertEquals("Second upload failed", failure?.message)
            assertTrue(candidate.released)
            assertEquals(setOf(10L), candidate.stagedAtClose)
            assertTrue(candidate.pixels.isEmpty())
            assertFalse(live.released)
            val restored = Images()
            val saved = ProjectPackage.read(restored, archive(a, live))
            assertEquals(a.canvas, saved.canvas)
            assertArrayEquals(byteArrayOf(1), restored.pixels[10])
        }
    }
}
