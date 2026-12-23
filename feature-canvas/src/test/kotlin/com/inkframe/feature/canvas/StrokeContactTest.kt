package com.inkframe.feature.canvas

import android.view.MotionEvent
import com.inkframe.feature.canvas.StrokeContact.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class StrokeContactTest {
    private val input = StrokeContact()
    private fun send(action: Int, owner: Int, changed: Int = 0, flags: Int = 0) =
        input.route(action, owner, changed, flags)

    @Test
    fun liftingThePalmFirstKeepsThePenAndEraserDrawing() {
        for (tool in listOf(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER)) {
            input.begin(7, tool)
            assertEquals(Action.IGNORE, send(MotionEvent.ACTION_POINTER_DOWN, 0, 1))
            assertEquals(Action.SAMPLE, send(MotionEvent.ACTION_MOVE, 1))
            assertEquals(Action.IGNORE, send(MotionEvent.ACTION_POINTER_UP, 1, 0, MotionEvent.FLAG_CANCELED))
            assertEquals(7, input.pointerId)
            assertEquals(Action.SAMPLE, send(MotionEvent.ACTION_MOVE, 0))
            assertEquals(Action.COMMIT, send(MotionEvent.ACTION_UP, 0))
            assertEquals(Action.IGNORE, send(MotionEvent.ACTION_UP, -1))
        }
    }

    @Test
    fun penFirstSettlesOnceAndRemainingFingersCannotUndoOrPan() {
        input.begin(17, MotionEvent.TOOL_TYPE_STYLUS)
        assertEquals(Action.IGNORE, send(MotionEvent.ACTION_POINTER_DOWN, 0, 1))
        assertEquals(Action.COMMIT, send(MotionEvent.ACTION_POINTER_UP, 1, 1))
        assertEquals(Action.IGNORE, send(MotionEvent.ACTION_POINTER_DOWN, -1, 1))
        assertEquals(Action.IGNORE, send(MotionEvent.ACTION_MOVE, -1))
        assertEquals(Action.IGNORE, send(MotionEvent.ACTION_UP, -1))
        input.reset()
        assertEquals(Action.TOUCH, send(MotionEvent.ACTION_POINTER_DOWN, -1, 1))
    }

    @Test
    fun canceledOwnerAndLostOwnerRollBackExactlyOnce() {
        input.begin(7, MotionEvent.TOOL_TYPE_ERASER)
        assertEquals(Action.CANCEL, send(MotionEvent.ACTION_POINTER_UP, 1, 1, MotionEvent.FLAG_CANCELED))
        assertEquals(Action.IGNORE, send(MotionEvent.ACTION_UP, -1))
        input.begin(7, MotionEvent.TOOL_TYPE_STYLUS)
        assertEquals(Action.CANCEL, send(MotionEvent.ACTION_MOVE, -1))
        assertEquals(Action.IGNORE, send(MotionEvent.ACTION_CANCEL, -1))
        input.begin(7, MotionEvent.TOOL_TYPE_STYLUS)
        assertEquals(Action.CANCEL, send(MotionEvent.ACTION_CANCEL, 0))
        assertEquals(Action.IGNORE, send(MotionEvent.ACTION_UP, 0))
    }

    @Test
    fun fingerYieldsToPinchAndTapDetection() {
        input.begin(7, MotionEvent.TOOL_TYPE_FINGER)
        assertEquals(Action.YIELD_TO_TOUCH, send(MotionEvent.ACTION_POINTER_DOWN, 0, 1))
        assertEquals(Action.TOUCH, send(MotionEvent.ACTION_MOVE, -1))
        assertEquals(Action.TOUCH, send(MotionEvent.ACTION_POINTER_UP, -1, 1))
        assertEquals(Action.TOUCH, send(MotionEvent.ACTION_UP, -1))
        input.reset()
        input.begin(11, MotionEvent.TOOL_TYPE_FINGER)
        assertEquals(Action.COMMIT, send(MotionEvent.ACTION_UP, 0))
    }
}
