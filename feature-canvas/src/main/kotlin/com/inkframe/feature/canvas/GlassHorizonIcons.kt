package com.inkframe.feature.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Complete custom thin-line vector icon vocabulary for every primary node and every
 * golden-ratio spiral child puck — eliminating generic 2-letter placeholder initials.
 */
internal enum class ActionIconKind {
    BRUSH_PENCIL,
    BRUSH_INK,
    BRUSH_ROUND,
    BRUSH_AIRBRUSH,
    BRUSH_MARKER,
    BRUSH_ERASER,
    BRUSH_LAB,
    SIZE_RING,
    PLUS,
    MINUS,
    OPACITY_DROP,
    ONION_SKIN,
    CLEAR_SWEEP,
    UNDO,
    REDO,
    TIMELINE_RAIL,
    PLAY,
    PAUSE,
    DUPLICATE,
    COPY,
    PASTE,
    DELETE,
    LOOP,
    HOLD_CLOCK,
    TWOS,
    REVERSE,
    PING_PONG,
    RINGS_TOGGLE,
    LAYER_STACK,
    LAYER_CYCLE,
    EYE_OPEN,
    EYE_CLOSED,
    LOCK_CLOSED,
    LOCK_OPEN,
    BLEND_RINGS,
    MERGE_DOWN,
    COLOR_WHEEL,
    FILL_DROP,
    EYEDROPPER,
    TRANSFORM_GIZMO,
    STAGE_FRAME,
    ROTATE_LEFT,
    ROTATE_RIGHT,
    ROTATE_ZERO,
    FLIP_H,
    FLIP_V,
    CHECKER,
    CIRCLE_PORTAL,
    FIT_VIEW,
    ZOOM_100,
    PROJECTS,
    OPEN_FOLDER,
    SAVE_ARCHIVE,
    EXPORT_GIF,
    EXPORT_VIDEO,
    EXPORT_PNG,
    REPORT_PULSE,
    ZEN_EYE,
    RESET_SPIRAL,
    HELP,
    INFO,
    SELECTION,
    SYMMETRY,
    GUIDES,
    QUICKSHAPE,
    ADJUST_CURVES,
}

internal fun brushIconKind(brushId: String): ActionIconKind = when (brushId) {
    "pencil" -> ActionIconKind.BRUSH_PENCIL
    "ink" -> ActionIconKind.BRUSH_INK
    "round" -> ActionIconKind.BRUSH_ROUND
    "airbrush" -> ActionIconKind.BRUSH_AIRBRUSH
    "marker" -> ActionIconKind.BRUSH_MARKER
    "eraser" -> ActionIconKind.BRUSH_ERASER
    else -> ActionIconKind.BRUSH_ROUND
}

