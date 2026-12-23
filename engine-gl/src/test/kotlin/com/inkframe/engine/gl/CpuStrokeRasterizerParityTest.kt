package com.inkframe.engine.gl

import com.inkframe.core.common.IntRect
import com.inkframe.core.common.Vec2
import com.inkframe.core.model.Brush
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.RgbaColor
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Proves that the shortcuts in [CpuStrokeRasterizer] change its speed and nothing else, by
 * comparing it byte for byte with a direct per-pixel evaluation of the same formula.
 */
class CpuStrokeRasterizerParityTest {

    @Test
    fun everyDefaultBrushMatchesTheReference() {
        for (brush in DefaultBrushes.all) assertMatches(brush, seed = brush.id.hashCode())
    }

    @Test
    fun hardnessGrainWetEdgeAndBuildUpMatchTheReference() {
        val base = DefaultBrushes.round.copy(sizePx = 18f, flow = 0.7f, opacity = 0.6f)
        var seed = 1
        for (hardness in listOf(0f, 0.5f, 0.98f, 1f)) {
            for (grain in listOf(0f, 0.6f)) {
                for (wet in listOf(0f, 0.8f)) {
                    for (buildUp in listOf(false, true)) {
                        assertMatches(
                            base.copy(hardness = hardness, grainAmount = grain, wetEdge = wet, buildUp = buildUp),
                            seed = seed++,
                        )
                    }
                }
            }
        }
    }

    private fun assertMatches(brush: Brush, seed: Int) {
        val rng = Random(seed)
        // Odd offsets exercise the 2x2 grain cells; dabs cross every edge of the rectangle.
        val rect = IntRect(37, 21, 91, 73)
        val pixels = ByteArray(rect.area * 4).also { rng.nextBytes(it) }
        val dabs = List(120) {
            Dab(
                center = Vec2(rect.x - 10f + rng.nextFloat() * (rect.w + 20f), rect.y - 10f + rng.nextFloat() * (rect.h + 20f)),
                size = 0.4f + rng.nextFloat() * 30f,
                rotationRad = 0f,
                flow = rng.nextFloat() * 1.1f,
            )
        }
        val color = RgbaColor(0.2f, 0.7f, 0.9f, 0.8f)
        for (erase in listOf(false, true)) {
            assertArrayEquals(
                "${brush.name} hardness=${brush.hardness} grain=${brush.grainAmount} wet=${brush.wetEdge} erase=$erase",
                bytes(ReferenceRasterizer.commit(buffer(pixels), rect, brush, color, brush.opacity, erase, dabs)),
                bytes(CpuStrokeRasterizer.commit(buffer(pixels), rect, brush, color, brush.opacity, erase, dabs)),
            )
        }
    }

    private fun buffer(b: ByteArray): ByteBuffer = ByteBuffer.allocateDirect(b.size).apply { put(b); position(0) }
    private fun bytes(b: ByteBuffer) = ByteArray(b.capacity()).also { b.position(0); b.get(it) }
}

private object ReferenceRasterizer {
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
        for (dab in dabs) {
            val radius = max(0.5f, dab.size * 0.5f)
            val left = max(0, floor(dab.center.x - radius - topRect.x).toInt())
            val right = min(width - 1, ceil(dab.center.x + radius - topRect.x).toInt())
            val top = max(0, floor(dab.center.y - radius - topRect.y).toInt())
            val bottom = min(height - 1, ceil(dab.center.y + radius - topRect.y).toInt())
            if (left > right || top > bottom) continue

            for (localY in top..bottom) {
                val canvasY = topRect.y + localY + 0.5f
                for (localX in left..right) {
                    val canvasX = topRect.x + localX + 0.5f
                    val dx = canvasX - dab.center.x
                    val dy = canvasY - dab.center.y
                    val normalized = sqrt(dx * dx + dy * dy) / radius
                    if (normalized >= 1f) continue
                    var falloff = 1f - smoothstep(hardness, 1f, normalized)
                    if (wetEdge > 0.001f) {
                        val rim = smoothstep(0.55f, 0.92f, normalized) * (1f - smoothstep(0.92f, 1f, normalized))
                        falloff = (falloff * (1f - 0.32f * wetEdge) + rim * wetEdge * 0.85f).coerceIn(0f, 1f)
                    }
                    if (grainAmount > 0.001f) {
                        val grain = grainAt(canvasX, canvasY)
                        val tooth = 0.35f + 0.65f * grain
                        falloff *= (1f + (tooth - 1f) * grainAmount)
                    }
                    val dabCoverage = (falloff * dab.flow).coerceIn(0f, 1f)
                    val index = localY * width + localX
                    coverage[index] = if (brush.buildUp) {
                        1f - (1f - coverage[index]) * (1f - dabCoverage)
                    } else {
                        max(coverage[index], dabCoverage)
                    }
                }
            }
        }

        val paintAlphaScale = (opacity * color.a).coerceIn(0f, 1f)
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
                    val outA = dstA * (1f - mask * opacity.coerceIn(0f, 1f))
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
        val raw = sin((gx * 12.9898f + gy * 78.233f).toDouble()) * 43758.5453
        return (raw - floor(raw)).toFloat()
    }

    private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        if (edge0 >= edge1) return if (value < edge1) 0f else 1f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun u8(value: Byte): Int = value.toInt() and 0xFF
    private fun channel(value: Float): Byte = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
    private fun direct(bytes: ByteArray): ByteBuffer =
        ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
            put(bytes)
            position(0)
        }
}
