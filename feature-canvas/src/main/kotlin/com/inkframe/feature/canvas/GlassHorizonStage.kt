package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.inkframe.core.model.GlassCommandPolicy
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ClosedBetaStage(
    state: StudioState,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    canvasWidth: Dp,
    canvasHeight: Dp,
    frameWidth: Dp,
    frameHeight: Dp,
    showAllRings: Boolean,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    onMoveFrame: (from: Int, to: Int) -> Unit,
    onResizeStageDelta: (dwPx: Float, dhPx: Float, proportional: Boolean) -> Unit,
    onRotateDeltaDeg: (Float) -> Unit,
    onResetRotation: () -> Unit,
    onCanvasReady: (CanvasView) -> Unit,
    onArtworkChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCircular = state.project.canvas.isCircular
    var hostView by remember { mutableStateOf<CanvasView?>(null) }

    Box(modifier.size(frameWidth, frameHeight), contentAlignment = Alignment.Center) {
        ClosedBetaFrameBoard(
            state = state,
            palette = palette,
            rippleController = rippleController,
            width = frameWidth,
            height = frameHeight,
            showAllRings = showAllRings,
            circular = isCircular,
            onFrame = onFrame,
            onAddFrame = onAddFrame,
            onMoveFrame = onMoveFrame,
            modifier = Modifier.align(Alignment.Center),
        )
        val frameShape = if (isCircular) CircleShape else RoundedCornerShape(30.dp)
        val paperShape = if (isCircular) CircleShape else RoundedCornerShape(16.dp)
        Box(
            modifier = Modifier
                .size(frameWidth, frameHeight)
                .shadow(32.dp, frameShape, clip = false, ambientColor = Color(0xCC14000E), spotColor = Color(0xE614000E))
                .clip(frameShape)
                .background(
                    UiBrush.linearGradient(
                        colors = listOf(
                            palette.glassStrong,
                            palette.rim.copy(alpha = 0.28f),
                            palette.glassFill,
                            Color(0x6614000E),
                        ),
                    ),
                )
                .border(1.dp, palette.rose.copy(alpha = 0.72f), frameShape)
                .padding(GlassHorizonLayout.FRAME_PADDING_DP.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(1.2.dp, palette.rim.copy(alpha = 0.55f), frameShape)
                    .padding(1.5.dp)
                    .border(0.8.dp, Color.White.copy(alpha = 0.18f), frameShape),
            )
            Box(
                modifier = Modifier
                    .size(canvasWidth, canvasHeight)
                    .align(Alignment.Center)
                    .shadow(18.dp, paperShape, clip = false)
                    .clip(paperShape)
                    .border(1.dp, Color(0x6614000E), paperShape),
            ) {
                // Pure OpenGL TextureView render surface (does not handle touches directly)
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        CanvasView(
                            context = context,
                            canvasWidth = state.project.canvas.widthPx,
                            canvasHeight = state.project.canvas.heightPx,
                            sceneProvider = { state.drawSpecsSnapshot },
                            backgroundColorProvider = { state.backgroundColorSnapshot },
                            strokeConfig = {
                                val target = state.prepareActiveCel()
                                CanvasView.StrokeConfig(
                                    targetSurfaceId = target.surfaceId,
                                    brush = state.brush,
                                    color = state.color,
                                    targetWasCreated = target.wasCreated,
                                    rollbackTarget = target.rollback,
                                )
                            },
                            onEngineReady = state::bindEngine,
                        ).also { view ->
                            hostView = view
                            onCanvasReady(view)
                            view.setShowChecker(state.showChecker)
                            view.setCircularMask(isCircular)
                            state.onUiInvalidate = { view.post { view.requestRender() } }
                            state.postEngineWork = { block -> view.runOnEngine(block) }
                            view.onViewportChanged = { scale, rotationRad ->
                                view.post { state.setViewportMetrics(scale, rotationRad) }
                            }
                            view.onContextRestored = { view.requestRender() }
                            view.onArtworkChanged = onArtworkChanged
                            view.onColorSampled = { sampled ->
                                state.eyedropperActive = false
                                view.eyedropperActive = false
                                sampled?.let { state.commitColor(it.withAlpha(1f)) }
                            }
                            view.onFilled = {
                                state.fillActive = false
                                view.fillActive = false
                            }
                        }
                    },
                    update = { view ->
                        hostView = view
                        view.eyedropperActive = state.eyedropperActive
                        view.fillActive = state.fillActive
                        view.setShowChecker(state.showChecker)
                        view.setCircularMask(isCircular)
                    },
                )

                // Dedicated sibling Compose touch-capture layer scoped strictly to the paper box.
                // Receives every raw Android MotionEvent (finger, S Pen, historical points, pressure,
                // tilt, orientation, eraser, 2-finger pinch/rotate/pan) without AndroidViewHolder
                // competition or spurious ACTION_CANCEL events.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInteropFilter { motionEvent ->
                            hostView?.handleCanvasMotionEvent(motionEvent) ?: false
                        },
                )
            }
        }

        // Four corner scale handles, four side reshape handles, and top-bezel rotate handle
        if (!state.zenMode) {
            StageResizeAndRotateHandles(
                palette = palette,
                rippleController = rippleController,
                rotationDeg = state.rotationDegrees,
                onResize = onResizeStageDelta,
                onRotateDeltaDeg = onRotateDeltaDeg,
                onResetRotation = onResetRotation,
            )
        }
    }
}

