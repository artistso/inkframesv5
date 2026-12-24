package com.inkframe.studio

import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.ExportPlanner
import com.inkframe.core.model.Scene
import com.inkframe.feature.canvas.ExportManager
import com.inkframe.feature.canvas.decodeImageLayer
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

/** Exercise the platform PNG codec on device, separate from picker and engine tests. */
class WorkspaceStillTest {
    @Test fun currentFramePngRoundTripsWithAlphaAndNoViewportMask() {
        val scene = Scene(name = "Shot", frameCount = 121, holds = List(121) { if (it == 18) 2 else 1 })
        val plan = ExportPlanner.still(scene, CanvasSpec(513, 511, 8), 18)
        val art = IntArray(513 * 511).apply {
            this[0] = 0xFFFF0000.toInt()
            this[512] = 0xFF00FF00.toInt()
            this[lastIndex] = 0xFF0000FF.toInt()
            this[200 * 513 + 25] = 0x800000FF.toInt()
        }
        var renders = 0
        val output = ByteArrayOutputStream()
        ExportManager.exportStill(plan, output) { index ->
            assertEquals(18, index)
            renders++
            art
        }
        assertEquals(1, renders)
        val bytes = output.toByteArray()
        assertArrayEquals(art, decodeImageLayer(bytes.inputStream(), 513, 511))
        val centered = decodeImageLayer(bytes.inputStream(), 515, 513)
        assertEquals(0, centered[0])
        assertEquals(art[0], centered[516])
        assertEquals(art.last(), centered[511 * 515 + 513])
        assertTrue(runCatching { decodeImageLayer("invalid".byteInputStream(), 512, 512) }.isFailure)
    }
}
