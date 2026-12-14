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
 * Native Compose vector glyphs matching the thin luminous white SVG icon language
 * from the original v0.4.0 Glass Horizon `ICONS` table (`web/index.html`).
 */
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
                // Paintbrush: handle + ferrule + curved bristle tip
                drawLine(tint, pt(4f, 19f), pt(11f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(9f, 6.5f), pt(14f, 11.5f), strokeWidth = sw, cap = StrokeCap.Round)
                val tip = Path().apply {
                    moveTo(w * 14.5f / 24f, h * 4.5f / 24f)
                    cubicTo(
                        w * 17.5f / 24f, h * 3.8f / 24f,
                        w * 20.2f / 24f, h * 7.2f / 24f,
                        w * 17.9f / 24f, h * 10.5f / 24f,
                    )
                    lineTo(w * 14.9f / 24f, h * 7.5f / 24f)
                    close()
                }
                drawPath(tip, soft, style = stroke)
                drawCircle(tint, radius = w * 0.07f, center = pt(4.5f, 19f))
            }

            BetaNode.LINE -> {
                // S-curve with anchor dots
                val curve = Path().apply {
                    moveTo(w * 4f / 24f, h * 16f / 24f)
                    cubicTo(
                        w * 8f / 24f, h * 16f / 24f,
                        w * 9f / 24f, h * 7f / 24f,
                        w * 13f / 24f, h * 7f / 24f,
                    )
                    cubicTo(
                        w * 16f / 24f, h * 7f / 24f,
                        w * 17f / 24f, h * 13f / 24f,
                        w * 20f / 24f, h * 13f / 24f,
                    )
                }
                drawPath(curve, tint, style = stroke)
                drawCircle(tint, radius = w * 0.068f, center = pt(4f, 16f))
                drawCircle(tint, radius = w * 0.068f, center = pt(20f, 13f))
            }

            BetaNode.COLOR -> {
                // Artist palette ring + 3 pigment dots
                drawCircle(tint, radius = w * 8.4f / 24f, center = pt(12f, 12f), style = stroke)
                drawCircle(tint, radius = w * 1.4f / 24f, center = pt(7.8f, 11.5f))
                drawCircle(tint, radius = w * 1.4f / 24f, center = pt(11.2f, 7.8f))
                drawCircle(tint, radius = w * 1.4f / 24f, center = pt(15.6f, 9.6f))
                drawCircle(soft, radius = w * 1.6f / 24f, center = pt(15.2f, 15.2f), style = stroke)
            }

            BetaNode.FX -> {
                // 4-point star flare
                val star = Path().apply {
                    moveTo(w * 12f / 24f, h * 3.5f / 24f)
                    lineTo(w * 14.1f / 24f, h * 9.5f / 24f)
                    lineTo(w * 20.5f / 24f, h * 11.5f / 24f)
                    lineTo(w * 14.5f / 24f, h * 14.2f / 24f)
                    lineTo(w * 12f / 24f, h * 20.5f / 24f)
                    lineTo(w * 9.5f / 24f, h * 14.2f / 24f)
                    lineTo(w * 3.5f / 24f, h * 11.5f / 24f)
                    lineTo(w * 9.9f / 24f, h * 9.5f / 24f)
                    close()
                }
                drawPath(star, tint, style = stroke)
                drawCircle(tint, radius = w * 1.3f / 24f, center = pt(12f, 12f))
            }

            BetaNode.THEMES -> {
                // Split orb with luminous core
                drawCircle(tint, radius = w * 8.5f / 24f, center = pt(12f, 12f), style = stroke)
                drawArc(
                    color = soft,
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = pt(3.5f, 3.5f),
                    size = Size(w * 17f / 24f, h * 17f / 24f),
                )
                drawCircle(tint, radius = w * 2.3f / 24f, center = pt(12f, 12f), style = stroke)
            }

            BetaNode.STUDIO -> {
                // Concentric optical rings
                drawCircle(tint, radius = w * 8.5f / 24f, center = pt(12f, 12f), style = stroke)
                drawCircle(soft, radius = w * 3.4f / 24f, center = pt(12f, 12f), style = stroke)
                drawCircle(tint, radius = w * 1.1f / 24f, center = pt(12f, 12f))
            }

            BetaNode.GALLERY -> {
                // Overlapping canvas cards
                drawRoundRect(
                    color = tint,
                    topLeft = pt(3.5f, 5.5f),
                    size = Size(w * 11f / 24f, h * 9f / 24f),
                    cornerRadius = CornerRadius(w * 1.6f / 24f),
                    style = stroke,
                )
                drawRoundRect(
                    color = soft,
                    topLeft = pt(9.5f, 9.5f),
                    size = Size(w * 11f / 24f, h * 9f / 24f),
                    cornerRadius = CornerRadius(w * 1.6f / 24f),
                    style = stroke,
                )
            }

            BetaNode.FRAMES -> {
                // Filmstrip frame
                drawRoundRect(
                    color = tint,
                    topLeft = pt(3.5f, 6f),
                    size = Size(w * 17f / 24f, h * 12f / 24f),
                    cornerRadius = CornerRadius(w * 2f / 24f),
                    style = stroke,
                )
                drawLine(tint, pt(8f, 6f), pt(8f, 18f), strokeWidth = sw)
                drawLine(tint, pt(16f, 6f), pt(16f, 18f), strokeWidth = sw)
                drawLine(soft, pt(3.5f, 12f), pt(20.5f, 12f), strokeWidth = sw * 0.85f)
            }

            BetaNode.LAYERS -> {
                // Stacked diamonds
                val top = Path().apply {
                    moveTo(w * 12f / 24f, h * 4f / 24f)
                    lineTo(w * 20f / 24f, h * 8f / 24f)
                    lineTo(w * 12f / 24f, h * 12f / 24f)
                    lineTo(w * 4f / 24f, h * 8f / 24f)
                    close()
                }
                drawPath(top, tint, style = stroke)
                val mid = Path().apply {
                    moveTo(w * 4f / 24f, h * 12f / 24f)
                    lineTo(w * 12f / 24f, h * 16f / 24f)
                    lineTo(w * 20f / 24f, h * 12f / 24f)
                }
                drawPath(mid, soft, style = stroke)
                val bot = Path().apply {
                    moveTo(w * 4f / 24f, h * 16f / 24f)
                    lineTo(w * 12f / 24f, h * 20f / 24f)
                    lineTo(w * 20f / 24f, h * 16f / 24f)
                }
                drawPath(bot, soft, style = stroke)
            }

            BetaNode.SELECT -> {
                // Dashed selection marquee with corner nubs
                val dashed = Stroke(
                    width = sw,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(sw * 2.2f, sw * 1.6f)),
                )
                drawRoundRect(
                    color = tint,
                    topLeft = pt(4.5f, 5.5f),
                    size = Size(w * 15f / 24f, h * 13f / 24f),
                    cornerRadius = CornerRadius(w * 1.4f / 24f),
                    style = dashed,
                )
                listOf(pt(4.5f, 5.5f), pt(19.5f, 5.5f), pt(4.5f, 18.5f), pt(19.5f, 18.5f)).forEach {
                    drawCircle(tint, radius = w * 1.2f / 24f, center = it)
                }
            }

            BetaNode.REPORT -> {
                // Actions crosshair / compass
                drawLine(tint, pt(12f, 3f), pt(12f, 6.5f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(12f, 17.5f), pt(12f, 21f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(3f, 12f), pt(6.5f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, pt(17.5f, 12f), pt(21f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 3.4f / 24f, center = pt(12f, 12f), style = stroke)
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

        // Four inward-pointing brackets around a soft center dot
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
