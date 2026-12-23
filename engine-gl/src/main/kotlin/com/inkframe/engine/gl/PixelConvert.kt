package com.inkframe.engine.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Shared conversions between GL pixel buffers (RGBA8, bottom-up) and Android-style
 * top-down pixels. Centralised so the export path and the save/load path use exactly the
 * same orientation logic. Rows move in bulk because per-byte direct-buffer calls dominate
 * the cost on full-canvas images.
 */
object PixelConvert {

    /** GL bottom-up RGBA8 [buffer] -> top-down ARGB int array. */
    fun rgbaBottomUpToArgbTopDown(buffer: ByteBuffer, width: Int, height: Int, out: IntArray) {
        buffer.position(0)
        val rowBytes = width * 4
        val row = ByteArray(rowBytes)
        for (y in 0 until height) {
            buffer.position((height - 1 - y) * rowBytes)
            buffer.get(row, 0, rowBytes)
            var dst = y * width
            var p = 0
            for (x in 0 until width) {
                val r = row[p].toInt() and 0xFF
                val g = row[p + 1].toInt() and 0xFF
                val b = row[p + 2].toInt() and 0xFF
                val a = row[p + 3].toInt() and 0xFF
                out[dst] = (a shl 24) or (r shl 16) or (g shl 8) or b
                dst++; p += 4
            }
        }
    }

    /**
     * Inverse of [rgbaBottomUpToArgbTopDown]: top-down ARGB int array -> GL bottom-up
     * RGBA8 direct buffer (ready for `glTexSubImage2D`).
     */
    fun argbTopDownToRgbaBottomUp(argb: IntArray, width: Int, height: Int): ByteBuffer {
        val rowBytes = width * 4
        val buffer = ByteBuffer.allocateDirect(rowBytes * height).order(ByteOrder.nativeOrder())
        val row = ByteArray(rowBytes)
        for (y in height - 1 downTo 0) { // GL row 0 is the bottom
            var src = y * width
            var p = 0
            for (x in 0 until width) {
                val c = argb[src++]
                row[p] = (c shr 16).toByte()     // R
                row[p + 1] = (c shr 8).toByte()  // G
                row[p + 2] = c.toByte()          // B
                row[p + 3] = (c ushr 24).toByte() // A
                p += 4
            }
            buffer.put(row, 0, rowBytes)
        }
        buffer.position(0)
        return buffer
    }

    /**
     * Copies the block ([x], [y], [w], [h]) out of a tightly packed RGBA image [srcWidth]
     * pixels wide, optionally reversing row order. Coordinates are in [src]'s own row order.
     */
    fun copyRgbaBlock(
        src: ByteBuffer,
        srcWidth: Int,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        flipRows: Boolean = false,
    ): ByteBuffer {
        val rowBytes = w * 4
        val out = ByteBuffer.allocateDirect(rowBytes * h).order(ByteOrder.nativeOrder())
        val view = src.duplicate()
        val row = ByteArray(rowBytes)
        for (i in 0 until h) {
            val srcRow = if (flipRows) y + h - 1 - i else y + i
            view.position((srcRow * srcWidth + x) * 4)
            view.get(row, 0, rowBytes)
            out.put(row, 0, rowBytes)
        }
        out.position(0)
        return out
    }
}
