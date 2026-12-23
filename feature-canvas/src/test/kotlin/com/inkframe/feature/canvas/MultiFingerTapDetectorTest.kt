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

    @Test
    fun onlyMovementBeyondTouchSlopPansAndSuppressesUndo() {
        val detector = MultiFingerTapDetector(maxDriftPx = 8f)
        detector.onPointerDown(6, 30f, 30f, 1, 0L)
        detector.onPointerDown(2, 90f, 30f, 2, 20L)
        detector.onPointerMove(2, 91f, 31f)
        assertEquals(false, detector.canContinuePan)
        detector.onPointerMove(6, 60f, 30f)
        assertEquals(true, detector.canContinuePan)
        assertEquals(MultiFingerTapDetector.TapAction.NONE, detector.onAllPointersUp(130L))
        assertEquals(false, detector.canContinuePan)
    }
}
