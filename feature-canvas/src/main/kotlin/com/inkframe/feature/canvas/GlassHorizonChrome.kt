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
import androidx.compose.foundation.layout.widthIn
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
import kotlin.math.hypot
import kotlin.math.roundToInt

internal enum class BetaNode(val label: String, val glyph: String) {
    TOOLS("TOOLS", "T"),
    LINE("LINE", "L"),
    COLOR("COLOR", "C"),
    FX("FX", "F"),
    THEMES("THEMES", "H"),
    STUDIO("STUDIO", "S"),
    GALLERY("GALLERY", "G"),
    FRAMES("FRAMES", "R"),
    LAYERS("LAYERS", "Y"),
    SELECT("SELECT", "E"),
    REPORT("ACTIONS", "A"),
}

internal enum class Fan { RIGHT, LEFT, UP, UP_LEFT, UP_RIGHT, LEFT_UP, LEFT_DOWN, RIGHT_DOWN }

internal data class BetaAction(
    val id: String = "",
    val label: String,
    val glyph: String = label.take(2),
    val selected: Boolean = false,
    val color: Color? = null,
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit,
) {
    fun stableKey(node: BetaNode, index: Int): String =
        "${node.name}_${if (id.isNotBlank()) id else "${label}_$index"}"
}

internal fun BetaNode?.toggle(node: BetaNode): BetaNode? = if (this == node) null else node

@Composable
internal fun ClosedBetaTitle(palette: BetaPalette, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(top = 14.dp),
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
                shadow = Shadow(Color(0xF02A001A), Offset(0f, 2f), blurRadius = 12f),
            ),
        )
        Text(
            text = "THE GLASS HORIZON",
            color = palette.dim,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.8.sp,
            style = TextStyle(shadow = Shadow(Color(0xF02A001A), Offset(0f, 1.5f), blurRadius = 8f)),
        )
    }
}

@Composable
internal fun ClosedBetaTopCluster(
    palette: BetaPalette,
    state: StudioState,
    rippleController: PrismaticRippleController,
    showAllRings: Boolean,
    timelineOpen: Boolean,
    timingOpen: Boolean,
    onFit: () -> Unit,
    onResetRotation: () -> Unit,
    onTogglePlayback: () -> Unit,
    onToggleAllRings: () -> Unit,
    onToggleTimeline: () -> Unit,
    onToggleTiming: () -> Unit,
    onOpenReport: () -> Unit,
    onAdjustHold: (Int) -> Unit,
    onApplyTwos: () -> Unit,
    onReverse: () -> Unit,
    onPingPong: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val rotDeg = state.rotationDegrees.roundToInt()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ClosedBetaPill("ENGINE · V2", palette, rippleController, selected = true) {}
            ClosedBetaPill("BRUSH LAB", palette, rippleController) { state.showBrushSettings = true }
            ClosedBetaPill(
                text = if (state.isPlaying) "PAUSE" else "PLAY",
                palette = palette,
                rippleController = rippleController,
                selected = state.isPlaying,
                onClick = onTogglePlayback,
            )
            ClosedBetaPill("CENTER", palette, rippleController) { onFit() }
            if (!compact) {
                ClosedBetaPill(
                    text = if (rotDeg == 0) "ROT 0°" else "${rotDeg}°",
                    palette = palette,
                    rippleController = rippleController,
                    selected = rotDeg != 0,
                    onClick = onResetRotation,
                )
            }
            ClosedBetaPill(
                text = if (showAllRings) "ALL RINGS" else "1 RING",
                palette = palette,
                rippleController = rippleController,
                selected = showAllRings,
                onClick = onToggleAllRings,
            )
            ClosedBetaPill(
                text = "SCRUB",
                palette = palette,
                rippleController = rippleController,
                selected = timelineOpen,
                onClick = onToggleTimeline,
            )
            ClosedBetaPill(
                text = "TIMING",
                palette = palette,
                rippleController = rippleController,
                selected = timingOpen,
                onClick = onToggleTiming,
            )
            if (!compact) {
                ClosedBetaPill(
                    text = "REPORT",
                    palette = palette,
                    rippleController = rippleController,
                    onClick = onOpenReport,
                )
            }
        }
        if (compact) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ClosedBetaPill(
                    text = if (rotDeg == 0) "ROT 0°" else "${rotDeg}°",
                    palette = palette,
                    rippleController = rippleController,
                    selected = rotDeg != 0,
                    onClick = onResetRotation,
                )
                ClosedBetaPill("REPORT", palette, rippleController, onClick = onOpenReport)
            }
        }
        if (timingOpen) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ClosedBetaPill("HOLD −", palette, rippleController) { onAdjustHold(-1) }
                ClosedBetaPill("HOLD ${state.currentHold}", palette, rippleController, selected = true) {}
                ClosedBetaPill("HOLD +", palette, rippleController) { onAdjustHold(1) }
                ClosedBetaPill("TWOS", palette, rippleController, onClick = onApplyTwos)
                ClosedBetaPill("REVERSE", palette, rippleController, onClick = onReverse)
                ClosedBetaPill("PING-PONG", palette, rippleController, onClick = onPingPong)
            }
        }
    }
}