@Composable
private fun BoxScope.StageResizeAndRotateHandles(
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    rotationDeg: Float,
    onResize: (dwPx: Float, dhPx: Float, proportional: Boolean) -> Unit,
    onRotateDeltaDeg: (Float) -> Unit,
    onResetRotation: () -> Unit,
) {
    // 4 Corner handles (proportional scale)
    CornerHandle(Alignment.TopStart, (-10).dp, (-10).dp, RoundedCornerShape(topStart = 10.dp), palette, rippleController) { dx, dy ->
        onResize(-dx * 2f, -dy * 2f, true)
    }
    CornerHandle(Alignment.TopEnd, 10.dp, (-10).dp, RoundedCornerShape(topEnd = 10.dp), palette, rippleController) { dx, dy ->
        onResize(dx * 2f, -dy * 2f, true)
    }
    CornerHandle(Alignment.BottomStart, (-10).dp, 10.dp, RoundedCornerShape(bottomStart = 10.dp), palette, rippleController) { dx, dy ->
        onResize(-dx * 2f, dy * 2f, true)
    }
    CornerHandle(Alignment.BottomEnd, 10.dp, 10.dp, RoundedCornerShape(bottomEnd = 10.dp), palette, rippleController) { dx, dy ->
        onResize(dx * 2f, dy * 2f, true)
    }

    // 4 Side handles (axis reshape)
    SideHandle(Alignment.TopCenter, 0.dp, (-8).dp, 46.dp, 14.dp, palette, rippleController) { _, dy ->
        onResize(0f, -dy * 2f, false)
    }
    SideHandle(Alignment.BottomCenter, 0.dp, 8.dp, 46.dp, 14.dp, palette, rippleController) { _, dy ->
        onResize(0f, dy * 2f, false)
    }
    SideHandle(Alignment.CenterStart, (-8).dp, 0.dp, 14.dp, 46.dp, palette, rippleController) { dx, _ ->
        onResize(-dx * 2f, 0f, false)
    }
    SideHandle(Alignment.CenterEnd, 8.dp, 0.dp, 14.dp, 46.dp, palette, rippleController) { dx, _ ->
        onResize(dx * 2f, 0f, false)
    }

    // Dedicated Rotate Handle (drag horizontally to spin the canvas smoothly; tap to snap 0°)
    val degInt = rotationDeg.roundToInt()
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .offset(x = 76.dp, y = (-20).dp)
            .height(22.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0x6614000E))
            .border(
                width = 1.dp,
                brush = UiBrush.linearGradient(listOf(Color(0x994DF3FF), palette.rim, Color(0x99FF5CA8))),
                shape = RoundedCornerShape(11.dp),
            )
            .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onRotateDeltaDeg(dragAmount.x * 0.35f)
                }
            }
            .clickable(onClick = onResetRotation)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (degInt == 0) "↻ ROTATE" else "↻ ${degInt}°",
            color = Color.White,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.8.sp,
        )
    }
}

