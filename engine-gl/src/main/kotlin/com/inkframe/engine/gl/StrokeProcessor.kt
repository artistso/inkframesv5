package com.inkframe.engine.gl

import com.inkframe.core.common.Vec2
import com.inkframe.core.common.catmullRom
import com.inkframe.core.common.lerp
import com.inkframe.core.model.Brush
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sin

/** A single sampled point of a stylus stroke, including optional tilt and orientation radians. */
data class InputSample(
    val pos: Vec2,
    val pressure: Float,
    val timeMs: Long,
    val tiltRad: Float = 0f,
    val orientationRad: Float = 0f,
)

/**
 * One brush dab ready to be stamped: position, diameter, rotation and per-dab [flow].
 * [flow] is the coverage written into the stroke scratch buffer; the brush's overall
 * opacity is applied separately, once, when the finished stroke is composited.
 */
data class Dab(val center: Vec2, val size: Float, val rotationRad: Float, val flow: Float)

/**
 * Converts a noisy stream of stylus samples into a clean run of evenly spaced dabs.
 *
 * This mirrors the reference stroke feel: stabilize input first, fit a Catmull-Rom
 * curve through recent samples, then walk the curve by accumulated arc length so dab
 * spacing remains stable across slow and fast strokes. The final tail is explicitly
 * flushed so strokes reach the pen-up position instead of visually stopping short.
 *
 * Only the last [CURVE_SAMPLES] smoothed samples are kept, because the curve never looks
 * further back. A long stroke therefore uses constant memory.
 */
class StrokeProcessor(private val brush: Brush) {
    private val raw = ArrayList<InputSample>(CURVE_SAMPLES + 1)
    private var smoothed: Vec2? = null
    private var distanceSinceLastDab = 0f
    private var lastCurvePoint: Vec2? = null
    private var lastDabPoint: Vec2? = null
    private var smoothedSpeedPxPerMs = 0f

    fun reset() {
        raw.clear()
        smoothed = null
        distanceSinceLastDab = 0f
        lastCurvePoint = null
        lastDabPoint = null
        smoothedSpeedPxPerMs = 0f
    }

    /** Pushes a sample and returns any dabs produced since the previous call. */
    fun add(sample: InputSample): List<Dab> {
        val s = brush.smoothing.coerceIn(0f, 0.95f)
        val prev = smoothed
        val sm = if (prev == null) sample.pos else lerp(prev, sample.pos, 1f - s)
        smoothed = sm
        raw.add(
            InputSample(
                pos = sm,
                pressure = sample.pressure.coerceIn(0f, 1f),
                timeMs = sample.timeMs,
                tiltRad = sample.tiltRad.coerceIn(0f, (PI * 0.5).toFloat()),
                orientationRad = sample.orientationRad,
            ),
        )
        if (raw.size > CURVE_SAMPLES) raw.removeAt(0)

        if (raw.size == 1) {
            val first = raw.first()
            val dab = dabAt(first.pos, first.pressure, first.orientationRad, first.tiltRad, first.orientationRad, 0f)
            lastCurvePoint = first.pos
            lastDabPoint = dab.center
            return listOf(dab)
        }
        if (raw.size == 2) return emptyList()
        if (raw.size == 3) {
            return resampleSegment(raw[0], raw[0], raw[1], raw[2], forceEnd = false)
        }

        val n = raw.size
        return resampleSegment(raw[n - 4], raw[n - 3], raw[n - 2], raw[n - 1], forceEnd = false)
    }

    /** Flushes the final tail so the stroke reaches its last input point. */
    fun finish(): List<Dab> {
        if (raw.isEmpty()) return emptyList()
        if (raw.size == 1) return emptyList() // The initial tap dab was emitted by add().

        val n = raw.size
        if (n == 2) {
            return resampleSegment(raw[0], raw[0], raw[1], raw[1], forceEnd = true)
        }
        return resampleSegment(raw[n - 3], raw[n - 2], raw[n - 1], raw[n - 1], forceEnd = true)
    }

