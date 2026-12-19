package com.inkframe.feature.canvas

import org.junit.Assert.assertEquals
import org.junit.Test

class StageGeometryTest {
    @Test
    fun cornersStopAtTheFirstLimitWithoutChangingAspect() {
        val bounds = StageBounds(700f, 350f)
        val (w, h) = bounds.resize(400f, 300f, 500f, 500f, true)
        assertEquals(350f, h, 0.001f)
        assertEquals(4f / 3f, w / h, 0.001f)
        assertEquals(349f, bounds.resize(w, h, 0f, -1f, false).second, 0.001f)
    }

    @Test
    fun diagonalProjectionIsContinuousAndSmallWindowsRemainValid() {
        val bounds = StageBounds(800f, 800f)
        assertEquals(300f to 300f, bounds.resize(300f, 300f, 20f, -20f, true))
        val small = StageBounds(130f, 95f)
        assertEquals(130f to 95f, small.resize(130f, 95f, -10f, 300f, false))
    }

    @Test
    fun overshootDoesNotLoseTheGrabPointAndCancellationRestoresIt() {
        val axis = DragAxis(80f, 0f, 100f)
        assertEquals(100f, axis.move(60f), 0f)
        assertEquals(100f, axis.move(-10f), 0f)
        assertEquals(90f, axis.move(-40f), 0f)
        axis.reset()
        assertEquals(80f, axis.move(0f), 0f)
        assertEquals(8f, DragAxis(88f, 8f, 3f).anchor, 0f)
    }
}
