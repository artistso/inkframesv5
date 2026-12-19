package com.inkframe.engine.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Visible changes in a tightly packed RGBA8 dirty rectangle. No buffer positions are changed. */
internal data class PixelChange(
    val beforeNonZeroPixels: Int = 0,
    val afterNonZeroPixels: Int = 0,
    val changedPixels: Int = 0,
    val clearedPixels: Int = 0,
    val reducedAlphaPixels: Int = 0,
) {
    val hasChanges: Boolean get() = changedPixels > 0

    companion object {
        fun between(before: ByteBuffer, after: ByteBuffer): PixelChange {
            // Explicit big endian keeps the alpha byte at the low end of the packed value.
            val a = before.duplicate().order(ByteOrder.BIG_ENDIAN).apply { position(0) }
            val b = after.duplicate().order(ByteOrder.BIG_ENDIAN).apply { position(0) }
            require(a.remaining() == b.remaining() && a.remaining() % 4 == 0)
            var beforeVisible = 0
            var afterVisible = 0
            var changed = 0
            var cleared = 0
            var reduced = 0
            while (a.hasRemaining()) {
                val old = a.int
                val next = b.int
                val oldAlpha = old and 0xff
                val alpha = next and 0xff
                if (oldAlpha != 0) beforeVisible++
                if (alpha != 0) afterVisible++
                // Hidden RGB values in fully transparent texels have no effect on the artwork.
                if (old != next && (oldAlpha != 0 || alpha != 0)) changed++
                if (oldAlpha > alpha) {
                    reduced++
                    if (alpha == 0) cleared++
                }
            }
            return PixelChange(beforeVisible, afterVisible, changed, cleared, reduced)
        }
    }
}
