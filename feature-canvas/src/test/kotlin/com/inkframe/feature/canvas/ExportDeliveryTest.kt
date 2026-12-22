package com.inkframe.feature.canvas

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExportDeliveryTest {
    @get:Rule val cache = TemporaryFolder()
    private val direct = Executor { it.run() }

    @Test fun failureBeforeOrAfterWritingPrivateBytesNeverOpensProvider() {
        for (stage in listOf("setup", "finalize", "empty")) {
            var opens = 0
            val results = mutableListOf<Result<Unit>>()
            stageExport(cache.root, { opens++; ByteArrayOutputStream() }, { results.add(it) }, direct) { file, done ->
                when (stage) {
                    "setup" -> error("encoder unavailable")
                    "finalize" -> {
                        file.writeText("partial")
                        done(Result.failure(IOException("muxer failed")))
                    }
                    else -> done(Result.success(file))
                }
            }
            assertTrue(results.single().isFailure)
            assertEquals(0, opens)
            assertTrue(cache.root.list()!!.isEmpty())
        }
    }

    @Test fun destinationOpensOnlyAfterFinalizationAndCopiesCompleteFile() {
        val sink = ByteArrayOutputStream()
        val results = mutableListOf<Result<Unit>>()
        var opens = 0
        lateinit var finalize: () -> Unit
        stageExport(cache.root, { opens++; sink }, { results.add(it) }, direct) { file, done ->
            file.writeText("movie")
            finalize = {
                file.appendText(" trailer")
                done(Result.success(file))
            }
        }
        assertEquals(0, opens)
        assertTrue(results.isEmpty())
        finalize()
        assertEquals(1, opens)
        assertEquals("movie trailer", sink.toString("UTF-8"))
        assertTrue(results.single().isSuccess)
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun providerCanFailAfterWritingAndMustBeClosed() {
        val results = mutableListOf<Result<Unit>>()
        val sink = object : OutputStream() {
            var wrote = false
            var closed = false
            override fun write(b: Int) {
                if (wrote) throw IOException("device full")
                wrote = true
            }
            override fun close() { closed = true }
        }
        stageExport(cache.root, { sink }, { results.add(it) }, direct) { file, done ->
            file.writeText("movie")
            done(Result.success(file))
        }
        assertTrue(sink.wrote && sink.closed)
        assertTrue(results.single().exceptionOrNull()!!.message!!.contains("incomplete"))
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun flexibleChromaHonorsSourceOffsetPlanePositionAndRowPadding() {
        val dst = ByteBuffer.allocate(11).apply { position(1) }
        copyPlane(byteArrayOf(9, 1, 2, 3, 4), 1, 2, 2, dst, 6, 2)
        assertArrayEquals(byteArrayOf(0, 1, 0, 2, 0, 0, 0, 3, 0, 4, 0), dst.array())
        val y = ByteBuffer.allocate(5)
        copyPlane(byteArrayOf(1, 2, 3, 4), 0, 2, 2, y, 3, 1)
        assertArrayEquals(byteArrayOf(1, 2, 0, 3, 4), y.array())
    }

    @Test fun shortOrOverlappingPlaneRejectsBeforeWriting() {
        for (stride in listOf(2, 8, Int.MAX_VALUE)) {
            val dst = ByteBuffer.allocate(7)
            assertTrue(runCatching {
                copyPlane(byteArrayOf(1, 2, 3, 4), 0, 2, 2, dst, stride, 2)
            }.isFailure)
            assertArrayEquals(ByteArray(7), dst.array())
        }
    }

    @Test fun chooserKindsMatchEncodedBytes() {
        assertEquals("video/mp4", ExportManager.ExportFormat.MP4.kind.mimeType)
        assertEquals("image/gif", ExportManager.ExportFormat.GIF.kind.mimeType)
        assertEquals("application/zip", ExportManager.ExportFormat.PNG_SEQUENCE.kind.mimeType)
    }
}
