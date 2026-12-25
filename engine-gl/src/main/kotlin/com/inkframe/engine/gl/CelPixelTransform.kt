package com.inkframe.engine.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Deterministic, bilinear-filtered 2D pixel transformations (translate, uniform/non-uniform scale,
 * free 360-degree rotation, horizontal/vertical flip) on GL bottom-up RGBA8 cel buffers.
 *
 * Operates in top-left canvas pixel coordinates (`x` right, `y` down) around the canvas center
 * `(width / 2, height / 2)` while reading/writing GL's bottom-up row layout directly so undo/redo
 * snapshots integrate seamlessly with [GlSurface.readPixels] and [GlSurface.writePixels].
 */
object CelPixelTransform {

    fun transformBottomUpRgba(
        srcBottomUp: ByteBuffer,
        width: Int,
        height: Int,
        dxPx: Float = 0f,
        dyPx: Float = 0f,
        scaleX: Float = 1f,
        scaleY: Float = scaleX,
        rotationRad: Float = 0f,
        flipH: Boolean = false,
        flipV: Boolean = false,
    ): ByteBuffer {
        val totalBytes = width * height * 4
        val src = ByteArray(totalBytes)
        srcBottomUp.duplicate().apply { position(0) }.get(src)
        if (width <= 0 || height <= 0) return directBuffer(src)

        val dst = ByteArray(totalBytes)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val sx = (if (flipH) -scaleX else scaleX).let { if (kotlin.math.abs(it) < 1e-4f) 1e-4f else it }
        val sy = (if (flipV) -scaleY else scaleY).let { if (kotlin.math.abs(it) < 1e-4f) 1e-4f else it }
        val cosR = cos(-rotationRad.toDouble()).toFloat()
        val sinR = sin(-rotationRad.toDouble()).toFloat()

        for (topY in 0 until height) {
            val dstRow = height - 1 - topY
            val relY = (topY + 0.5f) - cy - dyPx
            for (topX in 0 until width) {
                val relX = (topX + 0.5f) - cx - dxPx
                // Inverse rotate then inverse scale back into source canvas pixel space
                val rotX = relX * cosR - relY * sinR
                val rotY = relX * sinR + relY * cosR
                val srcX = (rotX / sx) + cx - 0.5f
                val srcY = (rotY / sy) + cy - 0.5f

                val x0 = floor(srcX.toDouble()).toInt()
                val y0 = floor(srcY.toDouble()).toInt()
                if (x0 < -1 || x0 >= width || y0 < -1 || y0 >= height) continue

                val fx = srcX - x0
                val fy = srcY - y0

                val c00 = samplePremul(src, width, height, x0, y0)
                val c10 = samplePremul(src, width, height, x0 + 1, y0)
                val c01 = samplePremul(src, width, height, x0, y0 + 1)
                val c11 = samplePremul(src, width, height, x0 + 1, y0 + 1)

                val w00 = (1f - fx) * (1f - fy)
                val w10 = fx * (1f - fy)
                val w01 = (1f - fx) * fy
                val w11 = fx * fy

                val outA = c00[3] * w00 + c10[3] * w10 + c01[3] * w01 + c11[3] * w11
                if (outA <= 1e-4f) continue

                val pr = c00[0] * w00 + c10[0] * w10 + c01[0] * w01 + c11[0] * w11
                val pg = c00[1] * w00 + c10[1] * w10 + c01[1] * w01 + c11[1] * w11
                val pb = c00[2] * w00 + c10[2] * w10 + c01[2] * w01 + c11[2] * w11

                val dstOff = (dstRow * width + topX) * 4
                dst[dstOff] = toByte(pr / outA)
                dst[dstOff + 1] = toByte(pg / outA)
                dst[dstOff + 2] = toByte(pb / outA)
                dst[dstOff + 3] = toByte(outA)
            }
        }
        return directBuffer(dst)
    }

    private fun samplePremul(src: ByteArray, width: Int, height: Int, topX: Int, topY: Int): FloatArray {
        if (topX < 0 || topX >= width || topY < 0 || topY >= height) return ZERO_RGBA
        val glRow = height - 1 - topY
        val off = (glRow * width + topX) * 4
        val a = ((src[off + 3].toInt() and 0xFF) / 255f)
        if (a <= 0f) return ZERO_RGBA
        val r = ((src[off].toInt() and 0xFF) / 255f) * a
        val g = ((src[off + 1].toInt() and 0xFF) / 255f) * a
        val b = ((src[off + 2].toInt() and 0xFF) / 255f) * a
        return floatArrayOf(r, g, b, a)
    }

