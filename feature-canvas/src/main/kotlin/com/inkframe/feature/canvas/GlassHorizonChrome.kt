package com.inkframe.feature.canvas

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkframe.core.model.RgbaColor
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The eight canonical Glass Horizon primary optical nodes.
 * No permanent title banners or top button toolbars obstruct the horizon.
 */
internal enum class BetaNode(val label: String, val accent: Color) {
    TOOLS("TOOLS", Color(0xFFFF8A5C)),
    LINE("LINE", Color(0xFFFFD166)),
    FRAMES("FRAMES", Color(0xFF4DF3FF)),
    LAYERS("LAYERS", Color(0xFFB794F6)),
    COLOR("COLOR", Color(0xFFFF5CA8)),
    ACTIONS("ACTIONS", Color(0xFF6EE7A8)),
    GALLERY("GALLERY", Color(0xFF7FB2FF)),
    STUDIO("STUDIO", Color(0xFFF7A8E8)),
}

internal data class BetaAction(
    val id: String = "",
    val label: String,
    val icon: ActionIconKind? = null,
    val badgeText: String? = null,
    val selected: Boolean = false,
    val color: Color? = null,
    val dropColor: RgbaColor? = null,
    val onScrubDelta: ((Float) -> Unit)? = null,
    val onScrubEnd: (() -> Unit)? = null,
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit,
) {
    fun stableKey(node: BetaNode, index: Int): String =
        "${node.name}_${if (id.isNotBlank()) id else "${label}_$index"}"
}

internal fun BetaNode?.toggle(node: BetaNode): BetaNode? = if (this == node) null else node

/**
 * Compact, translucent, non-obstructive corner micro-pill (used strictly at screen corners for
 * the 1-tap REPORT verification readout and active transient mode chips like FILL / PICK / ROT).
 */
@Composable
internal fun GlassCornerMicroPill(
    text: String,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    icon: ActionIconKind? = null,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(15.dp)
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(shape)
            .background(
                if (selected) {
                    UiBrush.linearGradient(listOf(palette.accent.copy(alpha = 0.62f), palette.accentDeep.copy(alpha = 0.56f)))
                } else {
                    UiBrush.verticalGradient(listOf(Color(0x3614000E), palette.glassFill.copy(alpha = 0.18f)))
                },
            )
            .border(
                width = 1.dp,
                brush = UiBrush.linearGradient(
                    if (selected) {
                        listOf(Color(0xCC4DF3FF), palette.rim, Color(0xCCFF5CA8))
                    } else {
                        listOf(Color(0x484DF3FF), palette.stroke.copy(alpha = 0.55f), Color(0x48FF5CA8))
                    },
                ),
                shape = shape,
            )
            .prismaticTapFeedback(rippleController, maxRadiusDp = 72.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            GlassActionVectorIcon(kind = icon, size = 13.dp, tint = Color.White.copy(alpha = 0.92f))
        }
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.94f),
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.9.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/**
 * Flattened concave see-through frosted-glass primary puck with custom thin-line vector glyph,
 * clear persistent label, free drag-and-drop placement, prismatic fluid-mesh tap ripples,
 * spiral-following golden-ratio seashell unfurl animation, interactive spiral scale & rotation,
 * ColorDrop swatch drag-to-fill, and detachable/re-attachable child feature pucks.
 */
