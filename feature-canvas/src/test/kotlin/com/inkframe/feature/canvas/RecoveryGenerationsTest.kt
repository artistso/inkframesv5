package com.inkframe.feature.canvas

import com.inkframe.core.model.*
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecoveryGenerationsTest {
    @get:Rule val folder = TemporaryFolder()
    private val files by lazy { RecoveryGenerations(folder.root) }
    private val pixels = byteArrayOf(7, 2, 5)
    private val io = object : ProjectPackage.CelImageIO {
        override fun encode(surfaceId: Long) = pixels
        override fun decode(surfaceId: Long, bytes: ByteArray) = assertArrayEquals(pixels, bytes)
    }
    private fun save(name: String) {
        val layer = Layer(name = "Ink", cels = mapOf(0 to Cel(surfaceId = 42)))
        val scene = Scene(name = "Shot", frameCount = 1, layers = listOf(layer))
        val project = Project(name = name, canvas = CanvasSpec(512, 512, 8), scenes = listOf(scene))
        files.write { ProjectPackage.write(project, io, it) }
    }
    private fun read(file: File) = file.inputStream().use { ProjectPackage.read(io, it).name }

    @Test fun twoGenerationsSurviveFailedEncodeAndInterruptedRename() {
        save("first")
        save("second")
        assertTrue(runCatching { files.write { it.write(42); error("No space") } }.isFailure)
        assertEquals("second", read(files.choose()))
        assertEquals("first", read(files.previous))
        assertEquals(2, folder.root.listFiles()!!.size)
        assertTrue(files.current.delete())
        assertEquals("first", read(RecoveryGenerations(folder.root).choose()))
    }

    @Test fun damagedNewestDoesNotDisplaceGoodFallbackOnNextSave() {
        save("good")
        save("newer")
        files.current.writeText("damaged")
        assertEquals("good", read(files.choose()))
        save("edited")
        assertEquals("edited", read(files.current))
        assertEquals("good", read(files.previous))
        assertEquals("damaged", folder.root.listFiles()!!.single { it.name.startsWith("unrestored-") }.readText())
    }

    @Test fun missingDeclaredImageFallsBackEvenWhenMetadataReads() {
        save("safe")
        val valid = files.current.readBytes()
        save("new")
        val metadata = files.current.inputStream().use { ProjectPackage.readDocumentOnly(it) }
        ZipOutputStream(files.current.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("document.json"))
            zip.write(ProjectCodec.toJsonString(metadata).toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("cel-images.txt"))
            zip.write("42".toByteArray())
            zip.closeEntry()
        }
        assertEquals("new", files.current.inputStream().use { ProjectPackage.readDocumentOnly(it) }.name)
        assertArrayEquals(valid, files.choose().readBytes())
    }

    @Test fun recreatedWriterProtectsFallbackBeforeFirstRestore() {
        save("safe")
        save("latest")
        files.current.writeText("truncated")
        val bytes = files.previous.readBytes()
        RecoveryGenerations(folder.root).write { it.write(bytes) }
        assertArrayEquals(bytes, files.previous.readBytes())
    }

    @Test fun failedDeviceOpenLeavesBothSourcesReadable() {
        save("older")
        save("latest")
        files.protectAfterFailure()
        assertEquals("latest", read(files.current))
        assertEquals("older", read(files.previous))
        save("new work")
        assertEquals("latest", read(folder.root.listFiles()!!.single { it.name.startsWith("unrestored-") }))
        assertEquals("older", read(files.previous))
    }
}