    /**
     * Synthesizes an in-between ("tween") cel at blend fraction [t] (`0..1`, default `0.5`)
     * between [fromBottomUp] and [toBottomUp] by aligning/sliding both drawings along the
     * alpha-weighted centroid delta `(centerB - centerA)` and cross-fading their premultiplied
     * RGBA contributions (`(1 - t)` and `t`).
     */
    fun tweenSlideAndFadeBottomUpRgba(
        fromBottomUp: ByteBuffer,
        toBottomUp: ByteBuffer,
        width: Int,
        height: Int,
        t: Float = 0.5f,
    ): ByteBuffer {
        val totalBytes = width * height * 4
        if (width <= 0 || height <= 0) return directBuffer(ByteArray(0))
        val clampedT = t.coerceIn(0f, 1f)
        val srcA = ByteArray(totalBytes)
        val srcB = ByteArray(totalBytes)
        fromBottomUp.duplicate().apply { position(0) }.get(srcA)
        toBottomUp.duplicate().apply { position(0) }.get(srcB)

        val centroidA = computeCentroidTopLeft(srcA, width, height)
        val centroidB = computeCentroidTopLeft(srcB, width, height)
        val deltaX = if (centroidA != null && centroidB != null) centroidB.first - centroidA.first else 0f
        val deltaY = if (centroidA != null && centroidB != null) centroidB.second - centroidA.second else 0f

        // Slide A forward by +t*delta and B backward by -(1-t)*delta so both meet at the interpolated center.
        val shiftAX = clampedT * deltaX
        val shiftAY = clampedT * deltaY
        val shiftBX = -(1f - clampedT) * deltaX
        val shiftBY = -(1f - clampedT) * deltaY
        val weightA = 1f - clampedT
        val weightB = clampedT

        val dst = ByteArray(totalBytes)
        for (topY in 0 until height) {
            val dstRow = height - 1 - topY
            for (topX in 0 until width) {
                val sampleA = sampleBilinearPremul(srcA, width, height, topX - shiftAX, topY - shiftAY)
                val sampleB = sampleBilinearPremul(srcB, width, height, topX - shiftBX, topY - shiftBY)
                val outA = (sampleA[3] * weightA + sampleB[3] * weightB).coerceIn(0f, 1f)
                if (outA <= 1e-4f) continue
                val pr = sampleA[0] * weightA + sampleB[0] * weightB
                val pg = sampleA[1] * weightA + sampleB[1] * weightB
                val pb = sampleA[2] * weightA + sampleB[2] * weightB
                val finalR = (pr / outA).coerceIn(0f, 1f)
                val finalG = (pg / outA).coerceIn(0f, 1f)
                val finalB = (pb / outA).coerceIn(0f, 1f)
                val dstOff = (dstRow * width + topX) * 4
                dst[dstOff] = toByte(finalR)
                dst[dstOff + 1] = toByte(finalG)
                dst[dstOff + 2] = toByte(finalB)
                dst[dstOff + 3] = toByte(outA)
            }
        }
        return directBuffer(dst)
    }

    private fun computeCentroidTopLeft(bytes: ByteArray, width: Int, height: Int): Pair<Float, Float>? {
        var sumW = 0.0
        var sumX = 0.0
        var sumY = 0.0
        for (topY in 0 until height) {
            val glRow = height - 1 - topY
            val rowBase = glRow * width * 4
            for (topX in 0 until width) {
                val a = (bytes[rowBase + topX * 4 + 3].toInt() and 0xFF) / 255.0
                if (a > 0.01) {
                    sumW += a
                    sumX += topX * a
                    sumY += topY * a
                }
            }
        }
        if (sumW <= 1e-5) return null
        return (sumX / sumW).toFloat() to (sumY / sumW).toFloat()
    }

    private fun sampleBilinearPremul(
        src: ByteArray,
        width: Int,
        height: Int,
        srcX: Float,
        srcY: Float,
    ): FloatArray {
        val x0 = floor(srcX.toDouble()).toInt()
        val y0 = floor(srcY.toDouble()).toInt()
        if (x0 < -1 || x0 >= width || y0 < -1 || y0 >= height) return ZERO_RGBA
        val fx = srcX - x0
        val fy = srcY - y0
        val c00 = samplePremul(src, width, height, x0, y0)
        val c10 = samplePremul(src, width, height, x0 + 1, y0)
        val c01 = samplePremul(src, width, height, x0, y0 + 1)
        val c11 = samplePremul(src, width, height, x0 + 1, y0 + 1)
        val w00 = (1f - fx) * (1f - fy)
        val w10 = fx * (1f - fy)
        val w01 = (1f - fx) * fy
        val w11 = fx * fy
        val outA = c00[3] * w00 + c10[3] * w10 + c01[3] * w01 + c11[3] * w11
        if (outA <= 1e-4f) return ZERO_RGBA
        return floatArrayOf(
            c00[0] * w00 + c10[0] * w10 + c01[0] * w01 + c11[0] * w11,
            c00[1] * w00 + c10[1] * w10 + c01[1] * w01 + c11[1] * w11,
            c00[2] * w00 + c10[2] * w10 + c01[2] * w01 + c11[2] * w11,
            outA,
        )
    }

    private fun toByte(unit: Float): Byte =
        (unit.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()

    private fun directBuffer(bytes: ByteArray): ByteBuffer =
        ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
            put(bytes)
            position(0)
        }

    private val ZERO_RGBA = floatArrayOf(0f, 0f, 0f, 0f)
}
