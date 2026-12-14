package com.inkframe.feature.canvas

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class BetaNode(val label: String, val glyph: String) {
    TOOLS("TOOLS", "T"),
    LINE("LINE", "L"),
    COLOR("COLOR", "C"),
    FX("FX", "F"),
    THEMES("THEMES", "H"),
    STUDIO("STUDIO · STEVEN", "S"),
    GALLERY("GALLERY", "G"),
    FRAMES("FRAMES", "R"),
    LAYERS("LAYERS", "Y"),
    SELECT("SELECT", "E"),
    REPORT("ACTIONS", "A"),
}

internal enum class Fan { RIGHT, LEFT, UP, UP_LEFT, UP_RIGHT, LEFT_UP, LEFT_DOWN, RIGHT_DOWN }

internal data class BetaAction(
    val label: String,
    val glyph: String = label.take(1),
    val selected: Boolean = false,
    val color: Color? = null,
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

internal fun BetaNode?.toggle(node: BetaNode): BetaNode? = if (this == node) null else node

@Composable
internal fun ClosedBetaTitle(palette: BetaPalette, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "INKFRAME",
            style = TextStyle(
                brush = UiBrush.verticalGradient(listOf(Color.White, palette.rose, palette.accent)),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                letterSpacing = 4.4.sp,
                shadow = Shadow(Color(0xF02A001A), Offset(0f, 2.5f), blurRadius = 14f),
            ),
        )
        Text(
            text = "THE GLASS HORIZON",
            color = palette.dim,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.8.sp,
            style = TextStyle(shadow = Shadow(Color(0xF02A001A), Offset(0f, 1.5f), blurRadius = 9f)),
        )
    }
}

@Composable
internal fun ClosedBetaTopCluster(
    palette: BetaPalette,
    state: StudioState,
    showAllRings: Boolean,
    scrubEnabled: Boolean,
    timingOpen: Boolean,
    onFit: () -> Unit,
    onTogglePlayback: () -> Unit,
    onToggleAllRings: () -> Unit,
    onToggleScrub: () -> Unit,
    onToggleTiming: () -> Unit,
    onAdjustHold: (Int) -> Unit,
    onApplyTwos: () -> Unit,
    onReverse: () -> Unit,
    onPingPong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ClosedBetaPill(if (state.isPlaying) "PAUSE" else "PLAY", palette, selected = state.isPlaying, onClick = onTogglePlayback)
            ClosedBetaPill("FIT", palette) { onFit() }
            ClosedBetaPill("BRUSH LAB", palette) { state.showBrushSettings = true }
            ClosedBetaPill(if (showAllRings) "ALL RINGS" else "1 RING", palette, selected = showAllRings, onClick = onToggleAllRings)
            ClosedBetaPill("TIMING", palette, selected = timingOpen, onClick = onToggleTiming)
        }
        if (timingOpen) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                ClosedBetaPill("HOLD −", palette) { onAdjustHold(-1) }
                ClosedBetaPill("HOLD ${state.currentHold}", palette, selected = true) {
                    state.statusMessage = "HOLD · ${state.currentHold}"
                }
                ClosedBetaPill("HOLD +", palette) { onAdjustHold(1) }
                ClosedBetaPill("TWOS", palette, onClick = onApplyTwos)
                ClosedBetaPill("REVERSE", palette, onClick = onReverse)
                ClosedBetaPill("PING-PONG", palette, onClick = onPingPong)
            }
        }
    }
}

@Composable
internal fun ClosedBetaPill(
    text: String,
    palette: BetaPalette,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(if (selected) 36.dp else 32.dp)
            .width(if (selected) 84.dp else 74.dp)
            .shadow(12.dp, RoundedCornerShape(18.dp), clip = false)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (selected) UiBrush.linearGradient(listOf(palette.accent, palette.accentDeep))
                else UiBrush.linearGradient(listOf(Color(0x6614000E), palette.glassStrong)),
            )
            .border(1.dp, palette.rim.copy(alpha = if (selected) 0.9f else 0.55f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
    }
}

/**
 * Draggable Glass Horizon primary orb with custom vector SVG glyph, optical dark center lens,
 * spring-animated radial children, and luminous curved connector wires (`#wires` in v0.4.0).
 */
