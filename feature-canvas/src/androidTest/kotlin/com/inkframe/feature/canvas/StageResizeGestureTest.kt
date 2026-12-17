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
        compose.runOnIdle { assertTrue(host.width < oldWidth) }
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