    private fun resampleSegment(
        s0: InputSample,
        s1: InputSample,
        s2: InputSample,
        s3: InputSample,
        forceEnd: Boolean,
    ): List<Dab> {
        val dabs = ArrayList<Dab>()
        val chord = s1.pos.distanceTo(s2.pos)
        val dtMs = max(1f, (s2.timeMs - s1.timeMs).toFloat())
        val instSpeed = chord / dtMs
        val segSpeed = lerp(smoothedSpeedPxPerMs, instSpeed, 0.35f)
        smoothedSpeedPxPerMs = segSpeed
        val avgPressure = (s1.pressure + s2.pressure) * 0.5f
        val avgTilt = (s1.tiltRad + s2.tiltRad) * 0.5f
        val diameter = effectiveDiameter(avgPressure, avgTilt, segSpeed).coerceAtLeast(0.5f)
        val step = max(0.5f, brush.spacing.coerceAtLeast(0.01f) * diameter)

        if (chord <= 0.001f) {
            if (forceEnd) flushForcedEnd(dabs, step)
            return dabs
        }

        val subdivisions = max(4, ceil(chord / max(1f, step * 0.5f)).toInt())

        var previous = lastCurvePoint ?: s1.pos
        for (i in 1..subdivisions) {
            val t = i.toFloat() / subdivisions.toFloat()
            val p = catmullRom(s0.pos, s1.pos, s2.pos, s3.pos, t)
            val pressure = lerp(s1.pressure, s2.pressure, t).coerceIn(0f, 1f)
            val tilt = lerp(s1.tiltRad, s2.tiltRad, t)
            val orient = lerp(s1.orientationRad, s2.orientationRad, t)
            val delta = previous.distanceTo(p)
            distanceSinceLastDab += delta

            while (distanceSinceLastDab >= step && delta > 0.0001f) {
                val overshoot = distanceSinceLastDab - step
                val ratio = ((delta - overshoot) / delta).coerceIn(0f, 1f)
                val center = lerp(previous, p, ratio)
                val angle = atan2(p.y - previous.y, p.x - previous.x)
                dabs.add(dabAt(center, pressure, angle, tilt, orient, segSpeed))
                lastDabPoint = center
                distanceSinceLastDab = overshoot
            }
            previous = p
        }
        lastCurvePoint = previous

        if (forceEnd) {
            flushForcedEnd(dabs, step)
        }

        return dabs
    }

    private fun flushForcedEnd(dabs: MutableList<Dab>, step: Float) {
        val last = raw.last()
        val lastDab = lastDabPoint
        if (lastDab == null || lastDab.distanceTo(last.pos) > step * 0.45f) {
            val prevPoint = if (raw.size >= 2) raw[raw.size - 2].pos else last.pos
            val travelAngle = atan2(last.pos.y - prevPoint.y, last.pos.x - prevPoint.x)
            dabs.add(dabAt(last.pos, last.pressure, travelAngle, last.tiltRad, last.orientationRad, smoothedSpeedPxPerMs))
            lastDabPoint = last.pos
            lastCurvePoint = last.pos
            distanceSinceLastDab = 0f
        }
    }

    private fun effectiveDiameter(pressure: Float, tiltRad: Float, speedPxPerMs: Float): Float {
        val base = brush.diameterForDynamics(pressure.coerceIn(0f, 1f), speedPxPerMs)
        if (tiltRad <= 0.1f) return base
        // Tilting the stylus broadens the stroke smoothly up to +65% at steep shading angles.
        val tiltFactor = 1f + sin(tiltRad.coerceIn(0f, (PI * 0.5).toFloat())) * 0.65f
        return base * tiltFactor
    }

    private fun dabAt(
        p: Vec2,
        pressure: Float,
        travelAngleRad: Float,
        tiltRad: Float,
        orientationRad: Float,
        speedPxPerMs: Float,
    ): Dab = Dab(
        center = p,
        size = effectiveDiameter(pressure, tiltRad, speedPxPerMs),
        rotationRad = if (tiltRad > 0.1f) orientationRad else travelAngleRad,
        flow = brush.flowForPressure(pressure.coerceIn(0f, 1f)),
    )

    private companion object {
        /** Control points of one Catmull-Rom segment. */
        const val CURVE_SAMPLES = 4
    }
}
