package com.inkframe.core.model.importing

import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.Layer
import com.inkframe.core.model.ProjectCodec
import com.inkframe.core.model.Scene
import com.inkframe.core.model.web.Frame
import com.inkframe.core.model.web.Gallery
import com.inkframe.core.model.web.LayerIdGenerator
import com.inkframe.core.model.web.ImageIoPngImageIO
import com.inkframe.core.model.web.PngImageIO
import com.inkframe.core.model.web.WebArchiveCodec
import com.inkframe.core.model.web.BlendMode as WebBlendMode
import com.inkframe.core.model.web.Layer as WebLayer
import com.inkframe.core.model.web.Project as WebProject
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebArchiveImporterTest {
    @Test
    fun holdsFixtureKeepsFrameLocalLayersFromMerging() {
        val gallery = WebArchiveCodec.decode(fixture("archive-holds.inkframe"), LayerIdGenerator())
        val imported = WebArchiveImporter.importActive(gallery)
        val scene = imported.project.scenes.single()
        val ink = scene.layers.single { it.name == "Ink" }
        val wash = scene.layers.single { it.name == "Wash" }
        val shadow = scene.layers.single { it.name == "Shadow" }

        assertFalse(ink.holdPrevious)
        assertFalse(wash.holdPrevious)
        assertFalse(shadow.holdPrevious)
        assertEquals(listOf(2, 3, 1), scene.holds)
        assertEquals(8, imported.project.canvas.widthPx)
        assertNotNull(ink.cels[0])
        assertNotNull(ink.cels[1])
        assertNotNull(ink.cels[2])
        assertNotNull(wash.cels[0])
        assertNull(wash.celAt(1))
        assertNull(wash.celAt(2))
        assertNull(shadow.celAt(0))
        assertNotNull(shadow.cels[1])
        assertNull(shadow.celAt(2))
        assertFalse(imported.rasters.getValue(wash.cels.getValue(0).surfaceId).contentEquals(
            imported.rasters.getValue(shadow.cels.getValue(1).surfaceId),
        ))
        assertEquals(shadow.id, imported.activeLayerIds[1])
        assertEquals(ink.id, imported.activeLayerIds[0])
        assertEquals(ink.id, imported.activeLayerIds[2])
    }

    @Test
    fun matchingStackContinuesAndABlankFrameDoesNotHoldArtwork() {
        val red = IntArray(4) { 0xFFFF0000.toInt() }
        val green = IntArray(4) { 0xFF00FF00.toInt() }
        val source = WebProject(
            name = "Same",
            w = 2,
            h = 2,
            fps = 12,
            frames = listOf(
                Frame(listOf(WebLayer(1, "Ink", pixels = red), WebLayer(2, "Tone", pixels = red))),
                Frame(listOf(WebLayer(3, "Ink", pixels = green), WebLayer(4, "Tone", pixels = null)), active = 1),
            ),
            holds = listOf(1, 2),
        )
        val imported = WebArchiveImporter.import(source)
        val scene = imported.project.scenes.single()
        assertEquals(2, scene.layers.size)
        val ink = scene.layers[0]
        val tone = scene.layers[1]
        assertEquals(green[0], imported.rasters.getValue(ink.cels.getValue(1).surfaceId)[0])
        assertNotNull(tone.cels[0])
        assertNull(tone.celAt(1))
        assertEquals(tone.id, imported.activeLayerIds[1])
        assertEquals(2, scene.holdAt(1))
    }

    @Test
    fun replacementTrackStaysUnderTheLayerThatContinues() {
        val red = IntArray(4) { 0xFFFF0000.toInt() }
        val blue = IntArray(4) { 0xFF0000FF.toInt() }
        val green = IntArray(4) { 0xFF00FF00.toInt() }
        val source = WebProject(
            name = "Order",
            w = 2,
            h = 2,
            frames = listOf(
                Frame(listOf(WebLayer(1, "Bottom", pixels = red), WebLayer(2, "Top", pixels = blue))),
                Frame(listOf(WebLayer(3, "Replacement", pixels = green), WebLayer(4, "Top", pixels = blue))),
                Frame(listOf(WebLayer(5, "Replacement", pixels = green), WebLayer(6, "Top", pixels = blue))),
            ),
            holds = listOf(1, 1, 1),
        )
        val layers = WebArchiveImporter.import(source).project.scenes.single().layers
        assertEquals(listOf("Bottom", "Replacement", "Top"), layers.map { it.name })
        val replacement = layers.single { it.name == "Replacement" }
        assertNotNull(replacement.cels[1])
        assertNotNull(replacement.cels[2])
        assertNull(replacement.celAt(0))
    }

    @Test
    fun decodeActiveProjectSkipsSiblingRasters() {
        var decoded = 0
        val counting = object : PngImageIO {
            private val delegate = ImageIoPngImageIO()
            override fun decode(bytes: ByteArray): Pair<IntArray, Pair<Int, Int>>? {
                decoded += 1
                return delegate.decode(bytes)
            }
            override fun encode(pixels: IntArray, w: Int, h: Int): ByteArray = delegate.encode(pixels, w, h)
        }
        val active = WebArchiveCodec.decodeActiveProject(fixture("archive-gallery3.inkframe"), LayerIdGenerator(), counting)
        assertEquals("Neon loop", active.project.name)
        assertEquals(2, active.index)
        assertEquals(3, active.total)
        assertEquals(1, decoded)
    }

    @Test
    fun circleCanvasShapeImportsAsNativeCircularStage() {
        val source = WebProject(
            name = "Round",
            w = 8,
            h = 8,
            frames = listOf(Frame(listOf(WebLayer(1, "Ink", pixels = IntArray(64) { 0xFFFF0000.toInt() })))),
            holds = listOf(1),
            canvasShape = com.inkframe.core.model.web.CanvasShape.CIRCLE,
        )
        val imported = WebArchiveImporter.import(source)
        assertTrue(imported.project.canvas.isCircular)
        assertTrue(imported.notes.any { it.contains("circle") })
        val restored = ProjectCodec.fromJsonString(ProjectCodec.toJsonString(imported.project))
        assertTrue(restored.canvas.isCircular)
    }

    @Test
    fun squareCanvasShapeStaysRectangular() {
        val source = WebProject(
            name = "Square",
            w = 4,
            h = 4,
            frames = listOf(Frame(listOf(WebLayer(1, "Ink", pixels = IntArray(16))))),
            holds = listOf(1),
        )
        assertFalse(WebArchiveImporter.import(source).project.canvas.isCircular)
    }

    @Test
    fun dodgeBurnAndLightBlendsImportToNativeEquivalents() {
        // The native compositor now implements the full W3C blend set, so web
        // color-dodge layers import with their blend intact instead of failing closed.
        val source = WebProject(
            name = "Dodge",
            w = 1,
            h = 1,
            frames = listOf(Frame(listOf(WebLayer(1, "Ink", blend = WebBlendMode.COLOR_DODGE, pixels = IntArray(1) { 1 })))),
            holds = listOf(1),
        )
        val imported = WebArchiveImporter.import(source)
        assertEquals(BlendMode.COLOR_DODGE, imported.project.scenes.single().layers.single().blendMode)
    }

    @Test
    fun snifferSeparatesZipJsonAndOversizedInput() {
        assertEquals(ArchiveSniffer.Kind.NATIVE_ZIP, ArchiveSniffer.sniff(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)))
        assertEquals(ArchiveSniffer.Kind.WEB_JSON, ArchiveSniffer.sniff("\n {\"v\":3}".toByteArray()))
        assertEquals(ArchiveSniffer.Kind.UNKNOWN, ArchiveSniffer.sniff("hello".toByteArray()))
        val error = runCatching {
            ArchiveSniffer.readBounded(ByteArrayInputStream(ByteArray(8)), maxBytes = 4)
        }.exceptionOrNull()
        assertTrue(error is ArchiveTooLargeException)
    }

    @Test
    fun holdPreviousRoundTripsAndStopsExposureSheetBleed() {
        val layer = Layer(
            id = "layer",
            name = "Ink",
            holdPrevious = false,
            cels = mapOf(0 to com.inkframe.core.model.Cel(id = "cel", surfaceId = 4L)),
        )
        assertNull(layer.celAt(1))
        val scene = Scene(name = "Scene", frameCount = 2, layers = listOf(layer), holds = listOf(1, 1))
        val project = com.inkframe.core.model.Project(
            id = "p",
            name = "P",
            canvas = com.inkframe.core.model.CanvasSpec(8, 8, 12),
            scenes = listOf(scene),
            activeSceneId = scene.id,
            createdAtEpochMs = 1L,
            modifiedAtEpochMs = 1L,
        )
        val restored = ProjectCodec.fromJsonString(ProjectCodec.toJsonString(project))
        val restoredLayer = restored.scenes.single().layers.single()
        assertFalse(restoredLayer.holdPrevious)
        assertEquals(BlendMode.NORMAL, restoredLayer.blendMode)
        assertNull(restoredLayer.celAt(1))
        assertEquals(4L, restoredLayer.celAt(0)!!.surfaceId)
    }

    private fun fixture(name: String): String =
        String(
            requireNotNull(javaClass.classLoader.getResourceAsStream("webv3/$name")).readBytes(),
            Charsets.UTF_8,
        )
}