@Composable
private fun BoxScope.CornerHandle(
    alignment: Alignment,
    offsetX: Dp,
    offsetY: Dp,
    shape: RoundedCornerShape,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    onDrag: (Float, Float) -> Unit,
) {
    Box(
        modifier = Modifier
            .align(alignment)
            .offset(x = offsetX, y = offsetY)
            .size(26.dp)
            .clip(shape)
            .background(palette.glassFill)
            .border(1.8.dp, palette.rim.copy(alpha = 0.85f), shape)
            .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
            .pointerInput(alignment) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            },
    )
}

@Composable
private fun BoxScope.SideHandle(
    alignment: Alignment,
    offsetX: Dp,
    offsetY: Dp,
    width: Dp,
    height: Dp,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    onDrag: (Float, Float) -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .align(alignment)
            .offset(x = offsetX, y = offsetY)
            .size(width, height)
            .clip(shape)
            .background(palette.glassFill)
            .border(1.4.dp, palette.rim.copy(alpha = 0.72f), shape)
            .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
            .pointerInput(alignment) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            },
    )
}

@Composable
internal fun ClosedBetaFrameBoard(
    state: StudioState,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    width: Dp,
    height: Dp,
    showAllRings: Boolean,
    circular: Boolean = false,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    onMoveFrame: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val capacity = 120
    val slotCount = GlassCommandPolicy.visibleSlots(
        frameCount = state.scene.frameCount,
        minimumWhenExpanded = 24,
        capacity = capacity,
        showAllRings = showAllRings,
    )
    val slotPoints = remember(slotCount, width, height, circular) {
        List(slotCount) { idx -> betaPerimeterPoint(idx, slotCount, width, height, circular) }
    }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }

    Box(modifier.size(width, height)) {
        repeat(slotCount) { index ->
            val point = slotPoints[index]
            val existing = index < state.scene.frameCount
            val next = index == state.scene.frameCount && state.scene.frameCount < capacity
            val current = existing && index == state.currentFrame
            val filled = existing && state.activeLayer.cels.containsKey(index)
            val isDragged = draggingIndex == index
            val slotSize = if (current || isDragged) 26.dp else 20.dp
            val shape = RoundedCornerShape(6.dp)
            Box(
                modifier = Modifier
                    .offset(x = point.first - slotSize / 2, y = point.second - slotSize / 2)
                    .then(
                        if (isDragged) {
                            Modifier.offset { IntOffset(dragDelta.x.roundToInt(), dragDelta.y.roundToInt()) }
                        } else {
                            Modifier
                        },
                    )
                    .size(slotSize)
                    .shadow(if (current || isDragged) 14.dp else 5.dp, shape, clip = false)
                    .clip(shape)
                    .background(
                        when {
                            isDragged -> UiBrush.linearGradient(listOf(Color(0xFF4DF3FF), palette.accent))
                            current -> UiBrush.linearGradient(listOf(palette.blush, palette.accent))
                            filled -> UiBrush.linearGradient(listOf(palette.rose.copy(alpha = .72f), palette.accentDeep.copy(alpha = .52f)))
                            next -> UiBrush.linearGradient(listOf(palette.glassStrong, palette.accent.copy(alpha = .34f)))
                            existing -> UiBrush.linearGradient(listOf(Color(0x3DFFF0F3), Color(0x3814000E)))
                            else -> UiBrush.linearGradient(listOf(Color(0x18FFF0F3), Color(0x1114000E)))
                        },
                    )
                    .border(if (current || isDragged) 2.dp else 1.dp, if (current || isDragged) Color.White else palette.stroke, shape)
                    .prismaticTapFeedback(rippleController, maxRadiusDp = 56.dp)
                    .then(
                        if (existing && state.scene.frameCount > 1) {
                            Modifier.pointerInput(index, state.scene.frameCount, slotPoints) {
                                detectDragGestures(
                                    onDragStart = {
                                        draggingIndex = index
                                        dragDelta = Offset.Zero
                                    },
                                    onDragEnd = {
                                        val originX = with(density) { point.first.toPx() }
                                        val originY = with(density) { point.second.toPx() }
                                        val dropX = originX + dragDelta.x
                                        val dropY = originY + dragDelta.y
                                        var bestIdx = index
                                        var bestDist = Float.POSITIVE_INFINITY
                                        for (candidate in 0 until state.scene.frameCount) {
                                            val cp = slotPoints[candidate]
                                            val cx = with(density) { cp.first.toPx() }
                                            val cy = with(density) { cp.second.toPx() }
                                            val dist = hypot((dropX - cx).toDouble(), (dropY - cy).toDouble()).toFloat()
                                            if (dist < bestDist) {
                                                bestDist = dist
                                                bestIdx = candidate
                                            }
                                        }
                                        draggingIndex = -1
                                        dragDelta = Offset.Zero
                                        if (bestIdx != index) onMoveFrame(index, bestIdx)
                                    },
                                    onDragCancel = {
                                        draggingIndex = -1
                                        dragDelta = Offset.Zero
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragDelta += amount
                                    },
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
                    .clickable(enabled = existing || next) { if (existing) onFrame(index) else onAddFrame() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (existing) "${index + 1}" else if (next) "+" else "",
                    color = if (current || isDragged) Color.White else Color.White.copy(alpha = if (existing) 0.92f else 0.7f),
                    fontSize = if (next) 11.sp else if (current) 9.sp else 8.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
                if (existing && GlassCommandPolicy.holdIndicatorVisible(state.scene.holdAt(index))) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 1.dp, y = (-1).dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(palette.blush)
                            .border(1.dp, palette.rose, CircleShape),
                    )
                }
            }
        }
        val atCapacity = state.scene.frameCount >= capacity
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 26.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (atCapacity) palette.accent.copy(alpha = 0.78f) else Color(0x6614000E))
                .border(1.dp, if (atCapacity) palette.rim else palette.stroke, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = if (atCapacity) "${state.currentFrame + 1} / $capacity MAX" else "${state.currentFrame + 1} / ${state.scene.frameCount} · $capacity",
                color = Color.White,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.1.sp,
            )
        }
    }
}