@Composable
internal fun ClosedBetaNode(
    node: BetaNode,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    open: Boolean,
    onToggle: () -> Unit,
    actions: List<BetaAction>,
    baseX: Dp,
    baseY: Dp,
    maxWidth: Dp,
    maxHeight: Dp,
    dragOffsetPx: Offset,
    onDragOffsetChange: (Offset) -> Unit,
    spiralScale: Float,
    spiralRotationDeg: Float,
    onSpiralTransformChange: (scale: Float, rotationDeg: Float) -> Unit,
    detachedOffsetsPx: Map<String, Offset>,
    onDetachAction: (actionKey: String, relativeOffsetPx: Offset) -> Unit,
    onReattachAction: (actionKey: String) -> Unit,
    onColorDrop: ((rootPoint: Offset, color: RgbaColor) -> Boolean)? = null,
    ringAccentColor: Color? = null,
    statusAlert: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    var liveOffsetX by remember(dragOffsetPx.x) { mutableFloatStateOf(dragOffsetPx.x) }
    var liveOffsetY by remember(dragOffsetPx.y) { mutableFloatStateOf(dragOffsetPx.y) }
    var liveSpiralScale by remember(spiralScale) { mutableFloatStateOf(spiralScale) }
    var liveSpiralRotDeg by remember(spiralRotationDeg) { mutableFloatStateOf(spiralRotationDeg) }

    val openProgress by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "puck-spiral-${node.name}",
    )

    val puckPressSource = remember { MutableInteractionSource() }
    val puckPressed by puckPressSource.collectIsPressedAsState()
    val puckPressScale by animateFloatAsState(
        targetValue = if (puckPressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "puck-press",
    )
    val flow = rememberInfiniteTransition(label = "spiral-flow-${node.name}")
    val flowPhase = flow.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "flow-phase",
    )
    val puckSizeDp = 56.dp
    val minX = with(density) { (10.dp - baseX).toPx() }
    val maxX = with(density) { (maxWidth - 66.dp - baseX).toPx() }
    val minY = with(density) { (10.dp - baseY).toPx() }
    val maxY = with(density) { (maxHeight - 82.dp - baseY).toPx() }

    val currentCenterX = with(density) { baseX.toPx() + liveOffsetX + 28.dp.toPx() }
    val currentCenterY = with(density) { baseY.toPx() + liveOffsetY + 28.dp.toPx() }
    val workspaceW = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
    val workspaceH = with(density) { maxHeight.toPx().coerceAtLeast(1f) }

    // Choose golden-ratio spiral start angle & curl direction so the seashell unfurls inward
    // into open workspace regardless of where the artist drags the parent puck.
    val (startAngleDeg, clockwise) = remember(currentCenterX, currentCenterY, workspaceW, workspaceH) {
        val leftSide = currentCenterX < workspaceW * 0.5f
        val topHalf = currentCenterY < workspaceH * 0.52f
        when {
            leftSide && topHalf -> 8f to true
            leftSide && !topHalf -> -14f to false
            !leftSide && topHalf -> 172f to false
            else -> 194f to true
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
        // 1. Continuous luminous prismatic golden-ratio seashell spiral spine + spiral-following pucks
        if (openProgress > 0.02f && attachedIndices.isNotEmpty()) {
            val animatedTargets = attachedIndices.indices.map { slot ->
                GoldenSpiralMath.spiralUnfurlOffset(
                    index = slot,
                    count = attachedIndices.size,
                    progress = openProgress,
                    startAngleDeg = startAngleDeg,
                    clockwise = clockwise,
                    spiralScale = liveSpiralScale,
                    spiralRotationDeg = liveSpiralRotDeg,
                )
            }
            Canvas(Modifier.size(1.dp)) {
                val phase = flowPhase.value
                // Marching dashes: offset by one dash period per loop so the link flows outward.
                val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 8f), -phase * 13f * density.density)
                val splinePath = Path()
                val steps = 40
                for (s in 0..steps) {
                    val t = (s.toFloat() / steps.toFloat()) * openProgress
                    val (sxDp, syDp) = GoldenSpiralMath.spiralSplinePoint(
                        t = t,
                        count = attachedIndices.size,
                        startAngleDeg = startAngleDeg,
                        clockwise = clockwise,
                        spiralScale = liveSpiralScale,
                        spiralRotationDeg = liveSpiralRotDeg,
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
                            palette.rose.copy(alpha = 0.32f * openProgress),
                            Color(0xFFFF5CA8).copy(alpha = 0.26f * openProgress),
                        ),
                    ),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                )
                drawPath(
                    path = splinePath,
                    color = palette.blush.copy(alpha = 0.68f * openProgress),
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash),
                )

                // Light pulses travelling along the spiral from the parent puck to its tip.
                val pulses = 3
                for (i in 0 until pulses) {
                    val pt = ((phase + i.toFloat() / pulses) % 1f) * openProgress
                    val (pxDp, pyDp) = GoldenSpiralMath.spiralSplinePoint(
                        t = pt,
                        count = attachedIndices.size,
                        startAngleDeg = startAngleDeg,
                        clockwise = clockwise,
                        spiralScale = liveSpiralScale,
                        spiralRotationDeg = liveSpiralRotDeg,
                    )
                    val c = Offset(pxDp.dp.toPx(), pyDp.dp.toPx())
                    val frac: Float = pt / openProgress.coerceAtLeast(0.01f)
                    val fade: Float = (1f - kotlin.math.abs(frac - 0.5f) * 2f).coerceIn(0f, 1f)
                    drawCircle(node.accent.copy(alpha = 0.28f * fade * openProgress), radius = 6.dp.toPx(), center = c)
                    drawCircle(Color.White.copy(alpha = 0.9f * fade * openProgress), radius = 2.2.dp.toPx(), center = c)
                }

                animatedTargets.forEach { (dxDp, dyDp) ->
                    val end = Offset(dxDp.toPx(), dyDp.toPx())
                    drawCircle(
                        color = node.accent.copy(alpha = (0.35f + 0.3f * Math.sin((phase * 6.2831855f).toDouble()).toFloat()) * openProgress),
                        radius = 2.8.dp.toPx(),
                        center = end,
                    )
                }
            }

            // 2. Attached feature pucks winding outward ALONG the golden-ratio seashell spiral
            attachedIndices.forEachIndexed { slot, actionIndex ->
                val action = actions[actionIndex]
                val actionKey = action.stableKey(node, actionIndex)
                val target = animatedTargets[slot]
                val childScale = 0.34f + 0.66f * openProgress
                val baseOffPx = with(density) { Offset(target.first.toPx(), target.second.toPx()) }
                ClosedBetaKid(
                    action = action,
                    palette = palette,
                    rippleController = rippleController,
                    detached = false,
                    baseOffsetPx = baseOffPx,
                    reattachThresholdPx = with(density) { 68.dp.toPx() },
                    onDetach = { relOff -> onDetachAction(actionKey, relOff) },
                    onReattach = { onReattachAction(actionKey) },
                    onColorDrop = onColorDrop,
                    nodeAccent = node.accent,
                    modifier = Modifier
                        .scale(childScale)
                        .alpha(openProgress.coerceIn(0f, 1f)),
                )
            }

            // 2b. Interactive Spiral Scale & Rotation tip jewel at the outer apex of the spiral:
            // drag radially to scale the spiral (0.70x..1.45x) and tangentially to rotate it 360°; tap to reset!
            if (openProgress > 0.75f) {
                val tipSlot = attachedIndices.size
                val tipOffset = GoldenSpiralMath.spiralOffset(
                    index = tipSlot,
                    count = attachedIndices.size + 1,
                    startAngleDeg = startAngleDeg,
                    clockwise = clockwise,
                    spiralScale = liveSpiralScale,
                    spiralRotationDeg = liveSpiralRotDeg,
                )
                val tipX = with(density) { tipOffset.first.toPx() }
                val tipY = with(density) { tipOffset.second.toPx() }
                val baseTipRadiusPx = with(density) {
                    val b = GoldenSpiralMath.spiralOffset(
                        index = tipSlot,
                        count = attachedIndices.size + 1,
                        startAngleDeg = startAngleDeg,
                        clockwise = clockwise,
                        spiralScale = 1f,
                        spiralRotationDeg = 0f,
                    )
                    hypot(b.first.toPx().toDouble(), b.second.toPx().toDouble()).toFloat().coerceAtLeast(60f)
                }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(tipX.roundToInt(), tipY.roundToInt()) }
                        .size(26.dp)
                        .concaveFrostedPuck(
                            palette = palette,
                            active = liveSpiralScale != 1f || liveSpiralRotDeg != 0f,
                        )
                        .clip(CircleShape)
                        .prismaticTapFeedback(rippleController, maxRadiusDp = 60.dp)
                        .pointerInput(tipX, tipY, baseTipRadiusPx) {
                            var curX = tipX
                            var curY = tipY
                            detectDragGestures(
                                onDragEnd = {
                                    onSpiralTransformChange(liveSpiralScale, liveSpiralRotDeg)
                                },
                                onDragCancel = {
                                    onSpiralTransformChange(liveSpiralScale, liveSpiralRotDeg)
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    val prevAngle = atan2(curY.toDouble(), curX.toDouble())
                                    curX += amount.x
                                    curY += amount.y
                                    val nextAngle = atan2(curY.toDouble(), curX.toDouble())
                                    var deltaDeg = Math.toDegrees(nextAngle - prevAngle).toFloat()
                                    if (deltaDeg > 180f) deltaDeg -= 360f
                                    if (deltaDeg < -180f) deltaDeg += 360f
                                    val dist = hypot(curX.toDouble(), curY.toDouble()).toFloat()
                                    liveSpiralScale = (dist / baseTipRadiusPx).coerceIn(0.70f, 1.45f)
                                    liveSpiralRotDeg = ((liveSpiralRotDeg + deltaDeg + 180f) % 360f + 360f) % 360f - 180f
                                },
                            )
                        }
                        .clickable {
                            liveSpiralScale = 1f
                            liveSpiralRotDeg = 0f
                            onSpiralTransformChange(1f, 0f)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    GlassActionVectorIcon(kind = ActionIconKind.RESET_SPIRAL, size = 13.dp, tint = Color.White.copy(alpha = 0.88f))
                }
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
                    onColorDrop = onColorDrop,
                    nodeAccent = node.accent,
                )
            }
        }

        // 4. Flattened concave frosted-glass primary puck — drag anywhere, tap to unfurl spiral
        Box(
            modifier = Modifier
                .size(puckSizeDp)
                .scale(puckPressScale)
                .concaveFrostedPuck(palette = palette, active = open || isDragging)
                .clip(CircleShape)
                .border(1.6.dp, node.accent.copy(alpha = if (open) 0.95f else 0.6f), CircleShape)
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
                .clickable(interactionSource = puckPressSource, indication = null, onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            GlassNodeVectorIcon(node = node, size = 24.dp, tint = Color.White)
            if (ringAccentColor != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-6).dp, y = 6.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(ringAccentColor)
                        .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                )
            } else if (statusAlert) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-6).dp, y = 6.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFFD166)),
                )
            }
        }

        // Clear persistent uppercase label right below the concave puck
        Text(
            text = node.label,
            color = node.accent,
            fontSize = 8.5.sp,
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
    onColorDrop: ((rootPoint: Offset, color: RgbaColor) -> Boolean)? = null,
    nodeAccent: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    val pressSource = remember { MutableInteractionSource() }
    val pressed by pressSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "kid-press",
    )
    var dragging by remember { mutableStateOf(false) }
    var dragDeltaX by remember { mutableFloatStateOf(0f) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    var puckRootCenter by remember { mutableStateOf(Offset.Zero) }
    val totalX = baseOffsetPx.x + dragDeltaX
    val totalY = baseOffsetPx.y + dragDeltaY

    Box(
        modifier = modifier
            .offset { IntOffset(totalX.roundToInt(), totalY.roundToInt()) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .scale(pressScale)
                .onGloballyPositioned { coords ->
                    val pos = coords.positionInRoot()
                    puckRootCenter = Offset(pos.x + coords.size.width * 0.5f, pos.y + coords.size.height * 0.5f)
                }
                .concaveFrostedPuck(
                    palette = palette,
                    active = action.selected || dragging || detached,
                    accentColor = action.color,
                )
                .clip(CircleShape)
                .border(
                    1.2.dp,
                    nodeAccent.copy(alpha = if (action.selected || dragging) 0.95f else 0.55f),
                    CircleShape,
                )
                .prismaticTapFeedback(rippleController, maxRadiusDp = 88.dp)
                .pointerInput(baseOffsetPx, detached, action.dropColor, action.onScrubDelta, action.onScrubEnd) {
                    detectDragGestures(
                        onDragStart = {
                            dragging = true
                            dragDeltaX = 0f
                            dragDeltaY = 0f
                        },
                        onDragEnd = {
                            val dropColor = action.dropColor
                            val scrubber = action.onScrubDelta
                            val finalOff = Offset(baseOffsetPx.x + dragDeltaX, baseOffsetPx.y + dragDeltaY)
                            val distFromParent = hypot(finalOff.x.toDouble(), finalOff.y.toDouble()).toFloat()
                            val moved = hypot(dragDeltaX.toDouble(), dragDeltaY.toDouble()).toFloat()
                            val dropRootPt = puckRootCenter
                            dragging = false
                            dragDeltaX = 0f
                            dragDeltaY = 0f

                            if (scrubber != null && !detached) {
                                // Value-scrubbable puck (Size / Opacity) adjusted live during drag
                                action.onScrubEnd?.invoke()
                            } else if (dropColor != null && moved > 18f && onColorDrop?.invoke(dropRootPt, dropColor) == true) {
                                // ColorDrop landed on the paper: flood-filled + emit chromatic splash!
                                rippleController.emit(dropRootPt, maxRadiusPx = 220f, durationMs = 560L)
                            } else if (detached && distFromParent <= reattachThresholdPx) {
                                onReattach()
                            } else if (moved > 20f) {
                                onDetach(finalOff)
                            }
                        },
                        onDragCancel = {
                            dragging = false
                            dragDeltaX = 0f
                            dragDeltaY = 0f
                            action.onScrubEnd?.invoke()
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val scrubber = action.onScrubDelta
                            if (scrubber != null && !detached) {
                                scrubber(dragAmount.x - dragAmount.y)
                            } else {
                                dragDeltaX += dragAmount.x
                                dragDeltaY += dragAmount.y
                            }
                        },
                    )
                }
                .combinedClickable(
                    interactionSource = pressSource,
                    indication = null,
                    onClick = action.onClick,
                    onLongClick = action.onLongClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (action.color == null && action.icon != null) {
                GlassActionVectorIcon(
                    kind = action.icon,
                    size = 19.dp,
                    tint = Color.White,
                )
            }
        }

        if (!action.badgeText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-3).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xB814000E))
                    .border(0.8.dp, palette.rim.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    text = action.badgeText,
                    color = Color.White,
                    fontSize = 6.8.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
            }
        }

        // Clear label on every spiral feature puck
        Text(
            text = action.label,
            color = lerp(Color.White, nodeAccent, 0.7f).copy(alpha = 0.95f),
            fontSize = 7.5.sp,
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

/** Concave frosted-glass Collapse-All puck (positioned top-right, never on the bottom edge). */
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
                .size(42.dp)
                .concaveFrostedPuck(palette = palette, active = true)
                .clip(CircleShape)
                .prismaticTapFeedback(rippleController, maxRadiusDp = 95.dp)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            CollapseAllVectorIcon(size = 18.dp, tint = Color.White)
        }
        Text(
            text = "COLLAPSE",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 7.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.9.sp,
            style = TextStyle(shadow = Shadow(Color(0xEA000000), Offset(0f, 1f), blurRadius = 5f)),
        )
    }
}