@Composable
internal fun ClosedBetaStatusHud(
    palette: BetaPalette,
    text: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(28.dp)
            .clip(shape)
            .background(UiBrush.horizontalGradient(listOf(Color(0x6614000E), palette.glassStrong, Color(0x6614000E))))
            .border(1.dp, palette.stroke, shape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ClosedBetaPill(
    text: String,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(GlassHorizonLayout.PILL_HEIGHT_DP.dp)
            .widthIn(min = 72.dp)
            .clip(shape)
            .background(
                if (selected) {
                    UiBrush.linearGradient(listOf(palette.accent.copy(alpha = 0.72f), palette.accentDeep.copy(alpha = 0.68f)))
                } else {
                    UiBrush.verticalGradient(listOf(Color(0x4214000E), palette.glassFill.copy(alpha = 0.24f)))
                },
            )
            .border(
                width = 1.dp,
                brush = UiBrush.linearGradient(
                    if (selected) {
                        listOf(Color(0xCC4DF3FF), palette.rim, Color(0xCCFF5CA8))
                    } else {
                        listOf(Color(0x554DF3FF), palette.stroke.copy(alpha = 0.65f), Color(0x55FF5CA8))
                    },
                ),
                shape = shape,
            )
            .prismaticTapFeedback(rippleController, maxRadiusDp = 76.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/**
 * Flattened concave frosted-glass primary puck with custom vector icon, always-clear label,
 * free drag-and-drop placement, prismatic fluid-mesh tap ripples, and true golden-ratio
 * seashell spiral unfurling with detachable/attachable child feature pucks.
 */
@Composable
internal fun ClosedBetaNode(
    node: BetaNode,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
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
    detachedOffsetsPx: Map<String, Offset>,
    onDetachAction: (actionKey: String, relativeOffsetPx: Offset) -> Unit,
    onReattachAction: (actionKey: String) -> Unit,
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
        label = "puck-spiral-${node.name}",
    )

    val puckSizeDp = GlassHorizonLayout.NODE_SIZE_DP.dp
    val minX = with(density) { (10.dp - baseX).toPx() }
    val maxX = with(density) { (maxWidth - 74.dp - baseX).toPx() }
    val minY = with(density) { (10.dp - baseY).toPx() }
    val maxY = with(density) { (maxHeight - 90.dp - baseY).toPx() }

    val currentCenterX = with(density) { baseX.toPx() + liveOffsetX + 29.dp.toPx() }
    val currentCenterY = with(density) { baseY.toPx() + liveOffsetY + 29.dp.toPx() }
    val workspaceW = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
    val workspaceH = with(density) { maxHeight.toPx().coerceAtLeast(1f) }

    // Choose golden-ratio spiral start angle & curl direction so the seashell unfurls inward
    // into open workspace regardless of where the artist drags the parent puck.
    val (startAngleDeg, clockwise) = remember(fan, currentCenterX, currentCenterY, workspaceW, workspaceH) {
        val leftSide = currentCenterX < workspaceW * 0.5f
        val topHalf = currentCenterY < workspaceH * 0.52f
        when {
            leftSide && topHalf -> 10f to true
            leftSide && !topHalf -> -15f to false
            !leftSide && topHalf -> 170f to false
            else -> 195f to true
        }
    }

    val attachedIndices = remember(actions, detachedOffsetsPx, node) {
        actions.indices.filter { idx -> !detachedOffsetsPx.containsKey(actions[idx].stableKey(node, idx)) }
    }

    Box(
        modifier = modifier
            .offset(x = baseX, y = baseY)
            .offset { IntOffset(liveOffsetX.roundToInt(), liveOffsetY.roundToInt()) },
        contentAlignment = Alignment.Center,
    ) {
        // 1. Continuous luminous prismatic golden-ratio seashell spiral spine + branch filaments
        if (openProgress > 0.02f && attachedIndices.isNotEmpty()) {
            val spiralTargets = attachedIndices.indices.map { slot ->
                GoldenSpiralMath.spiralOffset(
                    index = slot,
                    count = attachedIndices.size,
                    startAngleDeg = startAngleDeg,
                    clockwise = clockwise,
                )
            }
            Canvas(Modifier.size(1.dp)) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 8f), 0f)
                val splinePath = Path()
                val steps = 36
                for (s in 0..steps) {
                    val t = (s.toFloat() / steps.toFloat()) * openProgress
                    val (sxDp, syDp) = GoldenSpiralMath.spiralSplinePoint(
                        t = t,
                        count = attachedIndices.size,
                        startAngleDeg = startAngleDeg,
                        clockwise = clockwise,
                    )
                    val pt = Offset(sxDp.dp.toPx(), syDp.dp.toPx())
                    if (s == 0) splinePath.moveTo(pt.x, pt.y) else splinePath.lineTo(pt.x, pt.y)
                }

                // Prismatic chromatic halo along the golden seashell curve
                drawPath(
                    path = splinePath,
                    brush = UiBrush.linearGradient(
                        listOf(
                            Color(0xFF4DF3FF).copy(alpha = 0.24f * openProgress),
                            palette.rose.copy(alpha = 0.30f * openProgress),
                            Color(0xFFFF5CA8).copy(alpha = 0.26f * openProgress),
                        ),
                    ),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                )
                drawPath(
                    path = splinePath,
                    color = palette.blush.copy(alpha = 0.66f * openProgress),
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash),
                )

                // Fine tether ticks from the spiral spine to each attached feature puck
                spiralTargets.forEach { (dxDp, dyDp) ->
                    val end = Offset(dxDp.toPx() * openProgress, dyDp.toPx() * openProgress)
                    drawCircle(
                        color = Color(0x994DF3FF).copy(alpha = 0.45f * openProgress),
                        radius = 3.dp.toPx(),
                        center = end,
                    )
                }
            }

            // 2. Attached feature pucks unfurling along the golden-ratio seashell spiral
            attachedIndices.forEachIndexed { slot, actionIndex ->
                val action = actions[actionIndex]
                val actionKey = action.stableKey(node, actionIndex)
                val target = spiralTargets[slot]
                val childScale = 0.36f + 0.64f * openProgress
                val baseOffPx = with(density) { Offset(target.first.toPx(), target.second.toPx()) }
                ClosedBetaKid(
                    action = action,
                    palette = palette,
                    rippleController = rippleController,
                    detached = false,
                    baseOffsetPx = Offset(baseOffPx.x * openProgress, baseOffPx.y * openProgress),
                    reattachThresholdPx = with(density) { 68.dp.toPx() },
                    onDetach = { relOff -> onDetachAction(actionKey, relOff) },
                    onReattach = { onReattachAction(actionKey) },
                    modifier = Modifier
                        .scale(childScale)
                        .alpha(openProgress.coerceIn(0f, 1f)),
                )
            }
        }

        // 3. Detached feature pucks stay independently pinned on screen even when parent spiral closes!
        actions.forEachIndexed { actionIndex, action ->
            val actionKey = action.stableKey(node, actionIndex)
            val detachedOff = detachedOffsetsPx[actionKey]
            if (detachedOff != null) {
                ClosedBetaKid(
                    action = action,
                    palette = palette,
                    rippleController = rippleController,
                    detached = true,
                    baseOffsetPx = detachedOff,
                    reattachThresholdPx = with(density) { 68.dp.toPx() },
                    onDetach = { relOff -> onDetachAction(actionKey, relOff) },
                    onReattach = { onReattachAction(actionKey) },
                )
            }
        }

        // 4. Flattened concave frosted-glass primary puck — drag anywhere, tap to unfurl spiral
        Box(
            modifier = Modifier
                .size(puckSizeDp)
                .concaveFrostedPuck(palette = palette, active = open || isDragging)
                .clip(CircleShape)
                .prismaticTapFeedback(rippleController, maxRadiusDp = 128.dp)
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
            GlassNodeVectorIcon(node = node, size = 24.dp, tint = Color.White)
        }

        // Clear persistent uppercase label right below the concave puck
        Text(
            text = node.label,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.2.sp,
            style = TextStyle(shadow = Shadow(Color(0xEA000000), Offset(0f, 1.5f), blurRadius = 6f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 14.dp),
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClosedBetaKid(
    action: BetaAction,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    detached: Boolean,
    baseOffsetPx: Offset,
    reattachThresholdPx: Float,
    onDetach: (Offset) -> Unit,
    onReattach: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragDeltaX by remember { mutableFloatStateOf(0f) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    val totalX = baseOffsetPx.x + dragDeltaX
    val totalY = baseOffsetPx.y + dragDeltaY

    Box(
        modifier = modifier
            .offset { IntOffset(totalX.roundToInt(), totalY.roundToInt()) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .concaveFrostedPuck(
                    palette = palette,
                    active = action.selected || dragging || detached,
                    accentColor = action.color,
                )
                .clip(CircleShape)
                .prismaticTapFeedback(rippleController, maxRadiusDp = 88.dp)
                .pointerInput(baseOffsetPx, detached) {
                    detectDragGestures(
                        onDragStart = {
                            dragging = true
                            dragDeltaX = 0f
                            dragDeltaY = 0f
                        },
                        onDragEnd = {
                            val finalOff = Offset(baseOffsetPx.x + dragDeltaX, baseOffsetPx.y + dragDeltaY)
                            val distFromParent = hypot(finalOff.x.toDouble(), finalOff.y.toDouble()).toFloat()
                            val moved = hypot(dragDeltaX.toDouble(), dragDeltaY.toDouble()).toFloat()
                            dragging = false
                            dragDeltaX = 0f
                            dragDeltaY = 0f
                            if (detached && distFromParent <= reattachThresholdPx) {
                                onReattach()
                            } else if (moved > 18f) {
                                onDetach(finalOff)
                            }
                        },
                        onDragCancel = {
                            dragging = false
                            dragDeltaX = 0f
                            dragDeltaY = 0f
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragDeltaX += dragAmount.x
                            dragDeltaY += dragAmount.y
                        },
                    )
                }
                .combinedClickable(
                    onClick = action.onClick,
                    onLongClick = action.onLongClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (action.color != null) "" else action.glyph.uppercase(),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }

        // Clear label on every spiral feature puck
        Text(
            text = action.label,
            color = Color.White.copy(alpha = 0.90f),
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            style = TextStyle(shadow = Shadow(Color(0xEA000000), Offset(0f, 1f), blurRadius = 5f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 12.dp),
            maxLines = 1,
        )
    }
}

/** Concave frosted-glass Collapse-All puck (positioned off the bottom edge). */
@Composable
internal fun CollapseAllOrb(
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .concaveFrostedPuck(palette = palette, active = true)
                .clip(CircleShape)
                .prismaticTapFeedback(rippleController, maxRadiusDp = 95.dp)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            CollapseAllVectorIcon(size = 20.dp, tint = Color.White)
        }
        Text(
            text = "COLLAPSE",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.9.sp,
            style = TextStyle(shadow = Shadow(Color(0xEA000000), Offset(0f, 1f), blurRadius = 5f)),
        )
    }
}
