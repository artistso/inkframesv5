package com.inkframe.feature.canvas

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.zIndex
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
import androidx.compose.runtime.rememberUpdatedState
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

internal data class BetaAction(
    val id: String = "",
    val label: String,
    val glyph: String = label.take(2),
    val selected: Boolean = false,
    val color: Color? = null,
    val onLongClick: (() -> Unit)? = null,
    val navigation: Boolean = false,
    val children: List<BetaAction> = emptyList(),
    val onClick: (() -> Unit)? = null,
) {
    init { require(children.isEmpty() == (onClick != null)) }

    fun stableKey(node: BetaNode, index: Int): String =
        "${node.name}_${if (id.isNotBlank()) id else "${label}_$index"}"
}

internal fun BetaNode?.toggle(node: BetaNode): BetaNode? = if (this == node) null else node

@Composable
internal fun ClosedBetaTitle(palette: BetaPalette, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(top = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "INKFRAME",
            style = TextStyle(
                brush = UiBrush.verticalGradient(listOf(Color.White, palette.rose, palette.accent)),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
                letterSpacing = 4.2.sp,
                shadow = Shadow(Color(0xF02A001A), Offset(0f, 2f), blurRadius = 12f),
            ),
        )
        Text(
            text = "THE GLASS HORIZON",
            color = palette.dim,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.6.sp,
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
    resizing: Boolean,
    onToggleResize: () -> Unit,
    timelineOpen: Boolean,
    timingOpen: Boolean,
    onFit: () -> Unit,
    onResetRotation: () -> Unit,
    onTogglePlayback: () -> Unit,
    onToggleAllRings: () -> Unit,
    onToggleTimeline: () -> Unit,
    onToggleTiming: () -> Unit,
    onOpenAnimation: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenReport: () -> Unit,
    onAdjustHold: (Int) -> Unit,
    onApplyTwos: () -> Unit,
    onReverse: () -> Unit,
    onPingPong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rotDeg = state.rotationDegrees.roundToInt()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ClosedBetaPill(
                text = if (state.isPlaying) "PAUSE" else "PLAY",
                palette = palette,
                rippleController = rippleController,
                selected = state.isPlaying,
                onClick = onTogglePlayback,
            )
            ClosedBetaPill("FIT", palette, rippleController) { onFit() }
            ClosedBetaPill(if (resizing) "DONE" else "RESIZE", palette, rippleController, selected = resizing) {
                onToggleResize()
            }
            ClosedBetaPill(
                text = if (rotDeg == 0) "ROT 0°" else "${rotDeg}°",
                palette = palette,
                rippleController = rippleController,
                selected = rotDeg != 0,
                onClick = onResetRotation,
            )
            ClosedBetaPill("BRUSH LAB", palette, rippleController) { state.showBrushSettings = true }
            ClosedBetaPill(
                text = "TIMELINE",
                palette = palette,
                rippleController = rippleController,
                selected = timelineOpen,
                onClick = onToggleTimeline,
            )
            ClosedBetaPill(
                text = if (showAllRings) "ALL RINGS" else "1 RING",
                palette = palette,
                rippleController = rippleController,
                selected = showAllRings,
                onClick = onToggleAllRings,
            )
            ClosedBetaPill(
                text = "TIMING",
                palette = palette,
                rippleController = rippleController,
                selected = timingOpen,
                onClick = onToggleTiming,
            )
            ClosedBetaPill(
                text = "HISTORY",
                palette = palette,
                rippleController = rippleController,
                selected = state.editHistory.canUndo || state.editHistory.canRedo,
                onClick = onOpenHistory,
            )
            ClosedBetaPill(
                text = "REPORT",
                palette = palette,
                rippleController = rippleController,
                onClick = onOpenReport,
            )
        }
        if (timingOpen) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClosedBetaPill("PREVIEW", palette, rippleController, onClick = onOpenAnimation)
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
            .height(if (selected) 32.dp else 30.dp)
            .widthIn(min = 60.dp)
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
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/**
 * Flattened concave frosted-glass primary puck with custom vector icon, always-clear label,
 * adjustable position and an inward-facing fan of detachable tools.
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
    detachedOffsetsPx: Map<String, Offset>,
    onDetachAction: (actionKey: String, relativeOffsetPx: Offset) -> Unit,
    onReattachAction: (actionKey: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current

    val progress by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "puck-fan-${node.name}",
    )
    val openProgress = progress.coerceIn(0f, 1f)

    val puckSizeDp = 56.dp
    val minX = with(density) { (10.dp - baseX).toPx() }
    val maxX = with(density) { (maxWidth - 66.dp - baseX).toPx() }
    val minY = with(density) { (10.dp - baseY).toPx() }
    val maxY = with(density) { (maxHeight - 86.dp - baseY).toPx() }
    val floating = rememberFloatingDrag(dragOffsetPx, minX, maxX, minY, maxY, onDragOffsetChange)
    val currentCenterX = with(density) { baseX.toPx() + floating.position.x + 28.dp.toPx() }
    val currentCenterY = with(density) { baseY.toPx() + floating.position.y + 28.dp.toPx() }
    val workspaceW = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
    val workspaceH = with(density) { maxHeight.toPx().coerceAtLeast(1f) }

    // Express each child in the same coordinate space as the parent, even at the edges.
    val parent = WorkspaceLayout.Point(currentCenterX / density.density, currentCenterY / density.density)
    val safeX = with(density) { 38.dp.toPx() }
    val safeTop = with(density) { 32.dp.toPx() }
    val safeBottom = with(density) { 46.dp.toPx() }
    fun confine(offset: Offset) = Offset(
        (currentCenterX + offset.x).coerceIn(safeX, (workspaceW - safeX).coerceAtLeast(safeX)) - currentCenterX,
        (currentCenterY + offset.y).coerceIn(safeTop, (workspaceH - safeBottom).coerceAtLeast(safeTop)) - currentCenterY,
    )

    var route by remember(node, open) { mutableStateOf(emptyList<String>()) }
    androidx.activity.compose.BackHandler(enabled = open && route.isNotEmpty()) {
        route = route.dropLast(1)
    }
    val page = radialPage(actions, route) { route = it }
    val attachedIndices = page.indices.filter { idx ->
        !detachedOffsetsPx.containsKey(page[idx].stableKey(node, idx))
    }

    Box(
        modifier = modifier
            .zIndex(if (floating.active) 6f else if (open) 5f else 0f)
            .size(puckSizeDp)
            .offset(x = baseX, y = baseY)
            .offset { IntOffset(floating.position.x.roundToInt(), floating.position.y.roundToInt()) },
        contentAlignment = Alignment.Center,
    ) {
        if (openProgress > 0.02f && attachedIndices.isNotEmpty()) {
            val targets = remember(parent, maxWidth, maxHeight, attachedIndices.size) {
                WorkspaceLayout.fan(maxWidth.value, maxHeight.value, parent, attachedIndices.size)
                    .map { (x, y) -> (x - parent.x).dp to (y - parent.y).dp }
            }
            Canvas(Modifier.size(1.dp)) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 8f), 0f)
                val splinePath = Path()
                targets.forEach { (x, y) ->
                    val dx = x.toPx() * openProgress
                    val dy = y.toPx() * openProgress
                    splinePath.moveTo(0f, 0f)
                    splinePath.quadraticBezierTo(dx * .5f - dy * .12f, dy * .5f + dx * .12f, dx, dy)
                }

                // Prismatic chromatic halo on each curved connector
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

                // Fine tether ticks from the launcher to each attached feature puck
                targets.forEach { (dxDp, dyDp) ->
                    val end = Offset(dxDp.toPx() * openProgress, dyDp.toPx() * openProgress)
                    drawCircle(
                        color = Color(0x994DF3FF).copy(alpha = 0.45f * openProgress),
                        radius = 3.dp.toPx(),
                        center = end,
                    )
                }
            }

            // 2. Attached feature pucks opening toward available space
            attachedIndices.forEachIndexed { slot, actionIndex ->
                val action = page[actionIndex]
                val actionKey = action.stableKey(node, actionIndex)
                val target = targets.getOrNull(slot) ?: return@forEachIndexed
                val childScale = 0.36f + 0.64f * openProgress
                val baseOffPx = with(density) { Offset(target.first.toPx(), target.second.toPx()) }
                ClosedBetaKid(
                    action = action,
                    palette = palette,
                    rippleController = rippleController,
                    detached = false,
                    baseOffsetPx = Offset(baseOffPx.x * openProgress, baseOffPx.y * openProgress),
                    reattachThresholdPx = with(density) { 68.dp.toPx() },
                    onDetach = { relOff -> onDetachAction(actionKey, confine(relOff)) },
                    onReattach = { onReattachAction(actionKey) },
                    modifier = Modifier
                        .scale(childScale)
                        .alpha(openProgress.coerceIn(0f, 1f)),
                )
            }
        }

        // 3. Detached feature pucks stay independently pinned on screen when the menu closes.
        actions.radialLeaves().forEachIndexed { actionIndex, action ->
            val actionKey = action.stableKey(node, actionIndex)
            val detachedOff = detachedOffsetsPx[actionKey]
            if (detachedOff != null) {
                ClosedBetaKid(
                    action = action,
                    palette = palette,
                    rippleController = rippleController,
                    detached = true,
                    baseOffsetPx = confine(detachedOff),
                    reattachThresholdPx = with(density) { 68.dp.toPx() },
                    onDetach = { relOff -> onDetachAction(actionKey, confine(relOff)) },
                    onReattach = { onReattachAction(actionKey) },
                )
            }
        }

        // 4. Flattened concave frosted-glass primary puck — drag anywhere, tap to unfurl spiral
        Box(
            modifier = Modifier
                .size(puckSizeDp)
                .concaveFrostedPuck(palette = palette, active = open || floating.active)
                .clip(CircleShape)
                .prismaticTapFeedback(rippleController, maxRadiusDp = 128.dp)
                .then(floating.handle())
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            GlassNodeVectorIcon(node = node, size = 24.dp, tint = Color.White)
        }

        // Clear persistent uppercase label right below the concave puck
        Text(
            text = if (route.isEmpty()) node.label else route.last().uppercase(),
            color = Color.White.copy(alpha = 0.92f),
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
    modifier: Modifier = Modifier,
) {
    // The menu is animated. Its changing position must not restart a live gesture.
    val latestBase by rememberUpdatedState(baseOffsetPx)
    val detach by rememberUpdatedState(onDetach)
    val reattach by rememberUpdatedState(onReattach)
    var heldPosition by remember(action.id, detached) { mutableStateOf<Offset?>(null) }
    val dragging = heldPosition != null
    val position = heldPosition ?: baseOffsetPx

    Box(
        modifier = modifier
            .zIndex(if (dragging) 3f else if (detached) 1f else 0f)
            .offset { IntOffset(position.x.roundToInt(), position.y.roundToInt()) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .concaveFrostedPuck(
                    palette = palette,
                    active = action.selected || dragging || detached,
                    accentColor = action.color,
                )
                .clip(CircleShape)
                .prismaticTapFeedback(rippleController, maxRadiusDp = 88.dp)
                .pointerInput(action.id, detached, reattachThresholdPx) {
                    if (action.navigation) return@pointerInput
                    var origin = Offset.Zero
                    detectDragGestures(
                        onDragStart = {
                            origin = latestBase
                            heldPosition = origin
                        },
                        onDragEnd = {
                            val end = heldPosition ?: origin
                            heldPosition = null
                            if (detached && end.getDistance() <= reattachThresholdPx) {
                                reattach()
                            } else if (detached || (end - origin).getDistance() > 10.dp.toPx()) {
                                detach(end)
                            }
                        },
                        onDragCancel = { heldPosition = null },
                        onDrag = { change, amount ->
                            change.consume()
                            heldPosition = (heldPosition ?: origin) + amount
                        },
                    )
                }
                .combinedClickable(
                    onClick = checkNotNull(action.onClick),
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

        // Clear label on every child puck
        Text(
            text = action.label,
            color = Color.White.copy(alpha = 0.90f),
            textAlign = TextAlign.Center,
            fontSize = 7.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            style = TextStyle(shadow = Shadow(Color(0xEA000000), Offset(0f, 1f), blurRadius = 5f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .requiredWidth(68.dp)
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
                .size(46.dp)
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
            fontSize = 7.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.9.sp,
            style = TextStyle(shadow = Shadow(Color(0xEA000000), Offset(0f, 1f), blurRadius = 5f)),
        )
    }
}
