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
