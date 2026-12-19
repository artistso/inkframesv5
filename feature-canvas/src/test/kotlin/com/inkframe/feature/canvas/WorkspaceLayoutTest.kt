package com.inkframe.feature.canvas

import com.inkframe.feature.canvas.WorkspaceLayout.Point
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceLayoutTest {
    @Test
    fun fullMenusFitAtEveryEdge() {
        for ((width, height) in listOf(1280f to 800f, 960f to 600f, 640f to 360f, 480f to 320f)) {
            for (x in listOf(38f, width / 2, width - 38f)) {
                for (y in listOf(38f, height / 2, height - 58f)) {
                    val parent = Point(x, y)
                    val targets = WorkspaceLayout.fan(width, height, parent, 9)
                    assertEquals("at $parent in $width x $height", 9, targets.size)
                    targets.forEachIndexed { i, p ->
                        assertTrue(p.x in 38f..(width - 38f))
                        assertTrue(p.y in 32f..(height - 46f))
                        assertTrue(abs(x - p.x) >= 68f || abs(y - p.y) >= 72f)
                        for (other in targets.take(i)) {
                            assertTrue(abs(p.x - other.x) >= 70f || abs(p.y - other.y) >= 66f)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun homeButtonsStaySeparateOnShortScreens() {
        for (h in listOf(320f, 360f, 480f, 600f, 800f)) {
            val homes = (0..5).map { WorkspaceLayout.home(640f, h, true, it, 6) }
            assertEquals(6, homes.distinct().size)
            assertTrue(homes.all { it.x in 38f..602f && it.y in 38f..(h - 58f) })
        }
    }

    @Test
    fun normalizedOffsetsSurviveWindowChangesAndDegenerateBounds() {
        val old = WorkspaceLayout.Travel(10f, 1210f)
        val small = WorkspaceLayout.Travel(10f, 510f)
        assertEquals(260f, small.restore(old.fraction(610f)), 0.01f)
        assertEquals(510f, small.restore(old.fraction(1500f)), 0.01f)
        assertEquals(10f, WorkspaceLayout.Travel(10f, 2f).restore(0.5f), 0.01f)
    }

    @Test
    fun detachingTheLastToolLeavesNoPhantomItem() {
        assertTrue(WorkspaceLayout.fan(1200f, 800f, Point(50f, 100f), 0).isEmpty())
    }
}
