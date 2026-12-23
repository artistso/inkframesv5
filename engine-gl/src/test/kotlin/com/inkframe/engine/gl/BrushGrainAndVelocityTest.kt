package com.inkframe.engine.gl

import com.inkframe.core.common.IntRect
import com.inkframe.core.common.Vec2
import com.inkframe.core.model.Brush
import com.inkframe.core.model.BrushKind
import com.inkframe.core.model.RgbaColor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BrushGrainAndVelocityTest {

    @Test
    fun fastStrokeWithNegativeVelocityToSizeEmitsSmallerDabsThanSlowStroke() {
        val brush = Brush(
            id = "dip",
            name = "Dip Pen",
            kind = BrushKind.INK,
            sizePx = 24f,
            minSizePx = 4f,
            smoothing = 0f,
            spacing = 0.2f,
            pressureToSize = true,
            velocityToSize = -0.7f,
        )

        fun avgDabSize(stepMs: Long): Float {
            val proc = StrokeProcessor(brush)
            val dabs = ArrayList<Dab>()
            for (i in 0..6) {
                dabs.addAll(proc.add(InputSample(Vec2(i * 25f, 40f), 1f, i * stepMs)))
            }
            dabs.addAll(proc.finish())
            return dabs.drop(1).map { it.size }.average().toFloat()
        }

        val slowSize = avgDabSize(stepMs = 120L)
        val fastSize = avgDabSize(stepMs = 6L)
        assertTrue("Expected fast dabs ($fastSize) < slow dabs ($slowSize)", fastSize < slowSize)
    }

    @Test
    fun cpuRasterizerGrainAndWetEdgeProduceDeterministicDistinctCoverage() {
        val rect = IntRect(0, 0, 48, 48)
        val byteCount = rect.w * rect.h * 4
        val blank = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        val dab = listOf(Dab(Vec2(24f, 24f), size = 36f, rotationRad = 0f, flow = 1f))
        val color = RgbaColor(0.1f, 0.2f, 0.8f, 1f)

        val smoothBrush = Brush("s", "Smooth", sizePx = 36f, hardness = 0.8f, grainAmount = 0f, wetEdge = 0f)
        val grainedBrush = Brush("g", "Grained", sizePx = 36f, hardness = 0.8f, grainAmount = 0.75f, wetEdge = 0.5f)

        val smoothOut = CpuStrokeRasterizer.commit(blank, rect, smoothBrush, color, 1f, false, dab)
        val grainedOut1 = CpuStrokeRasterizer.commit(blank, rect, grainedBrush, color, 1f, false, dab)
        val grainedOut2 = CpuStrokeRasterizer.commit(blank, rect, grainedBrush, color, 1f, false, dab)

        val smoothBytes = ByteArray(byteCount).also { smoothOut.get(it) }
        val g1Bytes = ByteArray(byteCount).also { grainedOut1.get(it) }
        val g2Bytes = ByteArray(byteCount).also { grainedOut2.get(it) }

        assertTrue("Grained output should contain visible pixels", DrawingTelemetry.countNonZeroAlphaPixels(grainedOut1) > 0)
        assertFalse("Grain and wet edge must alter coverage vs smooth brush", smoothBytes.contentEquals(g1Bytes))
        assertTrue("Procedural grain must be deterministic", g1Bytes.contentEquals(g2Bytes))
    }
}
