package com.inkframe.core.model

/**
 * Parameters describing a brush. The GL engine consumes these to stamp textured
 * dabs along an input stroke. Pressure/tilt from the stylus modulate size & opacity.
 */
data class Brush(
    val id: String,
    val name: String,
    val kind: BrushKind = BrushKind.ROUND,
    /** Base diameter in canvas pixels. */
    val sizePx: Float = 24f,
    val minSizePx: Float = 2f,
    val opacity: Float = 1f,
    val flow: Float = 1f,
    val hardness: Float = 0.8f,
    /** Dab spacing as a fraction of the diameter (lower = smoother but heavier). */
    val spacing: Float = 0.08f,
    val pressureToSize: Boolean = true,
    val pressureToOpacity: Boolean = false,
    val smoothing: Float = 0.35f,
    /**
     * When true, repeated dabs within a single stroke accumulate (darken) — the
     * airbrush model. When false, the stroke is flattened to uniform coverage in a
     * scratch buffer first (no overlap darkening) and applied once at [opacity].
     */
    val buildUp: Boolean = false,
    /**
     * Velocity-to-size response (-1..1). Negative tapers fast strokes thinner (dip pen / ink);
     * positive broadens fast strokes; 0 leaves diameter purely pressure/tilt-driven.
     */
    val velocityToSize: Float = 0f,
    /** Canvas-anchored procedural paper grain / tooth amount (0..1). */
    val grainAmount: Float = 0f,
    /** Watercolor / marker edge pigment pooling intensity (0..1). */
    val wetEdge: Float = 0f,
    /** When true, automatically fills the interior polygon enclosed by each drawn stroke. */
    val fillStroke: Boolean = false,
) {
    /** Effective diameter for a given normalized pressure (0..1). */
    fun diameterForPressure(pressure: Float): Float {
        if (!pressureToSize) return sizePx
        val p = pressure.coerceIn(0f, 1f)
        return minSizePx + (sizePx - minSizePx) * p
    }

    /**
     * Effective diameter modulated by both stylus pressure and stroke speed (px/ms).
     * When [velocityToSize] is 0, matches [diameterForPressure] exactly.
     */
    fun diameterForDynamics(pressure: Float, speedPxPerMs: Float): Float {
        val base = diameterForPressure(pressure)
        val v = velocityToSize.coerceIn(-1f, 1f)
        if (v == 0f || speedPxPerMs <= 0f) return base
        val speedNorm = (speedPxPerMs / 2.5f).coerceIn(0f, 1f)
        val velFactor = (1f + v * speedNorm * 0.65f).coerceIn(0.25f, 1.85f)
        return (base * velFactor).coerceAtLeast(0.5f)
    }

    /**
     * Per-dab coverage written into the stroke scratch buffer. This intentionally does
     * NOT include the brush's overall [opacity] — that is applied a single time when the
     * finished stroke is composited onto the cel, which is what prevents overlapping
     * dabs from darkening. Pressure may still modulate per-dab flow when enabled.
     */
    fun flowForPressure(pressure: Float): Float {
        val base = flow
        return if (pressureToOpacity) base * pressure.coerceIn(0f, 1f) else base
    }
}

enum class BrushKind { ROUND, PENCIL, INK, AIRBRUSH, ERASER, MARKER }

object DefaultBrushes {
    val pencil = Brush(
        "pencil", "Pencil", BrushKind.PENCIL,
        sizePx = 6f, hardness = 0.95f, spacing = 0.05f,
        velocityToSize = -0.15f, grainAmount = 0.42f,
    )
    val ink = Brush(
        "ink", "Ink Pen", BrushKind.INK,
        sizePx = 14f, hardness = 0.9f, spacing = 0.04f,
        velocityToSize = -0.30f,
    )
    val round = Brush("round", "Round", BrushKind.ROUND, sizePx = 32f, hardness = 0.6f)
    val airbrush = Brush(
        "airbrush", "Airbrush", BrushKind.AIRBRUSH,
        sizePx = 64f, hardness = 0.15f, flow = 0.10f, spacing = 0.04f,
        pressureToOpacity = true, buildUp = true,
    )
    val marker = Brush(
        "marker", "Marker", BrushKind.MARKER,
        sizePx = 40f, hardness = 0.7f, opacity = 0.85f,
        grainAmount = 0.12f, wetEdge = 0.22f,
    )
    val lassoFill = Brush(
        "lasso_fill", "Lasso Fill", BrushKind.INK,
        sizePx = 6f, minSizePx = 2f, hardness = 0.95f, spacing = 0.04f,
        pressureToSize = false, fillStroke = true,
    )
    val eraser = Brush("eraser", "Eraser", BrushKind.ERASER, sizePx = 40f, hardness = 0.8f)

    val all = listOf(pencil, ink, round, airbrush, marker, lassoFill, eraser)
}
