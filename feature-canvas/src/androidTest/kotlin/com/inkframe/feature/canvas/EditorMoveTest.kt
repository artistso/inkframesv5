package com.inkframe.feature.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Uses the same Compose entry point and AndroidView as MainActivity. */
class EditorMoveTest {
    @get:Rule val compose = createAndroidComposeRule<FrameBoardActivity>()

    @Test fun circleRejectsMarginAndStopsAtFirstExitAfterFastDrag() {
        val state = StudioState()
        state.claimRecoveryRestore()
        state.replaceProject(Project(name = "Wide", canvas = CanvasSpec(1024, 768, 8),
            scenes = listOf(Scene(name = "Shot", frameCount = 121, layers = listOf(Layer(name = "Ink")),
                holds = List(121) { if (it == 18) 2 else 1 }))))
        state.setFrame(18)
        compose.setContent { HoldAwareGlassHorizonScreen(state) }
        fun choose(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
        val paper = compose.onNodeWithTag("studio-paper")
        choose("Rectangle")
        paper.assertIsDisplayed().performTouchInput { assertTrue(kotlin.math.abs(width - height) <= 1) }
        val original = paper.fetchSemanticsNode().boundsInRoot
        choose("Hand")
        paper.performTouchInput { swipe(center, center + Offset(width * .32f, 0f), 75L) }
        choose("Draw")
        // The entire paper moves now. Tap the vacated part in workspace coordinates.
        compose.onRoot().performTouchInput {
            click(Offset(original.left + original.width * .16f, original.center.y))
        }
        compose.runOnIdle { assertNull(state.activeLayer.cels[18]) }
        choose("Fit")
        paper.performTouchInput {
            down(center)
            moveTo(Offset(width * 1.2f, center.y))
            cancel()
        }
        paper.performTouchInput {
            down(center)
            moveTo(Offset(width * 1.2f, center.y), 8L)
            moveTo(Offset(width * .18f, center.y), 8L)
            up()
        }
        compose.waitUntil(20000) { state.canUndo }
        fun bounds(): com.inkframe.core.common.IntRect {
            val result = java.util.concurrent.CompletableFuture<com.inkframe.core.common.IntRect?>()
            compose.runOnIdle {
                val id = state.activeLayer.cels.getValue(18).surfaceId
                checkNotNull(state.postEngineWork).invoke { result.complete(it.inkBounds(id)) }
            }
            return checkNotNull(result.get(10, java.util.concurrent.TimeUnit.SECONDS))
        }
        val before = bounds()
        assertTrue(before.x >= 440 && before.right in 880..960)
        choose("Circle")
        compose.runOnIdle {
            assertFalse(state.project.canvas.isCircular)
            assertEquals(18, state.currentFrame)
            assertEquals(2, state.currentHold)
        }
        assertEquals(before, bounds())
        choose("Undo")
        compose.waitUntil(15000) { state.canRedo }
        compose.runOnIdle { assertFalse(state.canUndo) }
    }

    @Test fun drawMoveCancelApplyAndUndoThroughVisibleControls() {
        val state = StudioState()
        state.claimRecoveryRestore()
        val layer = Layer(name = "Ink", cels = mapOf(18 to Cel(surfaceId = 19L)))
        state.replaceProject(Project(name = "Pixel", canvas = CanvasSpec(512, 512, 8),
            scenes = listOf(Scene(name = "Shot", frameCount = 121, layers = listOf(layer),
                holds = List(121) { if (it == 18) 2 else 1 }))))
        state.setFrame(18)
        compose.setContent { HoldAwareGlassHorizonScreen(state) }
        val paper = compose.onNodeWithTag("studio-paper")
        paper.assertIsDisplayed().performTouchInput { click(center) }
        compose.waitUntil(20000) { state.canUndo }
        fun openMove() {
            compose.onNodeWithText("Move").performClick()
            compose.waitUntil(15000) {
                compose.onAllNodesWithText("Move artwork").fetchSemanticsNodes().isNotEmpty()
            }
        }
        openMove()
        // The second finger takes over from an artwork drag. If Android cancels
        // after one finger lifts, restore both the view and the original placement.
        val startBounds = paper.fetchSemanticsNode().boundsInRoot
        paper.performTouchInput {
            val dx = Offset(width / 9f, 0f)
            down(0, center)
            moveTo(0, center + dx)
            down(1, center - dx)
            updatePointerTo(0, center + dx * 2f)
            updatePointerTo(1, center - dx * 2f)
            move(32L)
            up(1)
            cancel()
        }
        assertEquals(startBounds, paper.fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        paper.performTouchInput {
            down(center)
            moveTo(center + Offset(width / 6f, 0f))
            cancel()
        }
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        paper.performTouchInput { swipe(center, center + Offset(width / 6f, 0f), 80L) }
        compose.onNodeWithText("Apply").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()
        openMove()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        paper.performTouchInput { swipe(center, center + Offset(width / 6f, 0f), 60L) }
        compose.onNodeWithText("Apply").performClick()
        compose.waitUntil(15000) {
            compose.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(15000) { state.canRedo }
        compose.runOnIdle {
            assertTrue(state.canUndo)
            assertEquals(18, state.currentFrame)
            assertEquals(2, state.currentHold)
            assertEquals(19L, state.activeLayer.cels[18]?.surfaceId)
        }
        compose.onNodeWithText("Hand").performClick()
        paper.performTouchInput { swipe(center, center + Offset(24f, 12f), 50L) }
        compose.runOnIdle { assertTrue(state.canRedo) }
    }
}