@Composable
internal fun ClosedBetaNode(
    node: BetaNode,
    palette: BetaPalette,
    open: Boolean,
    onToggle: () -> Unit,
    actions: List<BetaAction>,
    fan: Fan,
    baseX: Dp,
    baseY: Dp,
    maxWidth: Dp,
    maxHeight: Dp,
    dragOffsetPx: Offset,
    onDragOffsetChange: (Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    var liveOffsetX by remember(dragOffsetPx.x) { mutableFloatStateOf(dragOffsetPx.x) }
    var liveOffsetY by remember(dragOffsetPx.y) { mutableFloatStateOf(dragOffsetPx.y) }

    val openProgress by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "node-open-${node.name}",
    )

    val minX = with(density) { (8.dp - baseX).toPx() }
    val maxX = with(density) { (maxWidth - 66.dp - baseX).toPx() }
    val minY = with(density) { (8.dp - baseY).toPx() }
    val maxY = with(density) { (maxHeight - 72.dp - baseY).toPx() }

    // Adapt fan direction automatically when the orb is dragged near screen edges.
    val currentCenterX = with(density) { baseX.toPx() + liveOffsetX + 29.dp.toPx() }
    val currentCenterY = with(density) { baseY.toPx() + liveOffsetY + 29.dp.toPx() }
    val workspaceW = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
    val workspaceH = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
    val resolvedFan = remember(fan, currentCenterX, currentCenterY, workspaceW, workspaceH) {
        when {
            currentCenterX < workspaceW * 0.22f -> Fan.RIGHT
            currentCenterX > workspaceW * 0.78f -> Fan.LEFT
            currentCenterY > workspaceH * 0.72f -> Fan.UP
            else -> fan
        }
    }

    Box(
        modifier = modifier
            .offset(x = baseX, y = baseY)
            .offset { IntOffset(liveOffsetX.roundToInt(), liveOffsetY.roundToInt()) },
        contentAlignment = Alignment.Center,
    ) {
        // Curved luminous connector wires from parent orb center to each fanned child
        if (openProgress > 0.02f && actions.isNotEmpty()) {
            val offsets = actions.indices.map { i -> betaFanOffset(i, actions.size, resolvedFan) }
            Canvas(Modifier.size(1.dp)) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 10f), 0f)
                offsets.forEach { (dxDp, dyDp) ->
                    val end = Offset(dxDp.toPx() * openProgress, dyDp.toPx() * openProgress)
                    val mid = Offset(end.x * 0.5f - end.y * 0.14f, end.y * 0.5f + end.x * 0.14f)
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        quadraticBezierTo(mid.x, mid.y, end.x, end.y)
                    }
                    drawPath(
                        path = path,
                        color = palette.rose.copy(alpha = 0.20f * openProgress),
                        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawPath(
                        path = path,
                        color = palette.blush.copy(alpha = 0.58f * openProgress),
                        style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash),
                    )
                }
            }

            actions.forEachIndexed { index, action ->
                val target = offsets[index]
                val childScale = 0.35f + 0.65f * openProgress
                ClosedBetaKid(
                    action = action,
                    palette = palette,
                    modifier = Modifier
                        .offset(
                            x = target.first * openProgress,
                            y = target.second * openProgress,
                        )
                        .scale(childScale)
                        .alpha(openProgress.coerceIn(0f, 1f)),
                )
            }
        }

        // Primary 58dp circular glass orb — drag to reposition anywhere, tap to open/close
        val shape = CircleShape
        Box(
            modifier = Modifier
                .size(58.dp)
                .shadow(if (open || isDragging) 24.dp else 14.dp, shape, clip = false)
                .clip(shape)
                .background(
                    UiBrush.radialGradient(
                        listOf(
                            if (isDragging) palette.rose.copy(alpha = 0.42f) else palette.glassStrong,
                            palette.glassFill,
                            Color(0x5514000E),
                        ),
                    ),
                )
                .border(
                    width = if (open || isDragging) 1.5.dp else 1.dp,
                    color = if (open || isDragging) palette.rim else palette.stroke,
                    shape = shape,
                )
                .pointerInput(node, minX, maxX, minY, maxY) {
                    detectDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = {
                            isDragging = false
                            onDragOffsetChange(Offset(liveOffsetX, liveOffsetY))
                        },
                        onDragCancel = {
                            isDragging = false
                            onDragOffsetChange(Offset(liveOffsetX, liveOffsetY))
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            liveOffsetX = (liveOffsetX + dragAmount.x).coerceIn(minX, maxX)
                            liveOffsetY = (liveOffsetY + dragAmount.y).coerceIn(minY, maxY)
                        },
                    )
                }
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            // Subtle darker optical lens behind glyph for guaranteed contrast over bright paper
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(UiBrush.radialGradient(listOf(Color(0x5614000E), Color.Transparent))),
            )
            GlassNodeVectorIcon(node = node, size = 26.dp, tint = Color.White)
            if (!open) {
                Text(
                    text = node.label,
                    color = palette.dim,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.1.sp,
                    style = TextStyle(shadow = Shadow(Color(0xE0000000), Offset(0f, 1f), blurRadius = 6f)),
                    modifier = Modifier.align(Alignment.BottomCenter).offset(y = 22.dp),
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClosedBetaKid(action: BetaAction, palette: BetaPalette, modifier: Modifier = Modifier) {
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(48.dp)
            .shadow(16.dp, shape, clip = false)
            .clip(shape)
            .background(
                when {
                    action.color != null -> UiBrush.radialGradient(listOf(action.color, Color(0xAA14000E)))
                    action.selected -> UiBrush.linearGradient(listOf(palette.accent, palette.accentDeep))
                    else -> UiBrush.radialGradient(listOf(palette.glassStrong, palette.glassFill, Color(0x5514000E)))
                },
            )
            .border(if (action.selected) 2.dp else 1.dp, if (action.selected) palette.rim else palette.stroke, shape)
            .combinedClickable(
                onClick = action.onClick,
                onLongClick = action.onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (action.color != null) "" else action.glyph.uppercase(),
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
        )
        Text(
            text = action.label,
            color = palette.dim,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = .8.sp,
            style = TextStyle(shadow = Shadow(Color(0xE0000000), Offset(0f, 1f), blurRadius = 5f)),
            modifier = Modifier.align(Alignment.BottomCenter).offset(y = 20.dp),
            maxLines = 1,
        )
    }
}

/**
 * Golden-ratio radial fan matching `layoutKids()` in v0.4.0 `web/index.html` so child circles
 * spread cleanly in an organic arc without overlapping each other.
 */
internal fun betaFanOffset(index: Int, count: Int, fan: Fan): Pair<Dp, Dp> {
    val n = count.coerceAtLeast(1)
    val baseDeg = when (fan) {
        Fan.RIGHT -> 0f
        Fan.LEFT -> 180f
        Fan.UP -> -90f
        Fan.UP_LEFT -> -118f
        Fan.UP_RIGHT -> -62f
        Fan.LEFT_UP -> -150f
        Fan.LEFT_DOWN -> 150f
        Fan.RIGHT_DOWN -> 26f
    }
    val spreadRad = min(PI.toFloat() * 1.15f, 0.55f * n + 0.55f)
    val stepRad = if (n > 1) spreadRad / (n - 1) else 0f
    val need = 60f
    val minR = if (n > 1) need / (2f * sin(stepRad * 0.5f).coerceAtLeast(0.18f)) else 84f
    val radius = min(maxOf(minR, 82f), 96f + 26f * ln((n + 1).toDouble()).toFloat() * 1.618f)
    val angleRad = (baseDeg / 180f * PI.toFloat()) + (index - (n - 1) * 0.5f) * stepRad
    return (cos(angleRad) * radius).dp to (sin(angleRad) * radius).dp
}

/** Circular 52dp Collapse-All glass orb matching `#collapseBtn` in v0.4.0 `web/index.html`. */
@Composable
internal fun CollapseAllOrb(
    palette: BetaPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(52.dp)
            .shadow(18.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(UiBrush.radialGradient(listOf(palette.glassStrong, palette.glassFill, Color(0x6614000E))))
            .border(1.2.dp, palette.rim, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CollapseAllVectorIcon(size = 24.dp, tint = Color.White)
    }
}

@Composable
internal fun ClosedBetaHint(text: String, palette: BetaPalette, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xB314000E))
            .border(1.dp, palette.stroke, RoundedCornerShape(999.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}