@Composable
internal fun GlassNodeVectorIcon(
    node: BetaNode,
    size: Dp = 26.dp,
    tint: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.072f).coerceAtLeast(1.6f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val soft = tint.copy(alpha = 0.52f)
        fun pt(x: Float, y: Float) = Offset(w * (x / 24f), h * (y / 24f))

        when (node) {
            BetaNode.TOOLS -> {
                drawLine(tint, pt(4f, 19f), pt(11f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(9f, 6.5f), pt(14f, 11.5f), strokeWidth = sw, cap = StrokeCap.Round)
                val tip = Path().apply {
                    moveTo(w * 14.5f / 24f, h * 4.5f / 24f)
                    cubicTo(w * 17.5f / 24f, h * 3.8f / 24f, w * 20.2f / 24f, h * 7.2f / 24f, w * 17.9f / 24f, h * 10.5f / 24f)
                    lineTo(w * 14.9f / 24f, h * 7.5f / 24f)
                    close()
                }
                drawPath(tip, soft, style = stroke)
                drawCircle(tint, radius = w * 0.07f, center = pt(4.5f, 19f))
            }
            BetaNode.LINE -> {
                val curve = Path().apply {
                    moveTo(w * 4f / 24f, h * 16f / 24f)
                    cubicTo(w * 8f / 24f, h * 16f / 24f, w * 9f / 24f, h * 7f / 24f, w * 13f / 24f, h * 7f / 24f)
                    cubicTo(w * 16f / 24f, h * 7f / 24f, w * 17f / 24f, h * 13f / 24f, w * 20f / 24f, h * 13f / 24f)
                }
                drawPath(curve, tint, style = stroke)
                drawCircle(tint, radius = w * 0.068f, center = pt(4f, 16f))
                drawCircle(tint, radius = w * 0.068f, center = pt(20f, 13f))
            }
            BetaNode.COLOR -> {
                drawCircle(tint, radius = w * 8.4f / 24f, center = pt(12f, 12f), style = stroke)
                drawCircle(tint, radius = w * 1.4f / 24f, center = pt(7.8f, 11.5f))
                drawCircle(tint, radius = w * 1.4f / 24f, center = pt(11.2f, 7.8f))
                drawCircle(tint, radius = w * 1.4f / 24f, center = pt(15.6f, 9.6f))
                drawCircle(soft, radius = w * 1.6f / 24f, center = pt(15.2f, 15.2f), style = stroke)
            }
            BetaNode.FRAMES -> {
                drawRoundRect(tint, pt(3.5f, 6f), Size(w * 17f / 24f, h * 12f / 24f), CornerRadius(w * 2f / 24f), style = stroke)
                drawLine(tint, pt(8f, 6f), pt(8f, 18f), strokeWidth = sw)
                drawLine(tint, pt(16f, 6f), pt(16f, 18f), strokeWidth = sw)
                drawLine(soft, pt(3.5f, 12f), pt(20.5f, 12f), strokeWidth = sw * 0.85f)
            }
            BetaNode.LAYERS -> {
                val top = Path().apply {
                    moveTo(w * 12f / 24f, h * 4f / 24f)
                    lineTo(w * 20f / 24f, h * 8f / 24f)
                    lineTo(w * 12f / 24f, h * 12f / 24f)
                    lineTo(w * 4f / 24f, h * 8f / 24f)
                    close()
                }
                drawPath(top, tint, style = stroke)
                val mid = Path().apply {
                    moveTo(w * 4f / 24f, h * 12f / 24f); lineTo(w * 12f / 24f, h * 16f / 24f); lineTo(w * 20f / 24f, h * 12f / 24f)
                }
                drawPath(mid, soft, style = stroke)
                val bot = Path().apply {
                    moveTo(w * 4f / 24f, h * 16f / 24f); lineTo(w * 12f / 24f, h * 20f / 24f); lineTo(w * 20f / 24f, h * 16f / 24f)
                }
                drawPath(bot, soft, style = stroke)
            }
            BetaNode.ACTIONS -> {
                // Transform / Actions precision compass + bounding nubs
                val dashed = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(sw * 2.2f, sw * 1.6f)))
                drawRoundRect(tint, pt(5f, 5f), Size(w * 14f / 24f, h * 14f / 24f), CornerRadius(w * 1.6f / 24f), style = dashed)
                listOf(pt(5f, 5f), pt(19f, 5f), pt(5f, 19f), pt(19f, 19f)).forEach {
                    drawCircle(tint, radius = w * 1.25f / 24f, center = it)
                }
                drawCircle(soft, radius = w * 2.4f / 24f, center = pt(12f, 12f), style = stroke)
            }
            BetaNode.GALLERY -> {
                drawRoundRect(tint, pt(3.5f, 5.5f), Size(w * 11f / 24f, h * 9f / 24f), CornerRadius(w * 1.6f / 24f), style = stroke)
                drawRoundRect(soft, pt(9.5f, 9.5f), Size(w * 11f / 24f, h * 9f / 24f), CornerRadius(w * 1.6f / 24f), style = stroke)
            }
            BetaNode.STUDIO -> {
                // Nautilus golden-spiral studio emblem
                drawCircle(tint, radius = w * 8.5f / 24f, center = pt(12f, 12f), style = stroke)
                drawCircle(soft, radius = w * 4.2f / 24f, center = pt(13.2f, 12f), style = stroke)
                drawCircle(tint, radius = w * 1.3f / 24f, center = pt(13.8f, 12f))
            }
        }
    }
}

/**
 * Custom thin-line vector icon drawn inside every golden-ratio spiral child puck.
 */
