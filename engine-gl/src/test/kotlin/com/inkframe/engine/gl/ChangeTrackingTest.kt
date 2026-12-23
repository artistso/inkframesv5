package com.inkframe.engine.gl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer

/** Covers the pure helpers that decide which pixels must be encoded or composited again. */
class ChangeTrackingTest {

    private data class Draw(val texture: Int, val stamp: Long, val opacity: Float = 1f)

    private fun FlattenKey.check(vararg draws: Draw): FlattenKey.Change {
        begin()
        for (d in draws) add(d.texture, d.stamp, d.opacity, 0, 0f, 0f, 0f, 0f)
        return end()
    }

    @Test
    fun unchangedLayersNeedNoWork() {
        val key = FlattenKey()
        assertEquals(FlattenKey.Change.FULL, key.check(Draw(1, 10), Draw(2, 20)))
        assertEquals(FlattenKey.Change.NONE, key.check(Draw(1, 10), Draw(2, 20)))
    }

    @Test
    fun oneRewrittenSurfaceReportsItsEarlierStamp() {
        val key = FlattenKey()
        key.check(Draw(1, 10), Draw(2, 20))
        assertEquals(FlattenKey.Change.ONE_SURFACE, key.check(Draw(1, 10), Draw(2, 21)))
        assertEquals(2, key.changedTexture)
        assertEquals(20L, key.changedPreviousStamp)
        // The same surface drawn twice changes two places, so partial damage is not enough.
        key.check(Draw(3, 30), Draw(3, 30))
        assertEquals(FlattenKey.Change.FULL, key.check(Draw(3, 31), Draw(3, 31)))
    }

    @Test
    fun structureOpacityAndInvalidationForceAFullPass() {
        val key = FlattenKey()
        key.check(Draw(1, 10), Draw(2, 20))
        assertEquals(FlattenKey.Change.FULL, key.check(Draw(1, 10), Draw(2, 20, opacity = 0.5f)))
        assertEquals(FlattenKey.Change.FULL, key.check(Draw(2, 20), Draw(1, 10)))
        assertEquals(FlattenKey.Change.FULL, key.check(Draw(2, 20)))
        assertEquals(FlattenKey.Change.FULL, key.check(Draw(2, 20), Draw(1, 10)))
        key.invalidate()
        assertEquals(FlattenKey.Change.FULL, key.check(Draw(2, 20), Draw(1, 10)))
    }

    @Test
    fun keyGrowsPastItsInitialCapacity() {
        val key = FlattenKey()
        val many = Array(40) { Draw(it + 1, it + 100L) }
        assertEquals(FlattenKey.Change.FULL, key.check(*many))
        assertEquals(FlattenKey.Change.NONE, key.check(*many))
        many[37] = Draw(38, 999L)
        assertEquals(FlattenKey.Change.ONE_SURFACE, key.check(*many))
    }

    @Test
    fun encodedCelIsReusedOnlyForTheExactContentStamp() {
        val cache = EncodedCelCache()
        val png = byteArrayOf(1, 2, 3)
        cache.put(5L, stamp = 1L, png = png)
        assertArrayEquals(png, cache.get(5L, 1L))
        assertNull(cache.get(5L, 2L))
        assertNull(cache.get(6L, 1L))
        cache.remove(5L)
        assertNull(cache.get(5L, 1L))
        assertEquals(0L, cache.byteSize)
    }

    @Test
    fun encodedCelCacheDropsLeastRecentlyUsedEntriesOverBudget() {
        val cache = EncodedCelCache(maxBytes = 100L)
        cache.put(1L, 1L, ByteArray(40))
        cache.put(2L, 1L, ByteArray(40))
        cache.get(1L, 1L)
        cache.put(3L, 1L, ByteArray(40))
        assertNotNull(cache.get(1L, 1L))
        assertNull(cache.get(2L, 1L))
        assertEquals(80L, cache.byteSize)

        cache.put(1L, 2L, ByteArray(10))
        assertEquals(50L, cache.byteSize)
        cache.put(4L, 1L, ByteArray(101)) // larger than the whole budget: never stored
        assertNull(cache.get(4L, 1L))
        assertEquals(50L, cache.byteSize)
    }

    @Test
    fun copyRgbaBlockCutsAndFlipsRows() {
        // 3x3 image where every byte of a pixel holds its index.
        val src = ByteBuffer.wrap(ByteArray(36) { (it / 4).toByte() })
        fun firstBytes(b: ByteBuffer) = List(b.capacity() / 4) { b.get(it * 4).toInt() }
        assertEquals(listOf(4, 5, 7, 8), firstBytes(PixelConvert.copyRgbaBlock(src, 3, 1, 1, 2, 2)))
        assertEquals(listOf(7, 8, 4, 5), firstBytes(PixelConvert.copyRgbaBlock(src, 3, 1, 1, 2, 2, flipRows = true)))
    }
}
