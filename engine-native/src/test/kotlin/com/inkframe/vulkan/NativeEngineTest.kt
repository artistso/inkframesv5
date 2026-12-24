package com.inkframe.vulkan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Host-JVM behaviour: the arm64 `libinkframe_engine.so` cannot load here, so the
 * facade must degrade cleanly (never throw UnsatisfiedLinkError) — device-only
 * round-trips are covered by the C++ host tests in native/engine.
 */
class NativeEngineTest {

    @Test
    fun libraryAbsentOnHostJvm() {
        assertFalse(NativeEngine.isAvailable)
    }

    @Test
    fun guardedCallsReturnNullWithoutLibrary() {
        assertEquals(-1, NativeEngine.blendModeCount())
        assertNull(NativeEngine.compositeOver(floatArrayOf(1f, 1f, 1f, 1f), floatArrayOf(0f, 0f, 0f, 1f), 0, 1f))
        assertNull(NativeEngine.lz4Compress(byteArrayOf(1, 2, 3)))
        assertNull(NativeEngine.lz4Decompress(byteArrayOf(1, 2, 3), 16))
        assertNull(NativeEngine.resampleStroke(floatArrayOf(0f, 0f, 1f, 0f, 0f, 0f), 4f))
    }
}