@Composable
internal fun GlassActionVectorIcon(
    kind: ActionIconKind,
    size: Dp = 20.dp,
    tint: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.085f).coerceAtLeast(1.5f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val soft = tint.copy(alpha = 0.55f)
        fun pt(x: Float, y: Float) = Offset(w * (x / 24f), h * (y / 24f))

        when (kind) {
            ActionIconKind.BRUSH_PENCIL -> {
                val p = Path().apply {
                    moveTo(pt(5f, 19f).x, pt(5f, 19f).y)
                    lineTo(pt(8.5f, 18f).x, pt(8.5f, 18f).y)
                    lineTo(pt(18.5f, 8f).x, pt(18.5f, 8f).y)
                    lineTo(pt(16f, 5.5f).x, pt(16f, 5.5f).y)
                    lineTo(pt(6f, 15.5f).x, pt(6f, 15.5f).y)
                    close()
                }
                drawPath(p, tint, style = stroke)
                drawLine(soft, pt(14f, 7.5f), pt(16.5f, 10f), strokeWidth = sw)
            }
            ActionIconKind.BRUSH_INK -> {
                val nib = Path().apply {
                    moveTo(pt(5f, 19f).x, pt(5f, 19f).y)
                    lineTo(pt(10f, 9f).x, pt(10f, 9f).y)
                    lineTo(pt(16.5f, 5f).x, pt(16.5f, 5f).y)
                    lineTo(pt(19f, 7.5f).x, pt(19f, 7.5f).y)
                    lineTo(pt(15f, 14f).x, pt(15f, 14f).y)
                    close()
                }
                drawPath(nib, tint, style = stroke)
                drawLine(soft, pt(5f, 19f), pt(11.5f, 12.5f), strokeWidth = sw)
                drawCircle(tint, radius = w * 1.1f / 24f, center = pt(12f, 12f))
            }
            ActionIconKind.BRUSH_ROUND -> {
                drawLine(tint, pt(5f, 19f), pt(12f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 4.2f / 24f, center = pt(15.5f, 8.5f), style = stroke)
                drawCircle(soft, radius = w * 1.8f / 24f, center = pt(15.5f, 8.5f))
            }
            ActionIconKind.BRUSH_AIRBRUSH -> {
                drawLine(tint, pt(4.5f, 18.5f), pt(11f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                listOf(pt(14.5f, 9.5f), pt(17.5f, 6.5f), pt(18.5f, 10.5f), pt(13.5f, 5.5f), pt(16f, 13f)).forEach {
                    drawCircle(tint, radius = w * 1.05f / 24f, center = it)
                }
            }
            ActionIconKind.BRUSH_MARKER -> {
                val body = Path().apply {
                    moveTo(pt(6f, 18f).x, pt(6f, 18f).y)
                    lineTo(pt(15f, 5.5f).x, pt(15f, 5.5f).y)
                    lineTo(pt(19f, 8.5f).x, pt(19f, 8.5f).y)
                    lineTo(pt(9.5f, 19f).x, pt(9.5f, 19f).y)
                    close()
                }
                drawPath(body, tint, style = stroke)
                drawLine(soft, pt(12.5f, 9f), pt(16.5f, 12f), strokeWidth = sw)
            }
            ActionIconKind.BRUSH_ERASER -> {
                val d = Path().apply {
                    moveTo(pt(12f, 4.5f).x, pt(12f, 4.5f).y)
                    lineTo(pt(19.5f, 12f).x, pt(19.5f, 12f).y)
                    lineTo(pt(12f, 19.5f).x, pt(12f, 19.5f).y)
                    lineTo(pt(4.5f, 12f).x, pt(4.5f, 12f).y)
                    close()
                }
                drawPath(d, tint, style = stroke)
                drawLine(soft, pt(8f, 15.5f), pt(15.5f, 8f), strokeWidth = sw)
            }
            ActionIconKind.BRUSH_LAB -> {
                drawLine(soft, pt(5f, 7f), pt(19f, 7f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 1.8f / 24f, center = pt(9f, 7f))
                drawLine(soft, pt(5f, 12f), pt(19f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 1.8f / 24f, center = pt(15f, 12f))
                drawLine(soft, pt(5f, 17f), pt(19f, 17f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 1.8f / 24f, center = pt(11f, 17f))
            }
            ActionIconKind.SIZE_RING -> {
                drawCircle(tint, radius = w * 7.5f / 24f, center = pt(12f, 12f), style = stroke)
                drawCircle(soft, radius = w * 3.0f / 24f, center = pt(12f, 12f))
            }
            ActionIconKind.PLUS -> {
                drawLine(tint, pt(12f, 5.5f), pt(12f, 18.5f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
                drawLine(tint, pt(5.5f, 12f), pt(18.5f, 12f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
            }
            ActionIconKind.MINUS -> {
                drawLine(tint, pt(5.5f, 12f), pt(18.5f, 12f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
            }
            ActionIconKind.OPACITY_DROP -> {
                val drop = Path().apply {
                    moveTo(pt(12f, 4.5f).x, pt(12f, 4.5f).y)
                    cubicTo(pt(17.5f, 10.5f).x, pt(17.5f, 10.5f).y, pt(18f, 18.5f).x, pt(18f, 18.5f).y, pt(12f, 19.2f).x, pt(12f, 19.2f).y)
                    cubicTo(pt(6f, 18.5f).x, pt(6f, 18.5f).y, pt(6.5f, 10.5f).x, pt(6.5f, 10.5f).y, pt(12f, 4.5f).x, pt(12f, 4.5f).y)
                }
                drawPath(drop, tint, style = stroke)
                drawCircle(soft, radius = w * 2.2f / 24f, center = pt(12f, 14.5f))
            }
            ActionIconKind.ONION_SKIN -> {
                drawCircle(soft, radius = w * 5.6f / 24f, center = pt(9.2f, 12f), style = stroke)
                drawCircle(tint, radius = w * 5.6f / 24f, center = pt(14.8f, 12f), style = stroke)
            }
            ActionIconKind.CLEAR_SWEEP -> {
                drawLine(tint, pt(12f, 4f), pt(12f, 8.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(12f, 15.5f), pt(12f, 20f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(4f, 12f), pt(8.5f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(15.5f, 12f), pt(20f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(6.5f, 6.5f), pt(9.5f, 9.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(14.5f, 14.5f), pt(17.5f, 17.5f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.UNDO -> {
                drawArc(tint, startAngle = -140f, sweepAngle = 220f, useCenter = false, topLeft = pt(6f, 6f), size = Size(w * 12f / 24f, h * 12f / 24f), style = stroke)
                val arrow = Path().apply {
                    moveTo(pt(5f, 6f).x, pt(5f, 6f).y); lineTo(pt(5.5f, 11.2f).x, pt(5.5f, 11.2f).y); lineTo(pt(10.5f, 9.8f).x, pt(10.5f, 9.8f).y)
                }
                drawPath(arrow, tint, style = stroke)
            }
            ActionIconKind.REDO -> {
                drawArc(tint, startAngle = -40f, sweepAngle = -220f, useCenter = false, topLeft = pt(6f, 6f), size = Size(w * 12f / 24f, h * 12f / 24f), style = stroke)
                val arrow = Path().apply {
                    moveTo(pt(19f, 6f).x, pt(19f, 6f).y); lineTo(pt(18.5f, 11.2f).x, pt(18.5f, 11.2f).y); lineTo(pt(13.5f, 9.8f).x, pt(13.5f, 9.8f).y)
                }
                drawPath(arrow, tint, style = stroke)
            }
            ActionIconKind.TIMELINE_RAIL -> {
                drawRoundRect(tint, pt(3.5f, 8f), Size(w * 17f / 24f, h * 8f / 24f), CornerRadius(w * 3.5f / 24f), style = stroke)
                drawLine(soft, pt(9f, 8f), pt(9f, 16f), strokeWidth = sw)
                drawCircle(tint, radius = w * 2.2f / 24f, center = pt(14.5f, 12f))
            }
            ActionIconKind.PLAY -> {
                val tri = Path().apply {
                    moveTo(pt(8f, 5.5f).x, pt(8f, 5.5f).y)
                    lineTo(pt(18.5f, 12f).x, pt(18.5f, 12f).y)
                    lineTo(pt(8f, 18.5f).x, pt(8f, 18.5f).y)
                    close()
                }
                drawPath(tri, tint, style = stroke)
            }
            ActionIconKind.PAUSE -> {
                drawLine(tint, pt(8.8f, 6f), pt(8.8f, 18f), strokeWidth = sw * 1.4f, cap = StrokeCap.Round)
                drawLine(tint, pt(15.2f, 6f), pt(15.2f, 18f), strokeWidth = sw * 1.4f, cap = StrokeCap.Round)
            }
            ActionIconKind.DUPLICATE -> {
                drawRoundRect(soft, pt(5f, 5f), Size(w * 10f / 24f, h * 10f / 24f), CornerRadius(w * 1.8f / 24f), style = stroke)
                drawRoundRect(tint, pt(9f, 9f), Size(w * 10f / 24f, h * 10f / 24f), CornerRadius(w * 1.8f / 24f), style = stroke)
            }
            ActionIconKind.COPY -> {
                drawRoundRect(tint, pt(7.5f, 4.5f), Size(w * 11f / 24f, h * 13f / 24f), CornerRadius(w * 1.6f / 24f), style = stroke)
                drawLine(soft, pt(5f, 8f), pt(5f, 19.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(5f, 19.5f), pt(15f, 19.5f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.PASTE -> {
                drawRoundRect(tint, pt(5.5f, 6.5f), Size(w * 13f / 24f, h * 13f / 24f), CornerRadius(w * 1.8f / 24f), style = stroke)
                drawRoundRect(soft, pt(9f, 4f), Size(w * 6f / 24f, h * 3.2f / 24f), CornerRadius(w * 1f / 24f), style = stroke)
            }
            ActionIconKind.DELETE -> {
                drawLine(tint, pt(6.5f, 6.5f), pt(17.5f, 17.5f), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
                drawLine(tint, pt(17.5f, 6.5f), pt(6.5f, 17.5f), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
            }
            ActionIconKind.LOOP -> {
                drawCircle(tint, radius = w * 3.7f / 24f, center = pt(8.4f, 12f), style = stroke)
                drawCircle(tint, radius = w * 3.7f / 24f, center = pt(15.6f, 12f), style = stroke)
            }
            ActionIconKind.HOLD_CLOCK -> {
                drawCircle(tint, radius = w * 7.6f / 24f, center = pt(12f, 12f), style = stroke)
                drawLine(tint, pt(12f, 7.5f), pt(12f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(12f, 12f), pt(15.5f, 14f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.TWOS -> {
                drawLine(tint, pt(7f, 6.5f), pt(7f, 17.5f), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
                drawLine(tint, pt(12f, 6.5f), pt(12f, 17.5f), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
                drawCircle(soft, radius = w * 1.8f / 24f, center = pt(17f, 12f))
            }
            ActionIconKind.REVERSE -> {
                drawLine(tint, pt(5f, 9.5f), pt(19f, 9.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(5f, 9.5f), pt(8.5f, 6.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(5f, 14.5f), pt(19f, 14.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(19f, 14.5f), pt(15.5f, 17.5f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.PING_PONG -> {
                drawLine(tint, pt(5f, 12f), pt(19f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(5f, 12f), pt(8.5f, 8.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(5f, 12f), pt(8.5f, 15.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(19f, 12f), pt(15.5f, 8.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(19f, 12f), pt(15.5f, 15.5f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.RINGS_TOGGLE -> {
                val dashed = Stroke(sw, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(sw * 1.8f, sw * 1.8f)))
                drawRoundRect(tint, pt(4.5f, 6f), Size(w * 15f / 24f, h * 12f / 24f), CornerRadius(w * 2.5f / 24f), style = dashed)
            }
            ActionIconKind.LAYER_STACK -> {
                val d = Path().apply {
                    moveTo(pt(12f, 5f).x, pt(12f, 5f).y); lineTo(pt(19.5f, 9f).x, pt(19.5f, 9f).y)
                    lineTo(pt(12f, 13f).x, pt(12f, 13f).y); lineTo(pt(4.5f, 9f).x, pt(4.5f, 9f).y); close()
                }
                drawPath(d, tint, style = stroke)
                drawLine(soft, pt(5f, 14f), pt(12f, 18f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(19f, 14f), pt(12f, 18f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.LAYER_CYCLE -> {
                drawLine(tint, pt(12f, 5f), pt(12f, 19f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(8f, 9f), pt(12f, 5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(16f, 9f), pt(12f, 5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(8f, 15f), pt(12f, 19f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(16f, 15f), pt(12f, 19f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.EYE_OPEN -> {
                val eye = Path().apply {
                    moveTo(pt(3.5f, 12f).x, pt(3.5f, 12f).y)
                    cubicTo(pt(8f, 6.5f).x, pt(8f, 6.5f).y, pt(16f, 6.5f).x, pt(16f, 6.5f).y, pt(20.5f, 12f).x, pt(20.5f, 12f).y)
                    cubicTo(pt(16f, 17.5f).x, pt(16f, 17.5f).y, pt(8f, 17.5f).x, pt(8f, 17.5f).y, pt(3.5f, 12f).x, pt(3.5f, 12f).y)
                }
                drawPath(eye, tint, style = stroke)
                drawCircle(tint, radius = w * 2.2f / 24f, center = pt(12f, 12f))
            }
            ActionIconKind.EYE_CLOSED -> {
                val eye = Path().apply {
                    moveTo(pt(3.5f, 12f).x, pt(3.5f, 12f).y)
                    cubicTo(pt(8f, 16.5f).x, pt(8f, 16.5f).y, pt(16f, 16.5f).x, pt(16f, 16.5f).y, pt(20.5f, 12f).x, pt(20.5f, 12f).y)
                }
                drawPath(eye, soft, style = stroke)
                drawLine(tint, pt(5.5f, 6.5f), pt(18.5f, 17.5f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.LOCK_CLOSED -> {
                drawRoundRect(tint, pt(6f, 11f), Size(w * 12f / 24f, h * 8.5f / 24f), CornerRadius(w * 2f / 24f), style = stroke)
                drawArc(tint, startAngle = 180f, sweepAngle = 180f, useCenter = false, topLeft = pt(8.2f, 5.5f), size = Size(w * 7.6f / 24f, h * 9f / 24f), style = stroke)
            }
            ActionIconKind.LOCK_OPEN -> {
                drawRoundRect(tint, pt(6f, 11f), Size(w * 12f / 24f, h * 8.5f / 24f), CornerRadius(w * 2f / 24f), style = stroke)
                drawArc(soft, startAngle = 200f, sweepAngle = 155f, useCenter = false, topLeft = pt(8.2f, 4.8f), size = Size(w * 7.6f / 24f, h * 8.5f / 24f), style = stroke)
            }
            ActionIconKind.BLEND_RINGS -> {
                drawCircle(tint, radius = w * 4.8f / 24f, center = pt(9.5f, 10.5f), style = stroke)
                drawCircle(soft, radius = w * 4.8f / 24f, center = pt(14.5f, 13.5f), style = stroke)
            }
            ActionIconKind.MERGE_DOWN -> {
                drawLine(tint, pt(12f, 4.5f), pt(12f, 15.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(8f, 12f), pt(12f, 16f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(16f, 12f), pt(12f, 16f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(6f, 19f), pt(18f, 19f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.COLOR_WHEEL -> {
                drawCircle(tint, radius = w * 7.6f / 24f, center = pt(12f, 12f), style = stroke)
                for (i in 0 until 6) {
                    val a = i * (PI / 3.0)
                    val cx = 12f + cos(a).toFloat() * 4.5f
                    val cy = 12f + sin(a).toFloat() * 4.5f
                    drawCircle(if (i % 2 == 0) tint else soft, radius = w * 1.15f / 24f, center = pt(cx, cy))
                }
            }
            ActionIconKind.FILL_DROP -> {
                val bucket = Path().apply {
                    moveTo(pt(5.5f, 11f).x, pt(5.5f, 11f).y)
                    lineTo(pt(12f, 4.8f).x, pt(12f, 4.8f).y)
                    lineTo(pt(17.2f, 10f).x, pt(17.2f, 10f).y)
                    lineTo(pt(10.8f, 16.5f).x, pt(10.8f, 16.5f).y)
                    close()
                }
                drawPath(bucket, tint, style = stroke)
                drawCircle(tint, radius = w * 2.0f / 24f, center = pt(18.2f, 16.8f))
            }
            ActionIconKind.EYEDROPPER -> {
                drawLine(tint, pt(5.5f, 18.5f), pt(13.5f, 10.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(11.5f, 8.5f), pt(15.5f, 12.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(soft, radius = w * 2.4f / 24f, center = pt(16.8f, 7.2f), style = stroke)
            }
            ActionIconKind.TRANSFORM_GIZMO -> {
                drawRoundRect(soft, pt(6.5f, 6.5f), Size(w * 11f / 24f, h * 11f / 24f), CornerRadius(w * 1.5f / 24f), style = stroke)
                listOf(pt(6.5f, 6.5f), pt(17.5f, 6.5f), pt(6.5f, 17.5f), pt(17.5f, 17.5f)).forEach {
                    drawCircle(tint, radius = w * 1.4f / 24f, center = it)
                }
                drawLine(tint, pt(12f, 3.5f), pt(12f, 6.5f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.STAGE_FRAME -> {
                drawRoundRect(tint, pt(4.5f, 6.5f), Size(w * 15f / 24f, h * 11f / 24f), CornerRadius(w * 2.2f / 24f), style = stroke)
                drawLine(soft, pt(4.5f, 9.5f), pt(7.5f, 6.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(soft, pt(16.5f, 17.5f), pt(19.5f, 14.5f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.ROTATE_LEFT -> {
                drawArc(tint, startAngle = -60f, sweepAngle = -230f, useCenter = false, topLeft = pt(5.5f, 5.5f), size = Size(w * 13f / 24f, h * 13f / 24f), style = stroke)
                drawLine(tint, pt(7f, 6f), pt(6f, 10.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(7f, 6f), pt(11.2f, 7f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.ROTATE_RIGHT -> {
                drawArc(tint, startAngle = -120f, sweepAngle = 230f, useCenter = false, topLeft = pt(5.5f, 5.5f), size = Size(w * 13f / 24f, h * 13f / 24f), style = stroke)
                drawLine(tint, pt(17f, 6f), pt(18f, 10.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(17f, 6f), pt(12.8f, 7f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.ROTATE_ZERO -> {
                drawCircle(soft, radius = w * 6.8f / 24f, center = pt(12f, 12f), style = stroke)
                drawLine(tint, pt(12f, 4f), pt(12f, 9f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 1.4f / 24f, center = pt(12f, 12f))
            }
            ActionIconKind.FLIP_H -> {
                drawLine(soft, pt(12f, 4.5f), pt(12f, 19.5f), strokeWidth = sw, cap = StrokeCap.Round)
                val l = Path().apply { moveTo(pt(9.5f, 7.5f).x, pt(9.5f, 7.5f).y); lineTo(pt(4.5f, 12f).x, pt(4.5f, 12f).y); lineTo(pt(9.5f, 16.5f).x, pt(9.5f, 16.5f).y); close() }
                val r = Path().apply { moveTo(pt(14.5f, 7.5f).x, pt(14.5f, 7.5f).y); lineTo(pt(19.5f, 12f).x, pt(19.5f, 12f).y); lineTo(pt(14.5f, 16.5f).x, pt(14.5f, 16.5f).y); close() }
                drawPath(l, tint, style = stroke)
                drawPath(r, tint, style = stroke)
            }
            ActionIconKind.FLIP_V -> {
                drawLine(soft, pt(4.5f, 12f), pt(19.5f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                val t = Path().apply { moveTo(pt(7.5f, 9.5f).x, pt(7.5f, 9.5f).y); lineTo(pt(12f, 4.5f).x, pt(12f, 4.5f).y); lineTo(pt(16.5f, 9.5f).x, pt(16.5f, 9.5f).y); close() }
                val b = Path().apply { moveTo(pt(7.5f, 14.5f).x, pt(7.5f, 14.5f).y); lineTo(pt(12f, 19.5f).x, pt(12f, 19.5f).y); lineTo(pt(16.5f, 14.5f).x, pt(16.5f, 14.5f).y); close() }
                drawPath(t, tint, style = stroke)
                drawPath(b, tint, style = stroke)
            }
            ActionIconKind.CHECKER -> {
                drawRoundRect(tint, pt(5f, 5f), Size(w * 14f / 24f, h * 14f / 24f), CornerRadius(w * 2f / 24f), style = stroke)
                drawLine(soft, pt(12f, 5f), pt(12f, 19f), strokeWidth = sw)
                drawLine(soft, pt(5f, 12f), pt(19f, 12f), strokeWidth = sw)
            }
            ActionIconKind.CIRCLE_PORTAL -> {
                drawCircle(tint, radius = w * 7.6f / 24f, center = pt(12f, 12f), style = stroke)
                drawCircle(soft, radius = w * 4.2f / 24f, center = pt(12f, 12f), style = stroke)
            }
            ActionIconKind.FIT_VIEW -> {
                val corners = listOf(
                    listOf(pt(4.5f, 9f), pt(4.5f, 5f), pt(8.5f, 5f)),
                    listOf(pt(15.5f, 5f), pt(19.5f, 5f), pt(19.5f, 9f)),
                    listOf(pt(4.5f, 15f), pt(4.5f, 19f), pt(8.5f, 19f)),
                    listOf(pt(15.5f, 19f), pt(19.5f, 19f), pt(19.5f, 15f)),
                )
                corners.forEach { (a, b, c) ->
                    drawLine(tint, a, b, strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, b, c, strokeWidth = sw, cap = StrokeCap.Round)
                }
            }
            ActionIconKind.ZOOM_100 -> {
                drawCircle(tint, radius = w * 6.5f / 24f, center = pt(10.8f, 10.8f), style = stroke)
                drawLine(tint, pt(15.6f, 15.6f), pt(19.5f, 19.5f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
                drawLine(soft, pt(10.8f, 8.2f), pt(10.8f, 13.4f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.PROJECTS -> {
                drawRoundRect(tint, pt(4f, 6f), Size(w * 11f / 24f, h * 9f / 24f), CornerRadius(w * 1.6f / 24f), style = stroke)
                drawRoundRect(soft, pt(9f, 9.5f), Size(w * 11f / 24f, h * 9f / 24f), CornerRadius(w * 1.6f / 24f), style = stroke)
            }
            ActionIconKind.OPEN_FOLDER -> {
                val f = Path().apply {
                    moveTo(pt(4f, 7f).x, pt(4f, 7f).y)
                    lineTo(pt(9.5f, 7f).x, pt(9.5f, 7f).y)
                    lineTo(pt(11.5f, 9f).x, pt(11.5f, 9f).y)
                    lineTo(pt(20f, 9f).x, pt(20f, 9f).y)
                    lineTo(pt(20f, 18f).x, pt(20f, 18f).y)
                    lineTo(pt(4f, 18f).x, pt(4f, 18f).y)
                    close()
                }
                drawPath(f, tint, style = stroke)
            }
            ActionIconKind.SAVE_ARCHIVE -> {
                drawRoundRect(tint, pt(5f, 5f), Size(w * 14f / 24f, h * 14f / 24f), CornerRadius(w * 2f / 24f), style = stroke)
                drawLine(tint, pt(12f, 8f), pt(12f, 15.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(9f, 13f), pt(12f, 16f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(15f, 13f), pt(12f, 16f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.EXPORT_GIF -> {
                drawRoundRect(tint, pt(4f, 6.5f), Size(w * 16f / 24f, h * 11f / 24f), CornerRadius(w * 2.4f / 24f), style = stroke)
                drawArc(tint, startAngle = 30f, sweepAngle = 290f, useCenter = false, topLeft = pt(8.5f, 9f), size = Size(w * 7f / 24f, h * 6f / 24f), style = stroke)
            }
            ActionIconKind.EXPORT_VIDEO -> {
                drawRoundRect(tint, pt(3.5f, 7f), Size(w * 12.5f / 24f, h * 10f / 24f), CornerRadius(w * 2f / 24f), style = stroke)
                val lens = Path().apply {
                    moveTo(pt(16f, 10.5f).x, pt(16f, 10.5f).y); lineTo(pt(20.5f, 8f).x, pt(20.5f, 8f).y)
                    lineTo(pt(20.5f, 16f).x, pt(20.5f, 16f).y); lineTo(pt(16f, 13.5f).x, pt(16f, 13.5f).y); close()
                }
                drawPath(lens, tint, style = stroke)
            }
            ActionIconKind.EXPORT_PNG -> {
                drawRoundRect(tint, pt(4.5f, 5.5f), Size(w * 15f / 24f, h * 13f / 24f), CornerRadius(w * 2f / 24f), style = stroke)
                val mtn = Path().apply {
                    moveTo(pt(6.5f, 16f).x, pt(6.5f, 16f).y)
                    lineTo(pt(10.5f, 11.5f).x, pt(10.5f, 11.5f).y)
                    lineTo(pt(13.5f, 14.5f).x, pt(13.5f, 14.5f).y)
                    lineTo(pt(16f, 12.2f).x, pt(16f, 12.2f).y)
                    lineTo(pt(18f, 16f).x, pt(18f, 16f).y)
                }
                drawPath(mtn, soft, style = stroke)
                drawCircle(tint, radius = w * 1.3f / 24f, center = pt(15.5f, 8.8f))
            }
            ActionIconKind.REPORT_PULSE -> {
                val pulse = Path().apply {
                    moveTo(pt(3.5f, 12.5f).x, pt(3.5f, 12.5f).y)
                    lineTo(pt(8f, 12.5f).x, pt(8f, 12.5f).y)
                    lineTo(pt(10.2f, 6.5f).x, pt(10.2f, 6.5f).y)
                    lineTo(pt(13.8f, 17.5f).x, pt(13.8f, 17.5f).y)
                    lineTo(pt(16f, 12.5f).x, pt(16f, 12.5f).y)
                    lineTo(pt(20.5f, 12.5f).x, pt(20.5f, 12.5f).y)
                }
                drawPath(pulse, tint, style = stroke)
            }
            ActionIconKind.ZEN_EYE -> {
                drawCircle(tint, radius = w * 7.2f / 24f, center = pt(12f, 12f), style = stroke)
                drawCircle(soft, radius = w * 2.2f / 24f, center = pt(12f, 12f))
            }
            ActionIconKind.RESET_SPIRAL -> {
                val sp = Path().apply {
                    for (i in 0..24) {
                        val t = i / 24f
                        val ang = t * 4.4f
                        val r = (1.5f + t * 6.5f) * (w / 24f)
                        val px = w * 0.5f + cos(ang) * r
                        val py = h * 0.5f + sin(ang) * r
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                }
                drawPath(sp, tint, style = stroke)
            }
            ActionIconKind.HELP -> {
                drawArc(tint, startAngle = 195f, sweepAngle = 225f, useCenter = false, topLeft = pt(8.2f, 5.5f), size = Size(w * 7.6f / 24f, h * 6.5f / 24f), style = stroke)
                drawLine(tint, pt(12f, 12f), pt(12f, 14.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 1.15f / 24f, center = pt(12f, 18.2f))
            }
            ActionIconKind.INFO -> {
                drawCircle(tint, radius = w * 7.8f / 24f, center = pt(12f, 12f), style = stroke)
                drawLine(tint, pt(12f, 11f), pt(12f, 16.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 1.15f / 24f, center = pt(12f, 7.8f))
            }
            ActionIconKind.SELECTION -> {
                // Marquee corners around a soft-filled centre.
                drawRoundRect(soft, topLeft = pt(7f, 7f), size = Size(w * 10f / 24f, h * 10f / 24f), cornerRadius = CornerRadius(w * 1.5f / 24f))
                val c = 5.5f; val e = 10.5f
                drawLine(tint, pt(c, e), pt(c, c), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(c, c), pt(e, c), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(24f - e, c), pt(24f - c, c), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(24f - c, c), pt(24f - c, e), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(24f - c, 24f - e), pt(24f - c, 24f - c), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(24f - c, 24f - c), pt(24f - e, 24f - c), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(e, 24f - c), pt(c, 24f - c), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(c, 24f - c), pt(c, 24f - e), strokeWidth = sw, cap = StrokeCap.Round)
            }
            ActionIconKind.SYMMETRY -> {
                // Mirrored chevrons either side of a dashed centre axis.
                drawLine(tint, pt(4.5f, 7f), pt(9.5f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(9.5f, 12f), pt(4.5f, 17f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(19.5f, 7f), pt(14.5f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(14.5f, 12f), pt(19.5f, 17f), strokeWidth = sw, cap = StrokeCap.Round)
                for (y in listOf(4f, 8f, 12f, 16f, 20f)) {
                    drawCircle(soft, radius = w * 0.8f / 24f, center = pt(12f, y))
                }
            }
            ActionIconKind.GUIDES -> {
                drawRoundRect(tint, topLeft = pt(4f, 4f), size = Size(w * 16f / 24f, h * 16f / 24f), cornerRadius = CornerRadius(w * 1f / 24f), style = stroke)
                drawLine(soft, pt(9.3f, 4f), pt(9.3f, 20f), strokeWidth = sw * 0.8f)
                drawLine(soft, pt(14.7f, 4f), pt(14.7f, 20f), strokeWidth = sw * 0.8f)
                drawLine(soft, pt(4f, 9.3f), pt(20f, 9.3f), strokeWidth = sw * 0.8f)
                drawLine(soft, pt(4f, 14.7f), pt(20f, 14.7f), strokeWidth = sw * 0.8f)
            }
            ActionIconKind.QUICKSHAPE -> {
                drawCircle(tint, radius = w * 5.6f / 24f, center = pt(9.5f, 9.5f), style = stroke)
                val tri = Path().apply {
                    moveTo(pt(12.5f, 20f).x, pt(12.5f, 20f).y)
                    lineTo(pt(20f, 20f).x, pt(20f, 20f).y)
                    lineTo(pt(20f, 12.5f).x, pt(20f, 12.5f).y)
                    close()
                }
                drawPath(tri, soft, style = stroke)
            }
            ActionIconKind.ADJUST_CURVES -> {
                val curve = Path().apply {
                    moveTo(pt(4f, 19f).x, pt(4f, 19f).y)
                    cubicTo(
                        pt(8f, 19f).x, pt(8f, 19f).y,
                        pt(8f, 13f).x, pt(8f, 13f).y,
                        pt(12f, 12f).x, pt(12f, 12f).y,
                    )
                    cubicTo(
                        pt(16f, 11f).x, pt(16f, 11f).y,
                        pt(16f, 5f).x, pt(16f, 5f).y,
                        pt(20f, 5f).x, pt(20f, 5f).y,
                    )
                }
                drawPath(curve, tint, style = stroke)
                drawCircle(tint, radius = w * 1.2f / 24f, center = pt(4f, 19f))
                drawCircle(tint, radius = w * 1.2f / 24f, center = pt(12f, 12f))
                drawCircle(tint, radius = w * 1.2f / 24f, center = pt(20f, 5f))
            }
        }
    }
}

/** Collapse-all inward corners vector glyph matching `#collapseBtn` in `web/index.html`. */
@Composable
internal fun CollapseAllVectorIcon(
    size: Dp = 24.dp,
    tint: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.075f).coerceAtLeast(1.6f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(w * (x / 24f), h * (y / 24f))

        val paths = listOf(
            Path().apply { moveTo(p(4f, 9f).x, p(4f, 9f).y); lineTo(p(9f, 9f).x, p(9f, 9f).y); lineTo(p(9f, 4f).x, p(9f, 4f).y) },
            Path().apply { moveTo(p(20f, 9f).x, p(20f, 9f).y); lineTo(p(15f, 9f).x, p(15f, 9f).y); lineTo(p(15f, 4f).x, p(15f, 4f).y) },
            Path().apply { moveTo(p(4f, 15f).x, p(4f, 15f).y); lineTo(p(9f, 15f).x, p(9f, 15f).y); lineTo(p(9f, 20f).x, p(9f, 20f).y) },
            Path().apply { moveTo(p(20f, 15f).x, p(20f, 15f).y); lineTo(p(15f, 15f).x, p(15f, 15f).y); lineTo(p(15f, 20f).x, p(15f, 20f).y) },
        )
        paths.forEach { drawPath(it, tint, style = stroke) }
        drawCircle(tint.copy(alpha = 0.65f), radius = w * 1.6f / 24f, center = p(12f, 12f))
    }
}

/** Sunburst / rays helper for rail transport chevrons. */
@Composable
internal fun RailChevronIcon(
    forward: Boolean,
    size: Dp = 16.dp,
    tint: Color = Color.White,
) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.11f).coerceAtLeast(1.8f)
        val path = Path().apply {
            if (forward) {
                moveTo(w * 9f / 24f, h * 6f / 24f)
                lineTo(w * 15f / 24f, h * 12f / 24f)
                lineTo(w * 9f / 24f, h * 18f / 24f)
            } else {
                moveTo(w * 15f / 24f, h * 6f / 24f)
                lineTo(w * 9f / 24f, h * 12f / 24f)
                lineTo(w * 15f / 24f, h * 18f / 24f)
            }
        }
        drawPath(path, tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Play / Pause vector icon for the timeline rail. */
@Composable
internal fun RailPlayIcon(
    playing: Boolean,
    size: Dp = 16.dp,
    tint: Color = Color.White,
) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        if (playing) {
            drawRoundRect(tint, topLeft = Offset(w * 6.5f / 24f, h * 5f / 24f), size = Size(w * 3.8f / 24f, h * 14f / 24f), cornerRadius = CornerRadius(2f))
            drawRoundRect(tint, topLeft = Offset(w * 13.7f / 24f, h * 5f / 24f), size = Size(w * 3.8f / 24f, h * 14f / 24f), cornerRadius = CornerRadius(2f))
        } else {
            val tri = Path().apply {
                moveTo(w * 8f / 24f, h * 5f / 24f)
                lineTo(w * 19f / 24f, h * 12f / 24f)
                lineTo(w * 8f / 24f, h * 19f / 24f)
                close()
            }
            drawPath(tri, tint)
        }
    }
}
