package com.inkframe.engine.gl

import com.inkframe.core.common.Command
import com.inkframe.core.common.IntRect
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class StrokeCommandCompressionTest {

    @Test
    fun strokeSnapshotCompressesSparseArtworkAndRoundTripsBitExact() {
        val w = 256
        val h = 256
        val bytesCount = w * h * 4
        val beforeBuf = ByteBuffer.allocateDirect(bytesCount)
        val afterBuf = ByteBuffer.allocateDirect(bytesCount)
        val expectedBefore = ByteArray(bytesCount)
        val expectedAfter = ByteArray(bytesCount)

        // Draw a diagonal ink band on afterBuf while keeping beforeBuf mostly transparent.
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = (y * w + x) * 4
                if (kotlin.math.abs(x - y) <= 3) {
                    expectedAfter[idx] = 0x20
                    expectedAfter[idx + 1] = 0x40
                    expectedAfter[idx + 2] = 0xE0.toByte()
                    expectedAfter[idx + 3] = 0xFF.toByte()
                }
            }
        }
        beforeBuf.put(expectedBefore).position(0)
        afterBuf.put(expectedAfter).position(0)

        val snap = StrokeSnapshot(7L, IntRect(0, 0, w, h), beforeBuf, afterBuf)
        assertTrue(
            "Expected >= 10x compression on sparse stroke snapshot, got ${snap.compressedByteSize} vs ${snap.uncompressedByteSize}",
            snap.compressedByteSize < snap.uncompressedByteSize / 10,
        )

        val actualBefore = ByteArray(bytesCount).also { snap.before.get(it) }
        val actualAfter = ByteArray(bytesCount).also { snap.after.get(it) }
        assertArrayEquals(expectedBefore, actualBefore)
        assertArrayEquals(expectedAfter, actualAfter)
    }

    @Test
    fun strokeOverDetailedArtworkStoresOnlyTheDifference() {
        val before = ByteArray(128 * 128 * 4).also { kotlin.random.Random(7).nextBytes(it) }
        val after = before.copyOf()
        for (i in 9_000 until 9_400) after[i] = (after[i] + 40).toByte()
        val snap = StrokeSnapshot(1L, IntRect(0, 0, 128, 128), ByteBuffer.wrap(before), ByteBuffer.wrap(after))

        // Noise cannot be compressed, so nearly all of the cost must be the one full image.
        assertTrue("retained ${snap.compressedByteSize}", snap.compressedByteSize < before.size + 1_500)
        assertArrayEquals(before, ByteArray(before.size).also { snap.before.get(it) })
        assertArrayEquals(after, ByteArray(after.size).also { snap.after.get(it) })
    }

    @Test
    fun smallDirtyRectFallsBackToRawTagAndRoundTripsBitExact() {
        val rect = IntRect(10, 12, 4, 4) // 64 bytes < 256 threshold
        val rawBefore = ByteArray(64) { (it * 3).toByte() }
        val rawAfter = ByteArray(64) { (255 - it * 5).toByte() }
        val snap = StrokeSnapshot(
            3L,
            rect,
            ByteBuffer.wrap(rawBefore),
            ByteBuffer.wrap(rawAfter),
        )
        val unpackedBefore = ByteArray(64).also { snap.before.get(it) }
        val unpackedAfter = ByteArray(64).also { snap.after.get(it) }
        assertArrayEquals(rawBefore, unpackedBefore)
        assertArrayEquals(rawAfter, unpackedAfter)
    }

    @Test
    fun compositeCommandAppliesInOrderAndRevertsInReverseOrder() {
        val trace = ArrayList<String>()
        val c1 = object : Command {
            override val label = "C1"
            override fun apply() { trace.add("apply:1") }
            override fun revert() { trace.add("revert:1") }
        }
        val c2 = object : Command {
            override val label = "C2"
            override fun apply() { trace.add("apply:2") }
            override fun revert() { trace.add("revert:2") }
        }
        val composite = CompositeCommand(listOf(c1, c2), label = "Merge")
        composite.apply()
        composite.revert()
        assertEquals(listOf("apply:1", "apply:2", "revert:2", "revert:1"), trace)
    }
}
