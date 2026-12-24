package com.inkframe.feature.canvas

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkframe.core.model.Brush
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.RgbaColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Radial Pop-up Palette ring of recent colours (outer ring) and brushes (inner ring)
 * centered at the pen/pointer position. Tapping a colour or brush selects it; tapping
 * outside or the center swatch dismisses.
 */
@Composable
internal fun PopupPaletteOverlay(
    anchorPx: Offset,
    maxWidth: Dp,
    maxHeight: Dp,
    palette: BetaPalette,
    currentColor: RgbaColor,
    currentBrushId: String,
    recentColors: List<RgbaColor>,
    onSelectColor: (RgbaColor) -> Unit,
    onSelectBrush: (Brush) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val outerRadiusDp = 104.dp
    val innerRadiusDp = 58.dp
    val outerRadiusPx = with(density) { outerRadiusDp.toPx() }
    val innerRadiusPx = with(density) { innerRadiusDp.toPx() }
    val clampMarginPx = with(density) { (outerRadiusDp + 24.dp).toPx() }
    val maxWPx = with(density) { maxWidth.toPx() }
    val maxHPx = with(density) { maxHeight.toPx() }

    val cx = anchorPx.x.coerceIn(clampMarginPx, (maxWPx - clampMarginPx).coerceAtLeast(clampMarginPx))
    val cy = anchorPx.y.coerceIn(clampMarginPx, (maxHPx - clampMarginPx).coerceAtLeast(clampMarginPx))

    val openScale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium),
        label = "popup-palette-open",
    )

    val colors = remember(recentColors) {
        (recentColors.map { it.toArgb() } + betaSwatches)
            .distinct()
            .take(8)
            .map { RgbaColor.fromArgb(it) }
    }
    val brushes = remember { DefaultBrushes.all.take(6) }

    // Full-screen tap-to-dismiss scrim (barely tinted so the artwork stays visible)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x28000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
    ) {
        // Frosted ring backdrop centered at the pen
        val backdropSize = outerRadiusDp * 2 + 46.dp
        val backdropHalfPx = with(density) { (backdropSize / 2).toPx() }
        Box(
            modifier = Modifier
                .offset { IntOffset((cx - backdropHalfPx).roundToInt(), (cy - backdropHalfPx).roundToInt()) }
                .size(backdropSize)
                .scale(openScale)
                .alpha(0.96f)
                .shadow(24.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(
                    UiBrush.radialGradient(
                        listOf(Color(0xAA16061C), Color(0xCC0C0412), Color(0x99120618)),
                    ),
                )
                .border(
                    1.2.dp,
                    UiBrush.sweepGradient(
                        listOf(Color(0x884DF3FF), palette.stroke, Color(0x88FF5CA8), Color(0x884DF3FF)),
                    ),
                    CircleShape,
                ),
        )

        // Outer ring: recent colours
        val colorNodePx = with(density) { 16.dp.toPx() }
        colors.forEachIndexed { i, rgba ->
            val angle = (-PI / 2.0) + (2.0 * PI * i / colors.size.coerceAtLeast(1))
            val x = cx + (outerRadiusPx * openScale * cos(angle)).toFloat() - colorNodePx
            val y = cy + (outerRadiusPx * openScale * sin(angle)).toFloat() - colorNodePx
            val selected = (currentColor.toArgb() and 0xFFFFFF) == (rgba.toArgb() and 0xFFFFFF)
            Box(
                modifier = Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .size(32.dp)
                    .shadow(8.dp, CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(Color(rgba.toArgb()))
                    .border(
                        width = if (selected) 2.6.dp else 1.2.dp,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.55f),
                        shape = CircleShape,
                    )
                    .clickable {
                        onSelectColor(rgba)
                        onDismiss()
                    },
            )
        }

        // Inner ring: brushes
        val brushNodePx = with(density) { 19.dp.toPx() }
        brushes.forEachIndexed { i, b ->
            val angle = (-PI / 2.0) + (2.0 * PI * i / brushes.size.coerceAtLeast(1))
            val x = cx + (innerRadiusPx * openScale * cos(angle)).toFloat() - brushNodePx
            val y = cy + (innerRadiusPx * openScale * sin(angle)).toFloat() - brushNodePx
            val selected = currentBrushId == b.id
            Box(
                modifier = Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (selected) Color(0x554DF3FF) else Color(0x40FFFFFF))
                    .border(
                        width = if (selected) 1.8.dp else 0.9.dp,
                        color = if (selected) Color(0xFF4DF3FF) else palette.rim.copy(alpha = 0.6f),
                        shape = CircleShape,
                    )
                    .clickable {
                        onSelectBrush(b)
                        onDismiss()
                    },
                contentAlignment = Alignment.Center,
            ) {
                GlassActionVectorIcon(
                    kind = brushIconKind(b.id),
                    size = 18.dp,
                    tint = Color.White,
                )
            }
        }

        // Center puck: active colour preview & close
        val centerHalfPx = with(density) { 20.dp.toPx() }
        Box(
            modifier = Modifier
                .offset { IntOffset((cx - centerHalfPx).roundToInt(), (cy - centerHalfPx).roundToInt()) }
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(currentColor.toArgb()))
                .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "✕",
                color = if (currentColor.r * 0.299f + currentColor.g * 0.587f + currentColor.b * 0.114f > 0.55f) {
                    Color.Black
                } else {
                    Color.White
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}
