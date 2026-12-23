package com.inkframe.engine.gl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class SurfaceBackupStoreTest {

    private fun rgba(width: Int, height: Int, fill: (Int) -> Int = { 0 }): ByteBuffer =
        ByteBuffer.wrap(ByteArray(width * height * 4) { fill(it).toByte() })

    private fun bytes(snapshot: SurfaceBackupStore.Snapshot): ByteArray =
        snapshot.rgbaBottomUp().let { buf -> ByteArray(buf.remaining()).also { buf.get(it) } }

    @Test
    fun putAndGet_roundTripsSnapshot() {
        val store = SurfaceBackupStore()
        store.put(7L, 16, 8, rgba(16, 8) { it * 7 }, stamp = 3L)
        val snap = store.get(7L)!!
        assertEquals(16, snap.width)
        assertEquals(8, snap.height)
        assertArrayEquals(ByteArray(16 * 8 * 4) { (it * 7).toByte() }, bytes(snap))
        assertTrue(store.contains(7L))
        assertEquals(1, store.size)
    }

    @Test
    fun get_missingReturnsNull() {
        assertNull(SurfaceBackupStore().get(99L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun put_rejectsMismatchedPixelCount() {
        SurfaceBackupStore().put(1L, 4, 4, rgba(2, 2), stamp = 1L)
    }

    @Test
    fun remove_andClear() {
        val store = SurfaceBackupStore()
        store.put(1L, 1, 1, rgba(1, 1), stamp = 1L)
        store.put(2L, 1, 1, rgba(1, 1), stamp = 2L)
        store.remove(1L)
        assertFalse(store.contains(1L))
        assertEquals(1, store.size)
        store.clear()
        assertEquals(0, store.size)
    }

    @Test
    fun retainOnly_dropsUnreferencedSurfaces() {
        val store = SurfaceBackupStore()
        for (id in 1L..3L) store.put(id, 1, 1, rgba(1, 1), stamp = id)
        store.retainOnly(setOf(2L, 3L))
        assertEquals(setOf(2L, 3L), store.surfaceIds)
    }

    @Test
    fun sparseSurfacesCostFarLessThanTheirRawSize() {
        val store = SurfaceBackupStore()
        store.put(1L, 256, 256, rgba(256, 256) { if (it % 4099 == 0) 255 else 0 }, stamp = 1L)
        assertTrue("retained ${store.byteSize()}", store.byteSize() < 256L * 256L * 4L / 20L)
    }

    @Test
    fun onlyChangedSurfacesNeedAnotherBackup() {
        val store = SurfaceBackupStore()
        store.put(1L, 1, 1, rgba(1, 1) { 9 }, stamp = 10L)
        assertTrue(store.isCurrent(1L, 10L))
        assertFalse(store.isCurrent(1L, 11L))
        assertFalse(store.isCurrent(2L, 10L))

        store.restamp(1L, 42L)
        assertTrue(store.isCurrent(1L, 42L))
        assertArrayEquals(byteArrayOf(9, 9, 9, 9), bytes(store.get(1L)!!))
    }

    @Test
    fun put_overwritesExistingSnapshot() {
        val store = SurfaceBackupStore()
        store.put(1L, 1, 1, rgba(1, 1) { 1 }, stamp = 1L)
        store.put(1L, 1, 1, rgba(1, 1) { 2 }, stamp = 2L)
        assertArrayEquals(byteArrayOf(2, 2, 2, 2), bytes(store.get(1L)!!))
        assertEquals(1, store.size)
    }
}