internal fun betaPerimeterPoint(
    index: Int,
    count: Int,
    width: Dp,
    height: Dp,
    circular: Boolean = false,
): Pair<Dp, Dp> {
    val w = width.value
    val h = height.value
    if (circular) {
        val theta = (-PI / 2.0) + (2.0 * PI * (index + 0.5) / count.coerceAtLeast(1).toDouble())
        val cx = w * 0.5f + cos(theta).toFloat() * (w * 0.5f)
        val cy = h * 0.5f + sin(theta).toFloat() * (h * 0.5f)
        return cx.dp to cy.dp
    }
    val perimeter = 2f * (w + h)
    var d = ((index + 0.5f) / count.toFloat()) * perimeter
    return when {
        d <= w -> d.dp to 0.dp
        d <= w + h -> {
            d -= w
            width to d.dp
        }
        d <= 2f * w + h -> {
            d -= w + h
            (w - d).dp to height
        }
        else -> {
            d -= 2f * w + h
            0.dp to (h - d).dp
        }
    }
}

/**
 * Floating, freely draggable frosted-glass timeline film rail — NEVER pinned to the bottom
 * of the screen. Drag by its grip handle anywhere in the workspace, scrub across proportional
 * held-frame segments, or collapse via the top TIMELINE pill.
 */
