package com.inkframe.core.model

import com.inkframe.core.common.JsonValue
import com.inkframe.core.common.parseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DepthRailsTest {

    private fun sceneWithLayers(count: Int): Scene = Scene(
        name = "Test",
        frameCount = 4,
        layers = List(count) { i -> Layer(id = "l$i", name = "Layer $i") },
    )

    @Test
    fun layersDefaultToMiddleGround() {
        val scene = sceneWithLayers(3)
        assertTrue(scene.layers.all { it.depthGroup == DepthGroup.MIDDLEGROUND })
        assertFalse(LayerOps.isDepthSeparated(scene))
    }

    @Test
    fun autoSeparateSplitsIntoBgMgFgByStackOrder() {
        val one = LayerOps.autoSeparateDepthGroups(sceneWithLayers(1))
        assertEquals(listOf(DepthGroup.MIDDLEGROUND), one.layers.map { it.depthGroup })

        val two = LayerOps.autoSeparateDepthGroups(sceneWithLayers(2))
        assertEquals(listOf(DepthGroup.BACKGROUND, DepthGroup.FOREGROUND), two.layers.map { it.depthGroup })

        val three = LayerOps.autoSeparateDepthGroups(sceneWithLayers(3))
        assertEquals(
            listOf(DepthGroup.BACKGROUND, DepthGroup.MIDDLEGROUND, DepthGroup.FOREGROUND),
            three.layers.map { it.depthGroup },
        )

        val six = LayerOps.autoSeparateDepthGroups(sceneWithLayers(6))
        assertEquals(
            listOf(
                DepthGroup.BACKGROUND,
                DepthGroup.BACKGROUND,
                DepthGroup.MIDDLEGROUND,
                DepthGroup.MIDDLEGROUND,
                DepthGroup.FOREGROUND,
                DepthGroup.FOREGROUND,
            ),
            six.layers.map { it.depthGroup },
        )
        assertTrue(LayerOps.isDepthSeparated(six))
    }

    @Test
    fun setAndCollapseDepthGroupsWork() {
        var scene = sceneWithLayers(3)
        scene = LayerOps.setDepthGroup(scene, "l0", DepthGroup.BACKGROUND)
        scene = LayerOps.setDepthGroup(scene, "l2", DepthGroup.FOREGROUND)
        assertTrue(LayerOps.isDepthSeparated(scene))
        assertEquals(DepthGroup.BACKGROUND, scene.layerById("l0")?.depthGroup)
        assertEquals(DepthGroup.MIDDLEGROUND, scene.layerById("l1")?.depthGroup)
        assertEquals(DepthGroup.FOREGROUND, scene.layerById("l2")?.depthGroup)

        val collapsed = LayerOps.collapseDepthGroups(scene)
        assertFalse(LayerOps.isDepthSeparated(collapsed))
        assertTrue(collapsed.layers.all { it.depthGroup == DepthGroup.MIDDLEGROUND })
    }

    @Test
    fun projectCodecRoundTripsDepthGroupAndHandlesMissingField() {
        val scene = LayerOps.autoSeparateDepthGroups(sceneWithLayers(3))
        val project = Project(
            id = "p1",
            name = "Depth Test",
            canvas = CanvasSpec(widthPx = 640, heightPx = 360, fps = 24),
            scenes = listOf(scene),
            activeSceneId = scene.id,
        )
        val json = ProjectCodec.toJsonString(project)
        val decoded = ProjectCodec.fromJsonString(json)
        assertEquals(
            listOf(DepthGroup.BACKGROUND, DepthGroup.MIDDLEGROUND, DepthGroup.FOREGROUND),
            decoded.activeScene!!.layers.map { it.depthGroup },
        )

        // Legacy JSON without "depthGroup" should decode cleanly as MIDDLEGROUND.
        val stripped = json.replace(Regex("\"depthGroup\"\\s*:\\s*\"[A-Z]+\",?"), "")
        val legacyDecoded = ProjectCodec.fromJsonString(stripped)
        assertTrue(legacyDecoded.activeScene!!.layers.all { it.depthGroup == DepthGroup.MIDDLEGROUND })
        assertTrue(parseJson(json) is JsonValue.Obj)
    }

    @Test
    fun fromNameSafeHandlesInvalidValues() {
        assertEquals(DepthGroup.MIDDLEGROUND, DepthGroup.fromNameSafe(null))
        assertEquals(DepthGroup.MIDDLEGROUND, DepthGroup.fromNameSafe("UNKNOWN"))
        assertEquals(DepthGroup.FOREGROUND, DepthGroup.fromNameSafe("FOREGROUND"))
    }
}
