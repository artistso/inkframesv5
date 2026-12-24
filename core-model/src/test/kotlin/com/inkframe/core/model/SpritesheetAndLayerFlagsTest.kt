package com.inkframe.core.model

import com.inkframe.core.common.JsonValue
import com.inkframe.core.common.asInt
import com.inkframe.core.common.asString
import com.inkframe.core.common.optional
import com.inkframe.core.common.parseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpritesheetAndLayerFlagsTest {

    @Test
    fun shelfPackingLayoutAndPixelsAreExact() {
        val frames = List(3) { f -> IntArray(4 * 3) { 0xFF000000.toInt() or (f + 1) } }
        val sheet = SpritesheetExporter.pack(frames, 4, 3, maxAtlasWidth = 9, padding = 1)
        assertEquals(3, sheet.rects.size)
        assertEquals(SpriteRect(0, 0, 0, 4, 3), sheet.rects[0])
        assertEquals(SpriteRect(1, 5, 0, 4, 3), sheet.rects[1])
        assertEquals(SpriteRect(2, 0, 4, 4, 3), sheet.rects[2]) // wrapped to shelf 2
        assertEquals(9, sheet.width)
        assertEquals(7, sheet.height)
        // Frame 2's first pixel (value 3) sits at the wrapped origin; gutter stays 0.
        assertEquals(0xFF000003.toInt(), sheet.argb[4 * sheet.width])
        assertEquals(0, sheet.argb[4]) // padding column after frame 0
        assertEquals(0xFF000002.toInt(), sheet.argb[5])
    }

    @Test
    fun metadataJsonDescribesAtlasAndDurations() {
        val frames = List(2) { IntArray(2 * 2) { 0xFFFFFFFF.toInt() } }
        val sheet = SpritesheetExporter.pack(frames, 2, 2, maxAtlasWidth = 16)
        val json = parseJson(
            SpritesheetExporter.metadataJson(sheet, frameDurationsMs = listOf(100, 200)),
        )
        val root = json as JsonValue.Obj
        assertEquals("spritesheet.png", root.entries.getValue("image").asString())
        assertEquals(4, root.entries.getValue("width").asInt())
        assertEquals(2, root.entries.getValue("height").asInt())
        val entries = (root.entries.getValue("frames") as JsonValue.Arr).items
        assertEquals(2, entries.size)
        fun field(index: Int, key: String): JsonValue =
            (entries[index] as JsonValue.Obj).entries.getValue(key)
        assertEquals(100, field(0, "durationMs").asInt())
        assertEquals(200, field(1, "durationMs").asInt())
        assertEquals(2, field(1, "x").asInt())
    }

    private fun sceneWithFlags(): Scene {
        val ink = Layer(
            id = "ink", name = "Ink", isReference = true, clippingMask = true,
        )
        val paint = Layer(id = "paint", name = "Paint", alphaLock = true)
        return Scene(name = "S", frameCount = 1, layers = listOf(paint, ink))
    }

    private fun projectOf(scene: Scene): Project = Project(
        id = "p",
        name = "P",
        canvas = CanvasSpec(8, 8, 12),
        scenes = listOf(scene),
        activeSceneId = scene.id,
        createdAtEpochMs = 1L,
        modifiedAtEpochMs = 1L,
    )

    @Test
    fun layerFlagsRoundTripThroughCodec() {
        val restored = ProjectCodec.fromJsonString(
            ProjectCodec.toJsonString(projectOf(sceneWithFlags())),
        )
        val ink = restored.scenes.single().layers.first { it.id == "ink" }
        val paint = restored.scenes.single().layers.first { it.id == "paint" }
        assertTrue(ink.isReference)
        assertTrue(ink.clippingMask)
        assertFalse(ink.alphaLock)
        assertTrue(paint.alphaLock)
        assertFalse(paint.isReference)
    }

    @Test
    fun archivesWithoutFlagKeysDecodeWithDefaults() {
        // Simulate a pre-flag archive by stripping the new keys from the encoding.
        val encoded = parseJson(ProjectCodec.toJsonString(projectOf(sceneWithFlags())))
        val sceneObj = (encoded as JsonValue.Obj).entries.getValue("scenes").let { (it as JsonValue.Arr).items.single() as JsonValue.Obj }
        val layers = (sceneObj.entries.getValue("layers") as JsonValue.Arr).items.map { layer ->
            val obj = layer as JsonValue.Obj
            JsonValue.Obj(obj.entries - setOf("isReference", "alphaLock", "clippingMask"))
        }
        val strippedScene = JsonValue.Obj(sceneObj.entries + ("layers" to JsonValue.arr(layers)))
        val stripped = JsonValue.Obj(encoded.entries + ("scenes" to JsonValue.arr(listOf(strippedScene))))
        val restored = ProjectCodec.fromJsonString(stripped.toJsonString())
        val ink = restored.scenes.single().layers.first { it.id == "ink" }
        assertFalse(ink.isReference)
        assertFalse(ink.clippingMask)
        assertFalse(restored.scenes.single().layers.first { it.id == "paint" }.alphaLock)
        assertEquals(null, stripped.optional("nope"))
    }

    @Test
    fun layerOpsToggleTheStudioFlags() {
        var scene = sceneWithFlags()
        scene = LayerOps.setReference(scene, "paint", true)
        scene = LayerOps.setAlphaLock(scene, "ink", true)
        scene = LayerOps.setClippingMask(scene, "paint", true)
        val byId = scene.layers.associateBy { it.id }
        assertTrue(byId.getValue("paint").isReference)
        assertTrue(byId.getValue("paint").clippingMask)
        assertTrue(byId.getValue("ink").alphaLock)
        // Unknown ids are no-ops, matching the other LayerOps setters.
        val unchanged = LayerOps.setReference(scene, "missing", false)
        assertEquals(scene.layers, unchanged.layers)
    }
}
