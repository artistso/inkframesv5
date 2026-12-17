package com.inkframe.feature.canvas

import kotlin.math.min

/** All measurements in dp. Reserve the same paper area while switching tool groups. */
internal class WorkspaceLayout(
    width: Float, height: Float, aspect: Float,
    focus: Boolean, timeline: Boolean, widthDelta: Float = 0f, heightDelta: Float = 0f,
) {
    val sides = (width >= 720f && width >= height * .95f) || (width >= 540f && width >= height * 1.4f)
    val orbitAvailable = sides && height >= 620f && width >= 840f
    val compact = height < 500f
    val shelfHeight = if (sides || focus) 0f else 74f
    val railY = height - shelfHeight - 60f
    private val header = when {
        focus -> 12f
        compact -> 72f
        else -> 140f
    }
    private val footer = if (focus) 12f else shelfHeight + (if (timeline) 64f else 0f) +
        (if (compact) 18f else 54f)
    private val gutter = when {
        focus -> 8f
        sides -> 104f
        else -> 18f
    }
    private val maxW = (width - 2 * gutter - 28f).coerceAtLeast(1f)
    private val maxH = (height - header - footer - 28f).coerceAtLeast(1f)
    private val base = min(maxW, maxH * aspect)
    val fitted = StageSize(base, base / aspect)
    val limits = StageLimits(
        StageSize(min(120f, base), min(120f, base / aspect)), StageSize(maxW, maxH),
    )
    val stage = limits.clamp(StageSize(base + widthDelta, base / aspect + heightDelta))
    val paperW get() = stage.width
    val paperH get() = stage.height
    val top = header + (maxH - paperH) / 2f
}

internal fun snapToEdge(value: Float, low: Float, high: Float, distance: Float): Float {
    val end = high.coerceAtLeast(low)
    return when {
        value - low <= distance -> low
        end - value <= distance -> end
        else -> value
    }
}
