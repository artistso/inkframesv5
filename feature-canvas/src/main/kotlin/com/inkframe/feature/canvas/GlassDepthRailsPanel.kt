package com.inkframe.feature.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkframe.core.model.DepthGroup
import com.inkframe.core.model.Layer
import kotlin.math.roundToInt

private fun DepthGroup.accentColor(): Color = when (this) {
    DepthGroup.FOREGROUND -> Color(0xFF4DF3FF)
    DepthGroup.MIDDLEGROUND -> Color(0xFFFFD166)
    DepthGroup.BACKGROUND -> Color(0xFFB794F6)
}

/**
 * Floating, freely draggable frosted-glass Depth Rails panel. Splits the scene's layers into
 * Foreground, Middle ground, and Background collapsible rails with one-tap Auto-Separate /
 * Auto-Collapse and a screen-only 2D Parallax preview pad.
 */
@Composable
internal fun FloatingDepthRailsPanel(
    state: StudioState,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    baseX: Dp,
    baseY: Dp,
    maxWidth: Dp,
    maxHeight: Dp,
    dragOffsetPx: Offset,
    onDragOffsetChange: (Offset) -> Unit,
    onRequestRender: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val panelWidth = 308.dp
    var liveX by remember(dragOffsetPx.x) { mutableFloatStateOf(dragOffsetPx.x) }
    var liveY by remember(dragOffsetPx.y) { mutableFloatStateOf(dragOffsetPx.y) }
    val minX = with(density) { (12.dp - baseX).toPx() }
    val maxX = with(density) { (maxWidth - panelWidth - 12.dp - baseX).toPx().coerceAtLeast(minX) }
    val minY = with(density) { (12.dp - baseY).toPx() }
    val maxY = with(density) { (maxHeight - 120.dp - baseY).toPx().coerceAtLeast(minY) }
    val shape = RoundedCornerShape(22.dp)

    val orderedGroups = remember {
        listOf(DepthGroup.FOREGROUND, DepthGroup.MIDDLEGROUND, DepthGroup.BACKGROUND)
    }

    Column(
        modifier = modifier
            .offset(x = baseX, y = baseY)
            .offset { IntOffset(liveX.roundToInt(), liveY.roundToInt()) }
            .width(panelWidth)
            .shadow(20.dp, shape, clip = false)
            .clip(shape)
            .background(UiBrush.verticalGradient(listOf(Color(0xD8140618), Color(0xCC0D0412))))
            .border(
                width = 1.dp,
                brush = UiBrush.linearGradient(
                    listOf(Color(0x774DF3FF), palette.stroke, Color(0x77B794F6)),
                ),
                shape = shape,
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header with drag grip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0x28FFF0F3))
                    .border(1.dp, palette.stroke.copy(alpha = 0.55f), CircleShape)
                    .prismaticTapFeedback(rippleController, maxRadiusDp = 56.dp)
                    .pointerInput(minX, maxX, minY, maxY, state.panelBehavior) {
                        detectDragGestures(
                            onDragEnd = {
                                if (state.panelBehavior.snapToEdgesAndPanels) {
                                    val baseXPx = with(density) { baseX.toPx() }
                                    val baseYPx = with(density) { baseY.toPx() }
                                    val panelWPx = with(density) { panelWidth.toPx() }
                                    val panelHPx = with(density) { 120.dp.toPx() }
                                    val wsWPx = with(density) { maxWidth.toPx() }
                                    val wsHPx = with(density) { maxHeight.toPx() }
                                    val snapPx = with(density) { state.panelBehavior.snapDistancePt.dp.toPx() }
                                    val marginPx = with(density) { 12.dp.toPx() }
                                    val (sx, sy) = PanelSnapper.snap(
                                        candidateX = baseXPx + liveX,
                                        candidateY = baseYPx + liveY,
                                        panelWidth = panelWPx,
                                        panelHeight = panelHPx,
                                        workspaceWidth = wsWPx,
                                        workspaceHeight = wsHPx,
                                        snapDistancePx = snapPx,
                                        marginPx = marginPx,
                                    )
                                    liveX = sx - baseXPx
                                    liveY = sy - baseYPx
                                }
                                onDragOffsetChange(Offset(liveX, liveY))
                            },
                            onDragCancel = { onDragOffsetChange(Offset(liveX, liveY)) },
                            onDrag = { change, amount ->
                                change.consume()
                                liveX = (liveX + amount.x).coerceIn(minX, maxX)
                                liveY = (liveY + amount.y).coerceIn(minY, maxY)
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("⋮⋮", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DEPTH RAILS",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.1.sp,
                )
                Text(
                    text = if (state.isDepthSeparated) "FG · MG · BG separated" else "All layers on Middle ground",
                    color = palette.dim.copy(alpha = 0.85f),
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0x26FFFFFF))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                GlassActionVectorIcon(kind = ActionIconKind.DELETE, size = 12.dp, tint = Color.White)
            }
        }

        // Action row: Auto-Split / Auto-Collapse / Parallax Preview toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RailActionPill(
                label = "AUTO-SPLIT",
                accent = Color(0xFF4DF3FF),
                active = state.isDepthSeparated,
                modifier = Modifier.weight(1f),
                onClick = {
                    state.autoSeparateDepthRails()
                    onRequestRender()
                },
            )
            RailActionPill(
                label = "COLLAPSE",
                accent = Color(0xFFFFD166),
                active = false,
                modifier = Modifier.weight(1f),
                onClick = {
                    state.autoCollapseDepthRails()
                    onRequestRender()
                },
            )
            RailActionPill(
                label = "PARALLAX",
                accent = Color(0xFFB794F6),
                active = state.parallaxPreviewEnabled,
                modifier = Modifier.weight(1f),
                onClick = {
                    state.toggleParallaxPreview()
                    onRequestRender()
                },
            )
        }

        // Screen-only 2D Parallax Camera Orbit Pad
        AnimatedVisibility(visible = state.parallaxPreviewEnabled) {
            ParallaxOrbitPad(
                parallaxX = state.parallaxX,
                parallaxY = state.parallaxY,
                onShift = { x, y ->
                    state.setParallaxOffset(x, y)
                    onRequestRender()
                },
                onReset = {
                    state.resetParallaxOffset()
                    onRequestRender()
                },
            )
        }

        // Collapsible FG / MG / BG rails
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val allLayersTopDown = state.scene.layers.asReversed()
            for (group in orderedGroups) {
                val accent = group.accentColor()
                val layersInGroup = allLayersTopDown.filter { it.depthGroup == group }
                val collapsed = group in state.collapsedDepthGroups
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.08f))
                        .border(1.dp, accent.copy(alpha = if (layersInGroup.isNotEmpty()) 0.45f else 0.18f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { state.toggleDepthGroupCollapsed(group) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accent),
                        )
                        Text(
                            text = group.displayName.uppercase(),
                            color = accent,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.9.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${layersInGroup.size}",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (collapsed) "▸" else "▾",
                            color = accent.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                    if (!collapsed && layersInGroup.isNotEmpty()) {
                        for (layer in layersInGroup) {
                            DepthRailLayerRow(
                                layer = layer,
                                active = layer.id == state.activeLayerId,
                                hasCel = layer.celAt(state.currentFrame) != null,
                                onSelect = { state.activeLayerId = layer.id },
                                onAssign = { target ->
                                    state.setLayerDepthGroup(layer.id, target)
                                    onRequestRender()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DepthRailLayerRow(
    layer: Layer,
    active: Boolean,
    hasCel: Boolean,
    onSelect: () -> Unit,
    onAssign: (DepthGroup) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) Color(0x28FFFFFF) else Color(0x14000000))
            .clickable(onClick = onSelect)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (hasCel) Color.White else Color.White.copy(alpha = 0.25f)),
        )
        Text(
            text = layer.name,
            color = if (active) Color.White else Color.White.copy(alpha = 0.85f),
            fontSize = 9.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        for (target in listOf(DepthGroup.FOREGROUND, DepthGroup.MIDDLEGROUND, DepthGroup.BACKGROUND)) {
            val selected = layer.depthGroup == target
            val c = target.accentColor()
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) c.copy(alpha = 0.30f) else Color.Transparent)
                    .border(0.8.dp, c.copy(alpha = if (selected) 0.9f else 0.3f), RoundedCornerShape(6.dp))
                    .clickable { onAssign(target) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    text = target.shortLabel,
                    color = if (selected) Color.White else c.copy(alpha = 0.85f),
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

@Composable
private fun RailActionPill(
    label: String,
    accent: Color,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.28f) else Color(0x1CFFFFFF))
            .border(1.dp, accent.copy(alpha = if (active) 0.95f else 0.42f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) Color.White else accent.copy(alpha = 0.92f),
            fontSize = 8.2.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.6.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun ParallaxOrbitPad(
    parallaxX: Float,
    parallaxY: Float,
    onShift: (Float, Float) -> Unit,
    onReset: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x28000000))
            .border(1.dp, Color(0x55B794F6), RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "PREVIEW ONLY · EXPORT UNCHANGED",
                color = Color(0xFFB794F6),
                fontSize = 7.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.6.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "RESET",
                color = Color(0xFF4DF3FF),
                fontSize = 8.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onReset)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x36140A24))
                .border(1.dp, Color(0x444DF3FF), RoundedCornerShape(10.dp))
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val nx = ((change.position.x / size.width.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1f, 1f)
                        val ny = (1f - (change.position.y / size.height.coerceAtLeast(1)) * 2f).coerceIn(-1f, 1f)
                        onShift(nx, ny)
                    }
                },
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                drawLine(Color(0x33FFFFFF), Offset(0f, cy), Offset(size.width, cy), strokeWidth = 1f)
                drawLine(Color(0x33FFFFFF), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1f)
                val dotX = ((parallaxX + 1f) * 0.5f) * size.width
                val dotY = ((1f - parallaxY) * 0.5f) * size.height
                drawLine(Color(0x884DF3FF), Offset(cx, cy), Offset(dotX, dotY), strokeWidth = 2f)
                drawCircle(Color(0x554DF3FF), radius = 11.dp.toPx(), center = Offset(dotX, dotY))
                drawCircle(Color.White, radius = 4.dp.toPx(), center = Offset(dotX, dotY))
            }
        }
        Spacer(modifier = Modifier.height(0.dp))
    }
}
