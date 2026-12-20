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
    fun onlyDeliberateNavigationCanHandOffToOneFinger() {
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

    @Test fun pairedMotionCanCrossSlopBeforeEitherFingerDoes() {
        val detector = MultiFingerTapDetector(maxDriftPx = 8f)
        detector.onPointerDown(4, 30f, 30f, 1, 0L)
        detector.onPointerDown(7, 90f, 30f, 2, 8L)
        detector.onPointerMove(4, 22.8f, 30f)
        detector.onPointerMove(7, 97.2f, 30f)
        assertEquals(false, detector.canContinuePan)
        detector.onSpanChange(14.4f, 0f)
        assertEquals(true, detector.canContinuePan)
        assertEquals(MultiFingerTapDetector.TapAction.NONE, detector.onAllPointersUp(65L))
    }

    @Test fun smallSpanJitterDoesNotStealAnUndoTap() {
        val detector = MultiFingerTapDetector(maxDriftPx = 8f)
        detector.onPointerDown(4, 30f, 30f, 1, 0L)
        detector.onPointerDown(7, 90f, 30f, 2, 8L)
        detector.onSpanChange(3f, -2f)
        assertEquals(false, detector.canContinuePan)
        assertEquals(MultiFingerTapDetector.TapAction.UNDO, detector.onAllPointersUp(65L))
    }
}
