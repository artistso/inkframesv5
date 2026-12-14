package com.inkframe.feature.canvas

import org.junit.Assert.assertEquals
import org.junit.Test

class MultiFingerTapDetectorTest {

    @Test
    fun quickTwoFingerTapTriggersUndo() {
        val detector = MultiFingerTapDetector()
        detector.onPointerDown(0, 100f, 100f, pointerCount = 1, timeMs = 1000L)
        detector.onPointerDown(1, 200f, 100f, pointerCount = 2, timeMs = 1020L)
        detector.onPointerMove(0, 105f, 104f)
        assertEquals(MultiFingerTapDetector.TapAction.UNDO, detector.onAllPointersUp(timeMs = 1140L))
    }

    @Test
    fun quickThreeFingerTapTriggersRedo() {
        val detector = MultiFingerTapDetector()
        detector.onPointerDown(0, 100f, 100f, pointerCount = 1, timeMs = 2000L)
        detector.onPointerDown(1, 180f, 100f, pointerCount = 2, timeMs = 2015L)
        detector.onPointerDown(2, 260f, 100f, pointerCount = 3, timeMs = 2030L)
        assertEquals(MultiFingerTapDetector.TapAction.REDO, detector.onAllPointersUp(timeMs = 2160L))
    }

    @Test
    fun draggingTwoFingersDoesNotTriggerUndo() {
        val detector = MultiFingerTapDetector()
        detector.onPointerDown(0, 100f, 100f, pointerCount = 1, timeMs = 1000L)
        detector.onPointerDown(1, 200f, 100f, pointerCount = 2, timeMs = 1010L)
        detector.onPointerMove(1, 260f, 100f)
        assertEquals(MultiFingerTapDetector.TapAction.NONE, detector.onAllPointersUp(timeMs = 1120L))
    }

    @Test
    fun slowTwoFingerHoldDoesNotTriggerUndo() {
        val detector = MultiFingerTapDetector()
        detector.onPointerDown(0, 100f, 100f, pointerCount = 1, timeMs = 1000L)
        detector.onPointerDown(1, 200f, 100f, pointerCount = 2, timeMs = 1020L)
        assertEquals(MultiFingerTapDetector.TapAction.NONE, detector.onAllPointersUp(timeMs = 1500L))
    }
}
