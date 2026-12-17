package com.inkframe.feature.canvas

import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import org.junit.Assert.*
import org.junit.Test

class StageResizeTest {
    private val plan = WorkspaceLayout(1980f, 1240f, 4f / 3f, false, true, 136f, 0f)

    @Test fun bottomLeftReversalFromTabletRecordingHasNoPlateauOrBatchingDrift() {
        // Positions in the 800 x 501 recording. Approximate display scale only affects the fixture.
        val path = listOf(112 to 452, 126 to 440, 146 to 424, 171 to 402, 194 to 382,
            248 to 356, 256 to 357, 258 to 352, 278 to 319, 292 to 282, 256 to 320,
            215 to 374, 178 to 409, 152 to 429, 142 to 435, 170 to 416, 224 to 369,
            284 to 322, 301 to 313, 258 to 350, 202 to 391, 167 to 419, 164 to 422, 165 to 422)
        val drag = StageResize(plan.stage, plan.limits)
        val scale = .404f
        fun begin() = drag.begin(StageGrip.SW, 112 / scale, 452 / scale)
        assertTrue(begin())
        val sizes = path.map { (x, y) ->
            drag.update(x / scale, y / scale)
            val (w, h) = drag.preview
            assertEquals(plan.stage.width / plan.stage.height, w / h, .0001f)
            drag.preview
        }
        assertTrue(sizes[9].width < sizes[4].width - 300f)
        assertTrue(sizes[10].width > sizes[9].width)
        val result = drag.finish(165 / scale, 422 / scale)
        assertEquals(sizes.last(), result)
        assertTrue(begin())
        assertEquals(result, drag.finish(165 / scale, 422 / scale))
        assertTrue(begin())
        drag.update(300 / scale, 315 / scale)
        assertNull(drag.finish(112 / scale, 452 / scale))
    }

    @Test fun edgeFollowsOnlyItsOwnAxisAndIgnoresLateEvents() {
        val drag = StageResize(plan.stage, plan.limits)
        drag.begin(StageGrip.W, 70f, 258f)
        for (x in listOf(75, 97, 136, 170, 166, 123, 79, 58, 87, 144, 170, 112, 81, 129, 163, 142, 104, 87)) {
            drag.update(x.toFloat(), 274f)
            assertEquals(plan.stage.width - 2 * (x - 70), drag.preview.width, .001f)
            assertEquals(plan.stage.height, drag.preview.height)
        }
        assertEquals(plan.stage.width - 40f, drag.finish(90f, -450f)!!.width)
        drag.update(700f, 400f)
        assertNull(drag.finish(300f, 200f))
        assertNull(drag.active)
    }

    @Test fun cancelIsReversibleAndAllGripsRespectActualWorkspaceBounds() {
        for ((w, h) in listOf(360f to 800f, 800f to 1280f, 1280f to 800f, 1980f to 1240f)) {
            for (aspect in listOf(1f, 4f / 3, 9f / 16)) {
                val p = WorkspaceLayout(w, h, aspect, false, true)
                for (grip in StageGrip.entries) {
                    val drag = StageResize(p.stage, p.limits)
                    assertTrue(drag.begin(grip, 0f, 0f))
                    assertFalse(drag.begin(StageGrip.NW, 1f, 2f))
                    drag.update(-5000f * grip.horizontal, -5000f * grip.vertical)
                    val small = drag.preview
                    assertEquals(small, p.limits.clamp(small))
                    assertTrue(small.width < p.stage.width || small.height < p.stage.height)
                    drag.update(5000f * grip.horizontal, 5000f * grip.vertical)
                    assertEquals(drag.preview, p.limits.clamp(drag.preview))
                    if (grip.horizontal * grip.vertical != 0) {
                        assertEquals(aspect, drag.preview.width / drag.preview.height, .0001f)
                    }
                    drag.cancel()
                    assertEquals(p.stage, drag.preview)
                    assertNull(drag.finish(30f, 40f))
                }
            }
        }
    }

    @Test fun followUpGrabUsesVisibleBoundsAndCanImmediatelyReverse() {
        val p = WorkspaceLayout(1280f, 800f, 1f, false, true, 3000f, 3000f)
        val drag = StageResize(p.stage, p.limits)
        drag.begin(StageGrip.SE, 0f, 0f)
        val smaller = checkNotNull(drag.finish(-4f, -4f))
        assertTrue(smaller.width < p.stage.width)
        assertTrue(smaller.height < p.stage.height)
        val restored = WorkspaceLayout(1280f, 800f, 1f, false, true,
            smaller.width - p.fitted.width, smaller.height - p.fitted.height)
        assertEquals(smaller, restored.stage)
    }

    @Test fun committedSizePreservesZoomRotationAndDocumentCenter() {
        val rotated = ViewportTransform(0f, 3f, 817f, -100f)
        val half = rotated.resizedPaper(800f, 600f, 400f, 300f)
        assertEquals(rotated.rotation, half.rotation)
        assertEquals(1.5f, half.scale)
        assertEquals(rotated.viewToCanvas(Vec2(400f, 300f)), half.viewToCanvas(Vec2(200f, 150f)))
        assertEquals(rotated, half.resizedPaper(400f, 300f, 800f, 600f))
    }
}