@Composable
internal fun FloatingGlassTimeline(
    state: StudioState,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    baseX: Dp,
    baseY: Dp,
    barWidth: Dp,
    maxWidth: Dp,
    maxHeight: Dp,
    dragOffsetPx: Offset,
    onDragOffsetChange: (Offset) -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var liveX by remember(dragOffsetPx.x) { mutableFloatStateOf(dragOffsetPx.x) }
    var liveY by remember(dragOffsetPx.y) { mutableFloatStateOf(dragOffsetPx.y) }
    val minX = with(density) { (12.dp - baseX).toPx() }
    val maxX = with(density) { (maxWidth - barWidth - 12.dp - baseX).toPx().coerceAtLeast(minX) }
    val minY = with(density) { (12.dp - baseY).toPx() }
    val maxY = with(density) { (maxHeight - 64.dp - baseY).toPx().coerceAtLeast(minY) }

    val frameCount = state.scene.frameCount.coerceAtLeast(1)
    val holds = remember(state.scene.holds, frameCount) {
        List(frameCount) { i -> state.scene.holdAt(i).coerceAtLeast(1) }
    }
    val totalTicks = holds.sum().coerceAtLeast(1)
    val shape = RoundedCornerShape(24.dp)

    Row(
        modifier = modifier
            .offset(x = baseX, y = baseY)
            .offset { IntOffset(liveX.roundToInt(), liveY.roundToInt()) }
            .width(barWidth)
            .height(56.dp)
            .shadow(16.dp, shape, clip = false)
            .clip(shape)
            .background(UiBrush.verticalGradient(listOf(Color(0x6814000E), Color(0x4C14000E))))
            .border(
                width = 1.dp,
                brush = UiBrush.linearGradient(listOf(Color(0x664DF3FF), palette.stroke, Color(0x66FF5CA8))),
                shape = shape,
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Dedicated drag grip so the artist can float the timeline anywhere off the bottom
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0x33FFF0F3))
                .border(1.dp, palette.stroke.copy(alpha = 0.5f), CircleShape)
                .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
                .pointerInput(minX, maxX, minY, maxY) {
                    detectDragGestures(
                        onDragEnd = { onDragOffsetChange(Offset(liveX, liveY)) },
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
            Text("⋮⋮", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
        }

        RailStepButton(palette = palette, rippleController = rippleController, onClick = onPrevious) {
            RailChevronIcon(forward = false)
        }
        RailStepButton(palette = palette, rippleController = rippleController, selected = state.isPlaying, onClick = onTogglePlay) {
            RailPlayIcon(playing = state.isPlaying)
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(26.dp)
                .pointerInput(frameCount, totalTicks, holds) {
                    if (frameCount <= 0) return@pointerInput
                    val trackWidth = size.width.toFloat().coerceAtLeast(1f)
                    fun seekAt(x: Float) {
                        val frac = (x / trackWidth).coerceIn(0f, 0.9999f)
                        val targetTick = frac * totalTicks
                        var acc = 0
                        var chosen = frameCount - 1
                        for (i in 0 until frameCount) {
                            acc += holds[i]
                            if (targetTick < acc) {
                                chosen = i
                                break
                            }
                        }
                        onFrame(chosen)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        seekAt(down.position.x)
                        drag(down.id) { change ->
                            seekAt(change.position.x)
                            change.consume()
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0x34FFF0F3))
                    .border(1.dp, palette.stroke.copy(alpha = 0.45f), RoundedCornerShape(9.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (i in 0 until frameCount) {
                    val weight = holds[i].toFloat()
                    val isCurrent = i == state.currentFrame
                    val isHeld = holds[i] > 1
                    val hasArt = state.activeLayer.cels.containsKey(i)
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .fillMaxHeight()
                            .background(
                                when {
                                    isCurrent -> palette.accent.copy(alpha = 0.72f)
                                    isHeld -> palette.accent.copy(alpha = 0.34f)
                                    hasArt -> palette.rose.copy(alpha = 0.38f)
                                    else -> Color.Transparent
                                },
                            )
                            .border(0.5.dp, Color(0x662A001A)),
                    )
                }
            }

            var startTick = 0
            for (i in 0 until state.currentFrame.coerceIn(0, frameCount - 1)) {
                startTick += holds[i]
            }
            val currentSpan = holds[state.currentFrame.coerceIn(0, frameCount - 1)]
            val centerFraction = (startTick + currentSpan * 0.5f) / totalTicks.toFloat()
            val knobSize = 22.dp
            val knobX = (maxWidth * centerFraction - knobSize / 2).coerceIn(0.dp, (maxWidth - knobSize).coerceAtLeast(0.dp))
            Box(
                modifier = Modifier
                    .offset(x = knobX)
                    .size(knobSize)
                    .concaveFrostedPuck(palette = palette, active = true),
            )
        }

        RailStepButton(palette = palette, rippleController = rippleController, onClick = onNext) {
            RailChevronIcon(forward = true)
        }
        RailStepButton(palette = palette, rippleController = rippleController, onClick = onAddFrame) {
            Text("+", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black)
        }
        Text(
            text = "${state.currentFrame + 1}/$frameCount",
            color = palette.dim,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(46.dp),
        )
        RailStepButton(palette = palette, rippleController = rippleController, onClick = onClose) {
            Text("×", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun RailStepButton(
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    selected: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .concaveFrostedPuck(palette = palette, active = selected)
            .clip(CircleShape)
            .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
