package com.inkframe.feature.canvas

import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A rectangle in workspace pixels, independent of the Android surface dimensions. */
internal data class PaperArea(val cx: Float, val cy: Float, val width: Float, val height: Float) {
    val left get() = cx - width / 2f
    val top get() = cy - height / 2f
    val right get() = cx + width / 2f
    val bottom get() = cy + height / 2f

    fun fit(w: Float, h: Float, circular: Boolean): ViewportTransform {
        val scale = if (circular) minOf(width, height) / minOf(w, h)
            else minOf(width / w, height / h)
        return ViewportTransform(scale, 0f, cx - w * scale / 2f, cy - h * scale / 2f)
    }
}

/** Preserve the artwork under the workspace midpoint on resize or shape change. */
internal fun ViewportTransform.reframe(
    before: PaperArea, after: PaperArea, w: Float, h: Float,
    wasCircular: Boolean, circular: Boolean,
): ViewportTransform {
    val k = after.fit(w, h, circular).scale / before.fit(w, h, wasCircular).scale
    return preCompose(k, 0f, after.cx - k * before.cx, after.cy - k * before.cy)
}

/** Keep the timeline clear of the commands, scrub rail and default radial tool columns.
 * Values in dp until converted to the physical pixel coordinates used for rendering. */
internal fun frameLimits(
    width: Float, height: Float, start: Float, end: Float, zen: Boolean, density: Float,
): PaperArea {
    val last = WorkspaceLayout.home(width, height, right = false, index = 5, count = 6)
    val gutter = if (zen) 12f else minOf(last.x + 46f, ((width - 148f) / 2f).coerceAtLeast(14f))
    val bottom = end.coerceIn(1f, height.coerceAtLeast(1f))
    val top = start.coerceIn(0f, bottom - 1f)
    return PaperArea(width * .5f, (top + bottom) * .5f,
        (width - 2f * gutter).coerceAtLeast(1f), bottom - top).pixels(density)
}

internal fun PaperArea.pixels(density: Float) =
    PaperArea(cx * density, cy * density, width * density, height * density)

/** Preserve the existing 120-frame window on large boards. Page smaller boards
 * rather than squeezing 120 overlapping hit targets onto a zoomed-out sheet. */
internal fun frameCapacity(width: Float, height: Float, circular: Boolean): Int {
    val length = if (circular) orbitLength(width, height) else 2f * (width + height)
    return (length / 30f).toInt().coerceIn(4, 120)
}

internal data class PaperProjection(
    val paper: PaperArea, val board: PaperArea, val zoom: Float, val pinned: Boolean,
)

/** The GL transform is unconstrained by the perimeter. Only frame controls stop at the edges. */
internal fun projectPaper(
    view: ViewportTransform, area: PaperArea, safe: PaperArea, w: Float, h: Float,
    circular: Boolean, density: Float,
): PaperProjection {
    val center = view.canvasToView(Vec2(w / 2f, h / 2f))
    val zoom = view.scale / area.fit(w, h, circular).scale
    val diameter = minOf(w, h) * view.scale
    val paper = PaperArea(center.x, center.y,
        if (circular) diameter else abs(view.ax) * w + abs(view.ay) * h,
        if (circular) diameter else abs(view.ax) * h + abs(view.ay) * w)
    val gap = 28f * density
    // A side grip can add space around the fitted sheet. Never clip rotated artwork to it.
    val desiredW = (if (circular) diameter else maxOf(paper.width, area.width * zoom)) + gap
    val desiredH = (if (circular) diameter else maxOf(paper.height, area.height * zoom)) + gap
    val minimum = 148f * density
    // Clamp each edge independently, leaving the opposite edge free until it too docks.
    fun axis(c: Float, extent: Float, midpoint: Float, room: Float): Pair<Float, Float> {
        val floor = minOf(minimum, room)
        val lo = midpoint - room / 2
        val hi = midpoint + room / 2
        val half = maxOf(extent, floor) / 2
        if (room <= floor) return midpoint to room
        val a = (c - half).coerceIn(lo, hi - floor)
        val b = (c + half).coerceIn(lo + floor, hi)
        return (a + b) / 2 to b - a
    }
    val (x, width) = axis(center.x, desiredW, safe.cx, safe.width)
    val (y, height) = axis(center.y, desiredH, safe.cy, safe.height)
    val board = PaperArea(x, y, width, height)
    val pinned = abs(board.cx - center.x) > .5f || abs(board.cy - center.y) > .5f ||
        abs(board.width - desiredW) > .5f || abs(board.height - desiredH) > .5f
    return PaperProjection(paper, board, zoom, pinned)
}

/** Follow the circle until an edge docks. Continue along straight runs between two
 * semicircles so the markers reach the long edges without stretching the artwork. */
internal fun orbitLength(w: Float, h: Float) = PI.toFloat() * minOf(w, h) + 2f * abs(w - h)

internal fun dockedOrbitPoint(index: Int, count: Int, width: Float, height: Float): Vec2 {
    val wide = width >= height
    val w = maxOf(width, height)
    val h = minOf(width, height)
    val r = h / 2f
    val run = w - h
    val arc = PI.toFloat() * r
    val length = orbitLength(w, h)
    val fraction = (index + .5f) / count.coerceAtLeast(1)
    // Walk clockwise from twelve o'clock, rotating the track for portrait windows.
    val d = ((fraction + if (wide) 0f else .75f) * length + run / 2f) % length
    fun point(x: Float, y: Float) = if (wide) Vec2(x, y) else Vec2(h - y, x)
    return when {
        d < run -> point(r + d, 0f)
        d < run + arc -> {
            val a = (d - run) / r
            point(w - r + r * sin(a), r - r * cos(a))
        }
        d < 2f * run + arc -> point(w - r - (d - run - arc), h)
        else -> {
            val a = (d - 2f * run - arc) / r
            point(r - r * sin(a), r + r * cos(a))
        }
    }
}
