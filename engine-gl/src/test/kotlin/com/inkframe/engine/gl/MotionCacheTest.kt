package com.inkframe.engine.gl

import com.inkframe.core.model.MotionUv
import org.junit.Assert.assertEquals
import org.junit.Test

class MotionCacheTest {
    @Test fun unchangedPixelsStillRecomposeWhenOnlyTransformChanges() {
        val cache = FlattenKey()
        fun pass(uv: MotionUv): FlattenKey.Change {
            cache.begin()
            cache.add(1, 1L, 1f, 0, 0f, 0f, 0f, 0f, motion = uv)
            return cache.end()
        }
        assertEquals(FlattenKey.Change.FULL, pass(MotionUv.Identity))
        assertEquals(FlattenKey.Change.NONE, pass(MotionUv.Identity))
        assertEquals(FlattenKey.Change.FULL, pass(MotionUv.Identity.copy(tx = 0.1f)))
        assertEquals(FlattenKey.Change.FULL, pass(MotionUv.Identity.copy(tx = 0.1f, xy = 1f)))
    }
}
