package com.inkframe.feature.canvas

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class FrameBoardActivity : ComponentActivity()

class FrameBoardGestureTest {
    @get:Rule val compose = createAndroidComposeRule<FrameBoardActivity>()

    @Test fun cancelThenMoveFrame19WithTwoTickHold() {
        val state = StudioState()
        val ink = Layer(id = "ink", name = "Ink", cels = mapOf(18 to Cel(surfaceId = 19L)))
        val scene = Scene(name = "Shot", frameCount = 121,
            layers = listOf(ink, Layer(id = "shade", name = "Shade")),
            holds = List(121) { if (it == 18) 2 else 1 })
        state.replaceProject(Project(name = "Pixel", canvas = CanvasSpec(512, 512, 8), scenes = listOf(scene)))
        state.bindFrameActiveLayers(List(121) { if (it == 18) "ink" else "shade" })
        state.setFrame(18)
        var moves = 0
        val ripples = PrismaticRippleController()
        compose.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ClosedBetaFrameBoard(state, betaPalette(BetaTheme.PLUM), ripples,
                    310.dp, 310.dp, false, onFrame = state::setFrame, onAddFrame = state::insertFrame,
                    onMoveFrame = { from, to -> moves++; state.moveFrame(from, to) })
            }
        }
        val start = compose.onNodeWithText("19").fetchSemanticsNode().boundsInRoot.center
        val end = compose.onNodeWithText("18").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput {
            down(start)
            moveTo(end)
            cancel()
        }
        compose.runOnIdle {
            assertEquals(0, moves)
            assertEquals(18, state.currentFrame)
        }
        compose.onRoot().performTouchInput {
            down(start)
            moveTo(end)
            up()
        }
        compose.runOnIdle {
            assertEquals(1, moves)
            assertEquals(17, state.currentFrame)
            assertEquals(2, state.currentHold)
            assertEquals("ink", state.activeLayerId)
            assertEquals(19L, state.scene.layers.first().cels[17]?.surfaceId)
            state.setFrame(120)
        }
        compose.onNodeWithText("121").assertIsDisplayed()
    }
}
