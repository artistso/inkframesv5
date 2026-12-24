package com.inkframe.feature.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.Layer
import com.inkframe.core.model.Project
import com.inkframe.core.model.Scene
import com.inkframe.core.model.TimelineDrag
import org.junit.Assert.*
import org.junit.Test

private fun change(x: Float, prev: Float, pressed: Boolean, t: Long, id: Long = 1) =
    PointerInputChange(
        id = PointerId(id), uptimeMillis = t, position = Offset(x, 0f), pressed = pressed,
        previousUptimeMillis = t - 10, previousPosition = Offset(prev, 0f), previousPressed = t > 0,
        isInitiallyConsumed = false,
    )

private class Stream(vararg events: PointerEvent) : AwaitPointerEventScope {
    private val pending = events.iterator()
    override var currentEvent = pending.next()
    override val size = IntSize(512, 512)
    override val density = 1f
    override val fontScale = 1f
    override val viewConfiguration = object : ViewConfiguration {
        override val longPressTimeoutMillis = 500L
        override val doubleTapTimeoutMillis = 300L
        override val doubleTapMinTimeMillis = 40L
        override val touchSlop = 8f
    }
    override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent {
        if (pass == PointerEventPass.Main) currentEvent = pending.next()
        return currentEvent
    }

    fun run(block: suspend AwaitPointerEventScope.() -> Unit) {
        var finished = false
        block.startCoroutine(this, object : Continuation<Unit> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<Unit>) {
                result.getOrThrow()
                finished = true
            }
        })
        check(finished)
    }
}

class FramePointerTest {
    private val state = StudioState().apply {
        val layer = Layer(name = "Ink", cels = (0..120).associateWith { Cel(surfaceId = it + 1L) })
        val scene = Scene(name = "Shot", frameCount = 121, layers = listOf(layer),
            holds = List(121) { if (it == 18) 2 else 1 })
        replaceProject(Project(name = "Pixel", canvas = CanvasSpec(512, 512, 8), scenes = listOf(scene)))
        setFrame(18)
    }
    private val targets = TimelineDrag.DropTargets(listOf(0f to 0f, 32f to 0f), 2, 20f)
    private fun event(x: Float, previous: Float, time: Long, pressed: Boolean = true) =
        PointerEvent(listOf(change(x, previous, pressed, time)))

    private fun drop(move: Float, up: PointerEvent, during: () -> Unit = {}) {
        Stream(event(0f, 0f, 0), event(move, 0f, 10), up).run {
            val target = dragFrameMarker(currentEvent.changes.single(), state, 0, targets, { true }) { _, _ ->
                during()
            }
            if (target != null) state.moveFrame(18, 18 + target)
        }
    }

    @Test fun releaseAwayFromPreviewCancelsAndRestoresEditingGhosts() {
        val before = state.project
        val history = state.editHistory
        val editing = state.drawSpecsSnapshot
        state.togglePlay()
        assertEquals(state.buildExportDrawList(18), state.drawSpecsSnapshot)
        drop(32f, event(92f, 32f, 20, false))
        assertFalse(state.isPlaying)
        assertEquals(editing, state.drawSpecsSnapshot)
        assertSame(before, state.project)
        assertEquals(history, state.editHistory)
        assertEquals(18, state.currentFrame)
        assertEquals(2, state.currentHold)
    }

    @Test fun liftIntoTargetMovesInkAndHoldOnceAndCanBeUndone() {
        val before = state.scene
        drop(92f, event(32f, 92f, 20, false))
        assertEquals(19, state.currentFrame)
        assertEquals(19L, state.activeLayer.cels[19]!!.surfaceId)
        assertEquals(2, state.currentHold)
        assertEquals(1, state.scene.holdAt(18))
        assertTrue(state.undoDocumentEdit())
        assertEquals(before, state.scene)
        assertEquals(18, state.currentFrame)
        assertFalse(state.undoDocumentEdit())
        val history = state.editHistory
        drop(32f, event(92f, 32f, 20, false))
        assertEquals(history, state.editHistory)
        assertTrue(state.redoDocumentEdit())
        assertEquals(19, state.currentFrame)
    }

    @Test fun cancelledReplacedOrSharedPointerCannotCommit() {
        val before = state.project
        drop(32f, event(32f, 32f, 20, false).also { it.changes.single().consume() })
        drop(32f, PointerEvent(listOf(change(32f, 32f, false, 20, 2))))
        drop(32f, PointerEvent(listOf(change(32f, 32f, false, 20), change(10f, 0f, true, 20, 2))))
        assertSame(before, state.project)
        assertFalse(state.undoDocumentEdit())
    }

    @Test fun sameLengthReplacementInvalidatesOutstandingDrop() {
        val replacement = state.project.copy(name = "Other")
        drop(32f, event(32f, 32f, 20, false)) { state.replaceProject(replacement) }
        assertSame(replacement, state.project)
        assertFalse(state.undoDocumentEdit())
    }

    @Test fun scrubUsesLiftPositionAndReachesFrame121() {
        val before = state.project
        val track = TimelineDrag.ScrubTrack(state.scene.holds)
        state.togglePlay()
        Stream(event(78f, 78f, 0), event(490f, 78f, 10), event(512f, 490f, 20, false)).run {
            scrubFrames(currentEvent.changes.single(), state, track, state::setFrame)
        }
        assertFalse(state.isPlaying)
        assertEquals(120, state.currentFrame)
        assertSame(before, state.project)
        assertFalse(state.undoDocumentEdit())
    }
}
