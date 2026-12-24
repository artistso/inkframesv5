package com.inkframe.feature.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.inkframe.core.common.GuideKind
import com.inkframe.core.common.Guides
import com.inkframe.core.common.SelectionMask
import com.inkframe.core.common.Vec2

/**
 * Visual-only canvas overlays (drawing guides, selection boundary). They register
 * no pointer handlers, so the studio touch-capture layer underneath keeps sole
 * ownership of input. Coordinates arrive in canvas pixels and are mapped through
 * the live canvas→view affine (ax, ay, bx, by) from [StudioState].
 */

@Composable
internal fun GuidesOverlay(
    kind: GuideKind,
    canvasWidthPx: Int,
    canvasHeightPx: Int,
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val segments = remember(kind, canvasWidthPx, canvasHeightPx) {
        val w = canvasWidthPx.coerceAtLeast(1)
        val h = canvasHeightPx.coerceAtLeast(1)
        val shortSide = minOf(w, h).toFloat()
        val spacing = (shortSide / 10f).toInt().coerceAtLeast(16)
        val center = Vec2(w * 0.5f, h * 0.5f)
        when (kind) {
            GuideKind.NONE -> emptyList()
            GuideKind.SQUARE -> Guides.squareGrid(w, h, spacing)
            GuideKind.ISOMETRIC -> Guides.isometric(w, h, spacing)
            GuideKind.PERSPECTIVE -> {
                val fan = Guides.perspectiveFan(center, w, h, count = 17)
                val horizon = Guides.clipSegmentToRect(
                    Vec2(0f, center.y), Vec2(w.toFloat(), center.y), w.toFloat(), h.toFloat(),
                )
                if (horizon != null) fan + horizon else fan
            }
            GuideKind.FISHEYE -> {
                val radii = (1..5).map { it * shortSide / 12f }
                Guides.fisheyeSpokes(center, radii, spokeCount = 12)
            }
        }
    }
    val arcs = remember(kind, canvasWidthPx, canvasHeightPx) {
        if (kind != GuideKind.FISHEYE) {
            emptyList()
        } else {
            val w = canvasWidthPx.coerceAtLeast(1)
            val h = canvasHeightPx.coerceAtLeast(1)
            val shortSide = minOf(w, h).toFloat()
            val center = Vec2(w * 0.5f, h * 0.5f)
            Guides.fisheyeArcs(center, (1..5).map { it * shortSide / 12f })
        }
    }
    if (segments.isEmpty() && arcs.isEmpty()) return
    val lineColor = color.copy(alpha = 0.5f)
    Canvas(modifier) {
        fun toOffset(p: Vec2) = Offset(ax * p.x - ay * p.y + bx, ay * p.x + ax * p.y + by)
        val stroke = 1.dp.toPx()
        for (seg in segments) {
            drawLine(lineColor, toOffset(seg.a), toOffset(seg.b), strokeWidth = stroke)
        }
        for (arc in arcs) {
            for (i in 1 until arc.size) {
                drawLine(lineColor, toOffset(arc[i - 1]), toOffset(arc[i]), strokeWidth = stroke)
            }
        }
    }
}

/** Marching-ants style boundary of the active selection (alpha >= 128 edge pixels). */
@Composable
internal fun SelectionOverlay(
    mask: SelectionMask,
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val boundary = remember(mask) { selectionBoundary(mask) }
    if (boundary.isEmpty()) return
    Canvas(modifier) {
        val offsets = ArrayList<Offset>(boundary.size)
        for (p in boundary) {
            offsets.add(Offset(ax * p.x - ay * p.y + bx, ay * p.x + ax * p.y + by))
        }
        drawPoints(
            points = offsets,
            pointMode = PointMode.Points,
            color = color.copy(alpha = 0.9f),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Square,
        )
    }
}

/** Canvas-space edge pixels of [mask]: selected (>=128) with an unselected/off-canvas neighbour. */
private fun selectionBoundary(mask: SelectionMask): List<Vec2> {
    val w = mask.width
    val h = mask.height
    val out = ArrayList<Vec2>()
    fun selected(x: Int, y: Int): Boolean =
        x in 0 until w && y in 0 until h && (mask.alpha[y * w + x].toInt() and 0xFF) >= 128
    for (y in 0 until h) {
        val base = y * w
        for (x in 0 until w) {
            if ((mask.alpha[base + x].toInt() and 0xFF) < 128) continue
            if (!selected(x - 1, y) || !selected(x + 1, y) || !selected(x, y - 1) || !selected(x, y + 1)) {
                out.add(Vec2(x + 0.5f, y + 0.5f))
            }
        }
    }
    return out
}
