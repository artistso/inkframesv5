package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineMoveFrameTest {

    @Test
    fun moveFrameReordersCelsAcrossLayersAndHolds() {
        val layer = Layer(
            name = "Ink",
            cels = mapOf(
                0 to Cel(surfaceId = 10L),
                1 to Cel(surfaceId = 20L),
                2 to Cel(surfaceId = 30L),
            ),
        )
        val scene = Scene(
            name = "Scene 1",
            frameCount = 3,
            layers = listOf(layer),
            holds = listOf(1, 3, 2),
        )

        val moved = TimelineOps.moveFrame(scene, from = 0, to = 2)
        val updatedLayer = moved.layers.single()
        assertEquals(20L, updatedLayer.cels[0]?.surfaceId)
        assertEquals(30L, updatedLayer.cels[1]?.surfaceId)
        assertEquals(10L, updatedLayer.cels[2]?.surfaceId)
        assertEquals(listOf(3, 2, 1), moved.holds)
    }
}
