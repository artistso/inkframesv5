package com.inkframe.engine.gl

import com.inkframe.core.common.IntRect
import com.inkframe.core.model.Brush
import com.inkframe.core.model.RgbaColor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Device-safe stroke commit used after the live GPU preview.
 *
 * Samsung device testing showed that the wet OpenGL path could accept input without
 * leaving persistent pixels. This rasterizer writes the completed dirty rectangle into
 * the cel texture deterministically, while OpenGL remains responsible for presentation,
 * compositing, onion skinning and export readback.
 */
internal object CpuStrokeRasterizer {
    fun commit(
        baseBottomUpRgba: ByteBuffer,
        topRect: IntRect,
        brush: Brush,
        color: RgbaColor,
        opacity: Float,
        erase: Boolean,
        dabs: List<Dab>,
    ): ByteBuffer {
        val width = topRect.w
        val height = topRect.h
        val byteCount = width * height * 4
        val bytes = ByteArray(byteCount)
        val source = baseBottomUpRgba.duplicate().apply { position(0) }
        source.get(bytes)
        if (width <= 0 || height <= 0 || dabs.isEmpty()) {
            return direct(bytes)
        }

        val coverage = FloatArray(width * height)
        val hardness = brush.hardness.coerceIn(0f, 0.98f)
        val grainAmount = brush.grainAmount.coerceIn(0f, 1f)
        val wetEdge = brush.wetEdge.coerceIn(0f, 1f)
        val hasWetEdge = wetEdge > 0.001f
        val hasGrain = grainAmount > 0.001f
        val buildUp = brush.buildUp
        // Paper tooth is constant over 2x2 canvas pixels, so sample each cell once per commit.
        val grainOriginX = topRect.x shr 1
        val grainOriginY = topRect.y shr 1
        val grainStride = ((topRect.x + width) shr 1) - grainOriginX + 1
        val toothCells = if (hasGrain) {
            FloatArray(grainStride * (((topRect.y + height) shr 1) - grainOriginY + 1)) { Float.NaN }
        } else {
            NO_CELLS
        }
        for (dab in dabs) {
            // Falloff, wet edge and tooth never exceed 1, so no pixel can receive more than this.
            val maxCoverage = dab.flow.coerceIn(0f, 1f)
            if (maxCoverage <= 0f) continue
            val radius = max(0.5f, dab.size * 0.5f)
            val left = max(0, floor(dab.center.x - radius - topRect.x).toInt())
            val right = min(width - 1, ceil(dab.center.x + radius - topRect.x).toInt())
            val top = max(0, floor(dab.center.y - radius - topRect.y).toInt())
            val bottom = min(height - 1, ceil(dab.center.y + radius - topRect.y).toInt())
            if (left > right || top > bottom) continue
            // Slightly conservative squared radii settle most pixels without a square root.
            // Pixels near either boundary still take the exact path.
            val outsideSq = radius * radius * 1.001f
            val coreRadius = if (hasWetEdge) 0f else hardness * radius
            val coreSq = coreRadius * coreRadius * 0.999f

            for (localY in top..bottom) {
                val canvasY = topRect.y + localY + 0.5f
                val dy = canvasY - dab.center.y
                val spanSq = outsideSq - dy * dy
                if (spanSq <= 0f) continue
                val span = sqrt(spanSq)
                val rowLeft = max(left, floor(dab.center.x - span - topRect.x).toInt() - 1)
                val rowRight = min(right, ceil(dab.center.x + span - topRect.x).toInt() + 1)
                var index = localY * width + rowLeft - 1
                for (localX in rowLeft..rowRight) {
                    index++
                    val covered = coverage[index]
                    // Closely spaced dabs overlap many times. Skip pixels already saturated.
                    if (covered >= (if (buildUp) 1f else maxCoverage)) continue
                    val canvasX = topRect.x + localX + 0.5f
                    val dx = canvasX - dab.center.x
                    val distSq = dx * dx + dy * dy
                    if (distSq >= outsideSq) continue
                    var falloff = 1f
                    if (distSq > coreSq) {
                        val normalized = sqrt(distSq) / radius
                        if (normalized >= 1f) continue
                        falloff = 1f - smoothstep(hardness, 1f, normalized)
                        if (hasWetEdge) {
                            val rim = smoothstep(0.55f, 0.92f, normalized) * (1f - smoothstep(0.92f, 1f, normalized))
                            falloff = (falloff * (1f - 0.32f * wetEdge) + rim * wetEdge * 0.85f).coerceIn(0f, 1f)
                        }
                    }
                    if (hasGrain) {
                        val cell = (((topRect.y + localY) shr 1) - grainOriginY) * grainStride +
                            ((topRect.x + localX) shr 1) - grainOriginX
                        var toothScale = toothCells[cell]
                        if (toothScale.isNaN()) {
                            val tooth = 0.35f + 0.65f * grainAt(canvasX, canvasY)
                            toothScale = 1f + (tooth - 1f) * grainAmount
                            toothCells[cell] = toothScale
                        }
                        falloff *= toothScale
                    }
                    val dabCoverage = (falloff * dab.flow).coerceIn(0f, 1f)
                    coverage[index] = if (buildUp) {
                        1f - (1f - covered) * (1f - dabCoverage)
                    } else {
                        max(covered, dabCoverage)
                    }
                }
            }
        }

        val paintAlphaScale = (opacity * color.a).coerceIn(0f, 1f)
        val eraseScale = opacity.coerceIn(0f, 1f)
        for (localY in 0 until height) {
            val bufferRow = height - 1 - localY
            for (localX in 0 until width) {
                val cover = coverage[localY * width + localX]
                if (cover <= 0f) continue
                val offset = (bufferRow * width + localX) * 4
                val dstR = u8(bytes[offset]) / 255f
                val dstG = u8(bytes[offset + 1]) / 255f
                val dstB = u8(bytes[offset + 2]) / 255f
                val dstA = u8(bytes[offset + 3]) / 255f
                val mask = cover.coerceIn(0f, 1f)

                if (erase) {
                    val outA = dstA * (1f - mask * eraseScale)
                    bytes[offset + 3] = channel(outA)
                    if (outA <= 0.0001f) {
                        bytes[offset] = 0
                        bytes[offset + 1] = 0
                        bytes[offset + 2] = 0
                    }
                } else {
                    val srcA = (mask * paintAlphaScale).coerceIn(0f, 1f)
                    val outA = srcA + dstA * (1f - srcA)
                    if (outA <= 0f) continue
                    val outR = (color.r * srcA + dstR * dstA * (1f - srcA)) / outA
                    val outG = (color.g * srcA + dstG * dstA * (1f - srcA)) / outA
                    val outB = (color.b * srcA + dstB * dstA * (1f - srcA)) / outA
                    bytes[offset] = channel(outR)
                    bytes[offset + 1] = channel(outG)
                    bytes[offset + 2] = channel(outB)
                    bytes[offset + 3] = channel(outA)
                }
            }
        }
        return direct(bytes)
    }

    private fun grainAt(canvasX: Float, canvasY: Float): Float {
        val gx = floor(canvasX * 0.5f)
        val gy = floor(canvasY * 0.5f)
        val raw = kotlin.math.sin((gx * 12.9898f + gy * 78.233f).toDouble()) * 43758.5453
        return (raw - floor(raw)).toFloat()
    }

    private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        if (edge0 >= edge1) return if (value < edge1) 0f else 1f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private val NO_CELLS = FloatArray(0)

    private fun u8(value: Byte): Int = value.toInt() and 0xFF
    private fun channel(value: Float): Byte = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
    private fun direct(bytes: ByteArray): ByteBuffer =
        ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
            put(bytes)
            position(0)
        }
}
