package com.inkframe.feature.canvas

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.inkframe.core.model.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The recorded gesture begins on the frame handles, outside the drawing overlay. */
class StageResizeGestureTest {
    @get:Rule val compose = createAndroidComposeRule<FrameBoardActivity>()

    private fun findCanvas(view: View): CanvasView? {
        if (view is CanvasView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findCanvas(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    @Test fun twoFingersMoveTheSheetAndZoomPastTheFrameMarkers() {
        val state = StudioState()
        state.claimRecoveryRestore()
        state.replaceProject(Project(name = "Pixel", canvas = CanvasSpec(512, 512, 8),
            scenes = listOf(Scene(name = "Shot", frameCount = 121,
                layers = listOf(Layer(name = "Ink")), holds = List(121) { if (it == 18) 2 else 1 }))))
        state.setFrame(18)
        compose.setContent { HoldAwareGlassHorizonScreen(state) }
        fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val paper = bounds("studio-paper")
        val frame = bounds("studio-frame")
        val center = paper.center
        val dx = Offset(paper.width * .1f, 0f)
        val host = compose.runOnIdle { checkNotNull(findCanvas(compose.activity.window.decorView)) }
        val base = compose.runOnIdle { host.gestureViewport }
        fun gesture(start: Offset, end: Offset, shift: Offset = Offset.Zero, abort: Boolean = false) {
            compose.onRoot().performTouchInput {
                down(0, center - start)
                down(1, center + start)
                updatePointerTo(0, center - end + shift)
                updatePointerTo(1, center + end + shift)
                move(32L)
                if (abort) cancel() else {
                    up(1)
                    up(0)
                }
            }
        }
        gesture(dx * 2f, dx)
        val small = bounds("studio-paper")
        assertEquals(paper.width / 2, small.width, 2f)
        assertTrue(bounds("studio-frame").width < frame.width)
        gesture(dx, dx, dx)
        assertEquals(small.center.x + dx.x, bounds("studio-paper").center.x, 2f)
        val translated = compose.runOnIdle { host.gestureViewport }
        gesture(dx, dx * 2f, abort = true)
        compose.runOnIdle {
            assertEquals(translated, host.gestureViewport)
            assertNull(state.activeLayer.cels[18])
            assertFalse(state.canUndo)
        }
        compose.onNodeWithText("Fit").performScrollTo().performClick()
        assertEquals(paper, bounds("studio-paper"))
        gesture(dx, dx * 4f)
        val docked = bounds("studio-frame")
        val selected = bounds("frame-marker-18")
        val zoom = compose.runOnIdle { host.gestureViewport.scale }
        assertTrue(zoom > base.scale * 3f)
        gesture(dx, dx * 1.5f)
        assertEquals(docked, bounds("studio-frame"))
        assertEquals(selected, bounds("frame-marker-18"))
        compose.runOnIdle {
            assertTrue(host.gestureViewport.scale > zoom * 1.4f)
            assertNull(state.activeLayer.cels[18])
            assertEquals(18, state.currentFrame)
            assertEquals(2, state.currentHold)
        }
        // Ink at the center of the zoomed view must land on the center document pixel.
        compose.onRoot().performTouchInput { click(center) }
        compose.waitUntil(20000) { state.canUndo }
        val pixel = CompletableFuture<Boolean>()
        compose.runOnIdle {
            val id = state.activeLayer.cels.getValue(18).surfaceId
            host.runOnEngine { engine ->
                pixel.complete(engine.inkBounds(id, com.inkframe.core.common.IntRect(253, 253, 6, 6)) != null)
            }
        }
        assertTrue(pixel.get(15, TimeUnit.SECONDS))
        compose.onNodeWithText("Fit").performScrollTo().performClick()
        assertEquals(paper, bounds("studio-paper"))
        compose.onNodeWithText("Undo").performScrollTo().performClick()
        compose.waitUntil(15000) { state.canRedo }
    }

    @Test fun cornerPreviewAndSideResizePreserveSurfaceInkAndHold() {
        val state = StudioState()
        state.claimRecoveryRestore()
        val ink = Layer(name = "Ink", cels = mapOf(18 to Cel(surfaceId = 19L)))
        state.replaceProject(Project(name = "Pixel", canvas = CanvasSpec(512, 512, 8),
            scenes = listOf(Scene(name = "Shot", frameCount = 121, layers = listOf(ink),
                holds = List(121) { if (it == 18) 2 else 1 }))))
        state.setFrame(18)
        compose.setContent { HoldAwareGlassHorizonScreen(state) }
        compose.onNodeWithTag("studio-paper").performTouchInput { click(center) }
        compose.waitUntil(20000) { state.canUndo }
        val host = compose.runOnIdle { checkNotNull(findCanvas(compose.activity.window.decorView)) }
        fun snapshot(): ByteArray {
            val bytes = CompletableFuture<ByteArray>()
            compose.runOnIdle { host.runOnEngine { bytes.complete(it.celImageIO().encode(19L) ?: byteArrayOf()) } }
            return bytes.get(15, TimeUnit.SECONDS).also { assertTrue(it.isNotEmpty()) }
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        fun frame() = bounds("studio-frame")
        val before = snapshot()
        val original = frame()
        val start = bounds("stage-resize-SW").center
        val delta = original.width * .08f
        val dest = start + Offset(delta, -delta)
        val oldWidth = compose.runOnIdle { host.width }
        compose.onRoot().performTouchInput {
            down(start)
            moveTo(dest, 8L)
        }
        assertEquals(original.width - 2f * delta, frame().width, 3f)
        compose.runOnIdle { assertEquals(oldWidth, host.width) }
        compose.onRoot().performTouchInput { cancel() }
        assertEquals(original, frame())
        compose.onRoot().performTouchInput { down(start); moveTo(dest, 8L) }
        // A fresh dispatch after the handle has moved must still use the original grab.
        compose.onRoot().performTouchInput { moveTo(start + Offset(delta / 2, -delta / 2), 8L); up() }
        val smaller = frame()
        assertEquals(original.width - delta, smaller.width, 3f)
        assertEquals(original.height - delta, smaller.height, 3f)
        // The whole-workspace GL window stays constant even after the resize commits.
        compose.runOnIdle { assertEquals(oldWidth, host.width) }
        assertTrue(bounds("studio-paper").width < smaller.width)
        val side = bounds("stage-resize-W").center + Offset(2f, 0f)
        compose.onRoot().performTouchInput {
            down(side)
            moveTo(side + Offset(delta, delta / 3), 8L)
            up()
        }
        val end = frame()
        assertEquals(smaller.width - 2f * delta, end.width, 3f)
        assertEquals(smaller.height, end.height, 1f)
        assertArrayEquals(before, snapshot())
        assertEquals(end, frame())
        compose.runOnIdle {
            assertEquals(18, state.currentFrame)
            assertEquals(2, state.currentHold)
            assertSame(host, findCanvas(compose.activity.window.decorView))
        }
        compose.onNodeWithText("Undo").performScrollTo().performClick()
        compose.waitUntil(15000) { state.canRedo }
        compose.runOnIdle { assertFalse(state.canUndo) }
    }
}
