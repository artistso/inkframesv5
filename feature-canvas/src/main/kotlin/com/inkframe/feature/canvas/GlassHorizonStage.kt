package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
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
import androidx.compose.ui.platform.testTag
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
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.rememberUpdatedState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ClosedBetaStage(
    state: StudioState,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    plan: WorkspaceLayout,
    showAllRings: Boolean,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    onMoveFrame: (from: Int, to: Int) -> Unit,
    onResizeStage: (StageSize) -> Unit,
    onRotateDeltaDeg: (Float) -> Unit,
    onResetRotation: () -> Unit,
    onCanvasReady: (CanvasView) -> Unit,
    onArtworkChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCircular = state.project.canvas.isCircular
    var hostView by remember { mutableStateOf<CanvasView?>(null) }

    val resize = remember(state.activation, plan.stage, plan.limits, isCircular, LocalDensity.current.density) {
        StageResize(plan.stage, plan.limits)
    }
    val canvasWidth = resize.preview.width.dp
    val canvasHeight = resize.preview.height.dp
    val frameWidth = canvasWidth + 28.dp
    val frameHeight = canvasHeight + 28.dp
    val top = plan.top.dp + (plan.paperH.dp - canvasHeight) / 2
    val compact = plan.compact

    Box(modifier.offset(y = top).size(frameWidth, frameHeight).testTag("studio-frame"),
        contentAlignment = Alignment.Center) {
        val showBoard = hostView?.moveEditor == null && !state.zenMode
        if (showBoard) ClosedBetaFrameBoard(
            state = state,
            palette = palette,
            width = frameWidth,
            height = frameHeight,
            showAllRings = showAllRings,
            circular = isCircular,
            showCounter = !compact,
            onFrame = onFrame,
            onAddFrame = onAddFrame,
            onMoveFrame = onMoveFrame,
            modifier = Modifier.align(Alignment.Center),
        )
        // A rounded glass frame always surrounds the document. Fit the paper inside
        // it so changing one resize handle reveals glass instead of opaque GL bars.
        val frameShape = RoundedCornerShape(30.dp)
        val paperAspect = if (isCircular) 1f else state.project.canvas.aspectRatio
        val paperWidth = minOf(canvasWidth, canvasHeight * paperAspect)
        val paperHeight = minOf(canvasHeight, canvasWidth / paperAspect)
        val paperShape = if (isCircular) CircleShape else RoundedCornerShape(16.dp)
        Box(
            modifier = Modifier
                .size(frameWidth, frameHeight)
                .shadow(28.dp, frameShape, clip = false)
                .clip(frameShape)
                .background(UiBrush.linearGradient(listOf(palette.glassStrong, palette.glassFill, Color(0x5514000E))))
                .border(1.dp, palette.stroke, frameShape)
                .padding(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(paperWidth, paperHeight)
                    .align(Alignment.Center)
                    .clip(paperShape)
                    .border(1.dp, Color(0x6614000E), paperShape),
            ) {
                // Preview by scaling the existing texture. Reallocating the EGL window on
                // every drag sample made it lag behind the handles. Only UP commits a size.
                val surfaceW = minOf(plan.paperW, plan.paperH * paperAspect)
                val surfaceH = minOf(plan.paperH, plan.paperW / paperAspect)
                val scale = paperWidth.value / surfaceW
                AndroidView(
                    modifier = Modifier.align(Alignment.Center).requiredSize(surfaceW.dp, surfaceH.dp)
                        .graphicsLayer(scaleX = scale, scaleY = scale),
                    factory = { context ->
                        CanvasView(
                            context = context,
                            canvasWidth = state.project.canvas.widthPx,
                            canvasHeight = state.project.canvas.heightPx,
                            sceneProvider = { state.drawSpecsSnapshot },
                            backgroundColorProvider = { state.backgroundColorSnapshot },
                            strokeConfig = {
                                CanvasView.StrokeConfig(
                                    targetSurfaceId = state.ensureActiveCel(),
                                    brush = state.brush,
                                    color = state.color,
                                )
                            },
                            onEngineReady = state::bindEngine,
                            model = { state.project },
                            activation = { state.activation },
                            publishArchive = state::publishArchive,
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
                        .testTag("studio-paper")
                        .pointerInteropFilter { motionEvent ->
                            if (motionEvent.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                                if (resize.active != null) return@pointerInteropFilter false
                                if (state.isPlaying) state.stop()
                                if (state.activeLayer.locked && hostView?.handTool != true && !state.eyedropperActive) {
                                    state.statusMessage = "Unlock this layer to draw"
                                    return@pointerInteropFilter false
                                }
                            }
                            hostView?.handleCanvasMotionEvent(motionEvent) ?: false
                        },
                )
                hostView?.let { view -> view.moveEditor?.let { MoveOutline(it, view) } }
            }
        }

        // Four corner scale handles, four side reshape handles, and top-bezel rotate handle
        if (showBoard && !compact) {
            StageResizeAndRotateHandles(
                palette = palette,
                rippleController = rippleController,
                rotationDeg = state.rotationDegrees,
                resize = resize,
                canResize = { hostView?.canSwitchPaper == true && !state.isBusy && !state.archivePublishing },
                onResize = onResizeStage,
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
    resize: StageResize,
    canResize: () -> Boolean,
    onResize: (StageSize) -> Unit,
    onRotateDeltaDeg: (Float) -> Unit,
    onResetRotation: () -> Unit,
) {
    for (grip in StageGrip.entries) {
        ResizeHandle(grip, resize, palette, canResize, onResize)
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
private fun BoxScope.ResizeHandle(
    grip: StageGrip,
    resize: StageResize,
    palette: BetaPalette,
    canResize: () -> Boolean,
    onResize: (StageSize) -> Unit,
) {
    val alignment = when (grip) {
        StageGrip.NW -> Alignment.TopStart
        StageGrip.NE -> Alignment.TopEnd
        StageGrip.SW -> Alignment.BottomStart
        StageGrip.SE -> Alignment.BottomEnd
        StageGrip.N -> Alignment.TopCenter
        StageGrip.S -> Alignment.BottomCenter
        StageGrip.W -> Alignment.CenterStart
        StageGrip.E -> Alignment.CenterEnd
    }
    val active = resize.active == grip
    val corner = grip.horizontal != 0 && grip.vertical != 0
    val visualW = if (corner) 26.dp else if (grip.horizontal == 0) 46.dp else 14.dp
    val visualH = if (corner) 26.dp else if (grip.vertical == 0) 46.dp else 14.dp
    val shape = RoundedCornerShape(if (corner) 6.dp else 8.dp)
    val currentCommit by rememberUpdatedState(onResize)
    val allowed by rememberUpdatedState(canResize)
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Keep the hard hit area inside the 14 dp bezel. Compose can extend touch
    // slop outwards without taking priority over direct hits on the paper.
    val offset = 14.dp
    Box(
        modifier = Modifier.align(alignment)
            .offset(x = offset * grip.horizontal, y = offset * grip.vertical)
            .size(maxOf(28.dp, visualW), maxOf(28.dp, visualH))
            .testTag("stage-resize-${grip.name}")
            .onGloballyPositioned { coords = it }
            .pointerInput(grip, resize) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val anchor = coords?.takeIf { it.isAttached }?.localToRoot(down.position)
                        ?: return@awaitEachGesture
                    if (!allowed() || !resize.begin(grip, anchor.x / density, anchor.y / density)) {
                        return@awaitEachGesture
                    }
                    down.consume()
                    try {
                        while (true) {
                            val changes = awaitPointerEvent().changes
                            val change = changes.singleOrNull() ?: break
                            if (change.id != down.id || change.isConsumed || !allowed()) break
                            val point = coords?.takeIf { it.isAttached }?.localToRoot(change.position) ?: break
                            change.consume()
                            if (!change.pressed) {
                                resize.finish(point.x / density, point.y / density)?.let(currentCommit)
                                break
                            }
                            resize.update(point.x / density, point.y / density)
                        }
                    } finally {
                        resize.cancel()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(visualW, visualH).clip(shape)
            .background(if (active) Color(0xFF82F1DE) else palette.glassFill)
            .border(if (active) 2.dp else 1.5.dp, if (active) Color.White else palette.rim.copy(alpha = .85f), shape))
    }
}

@Composable
internal fun ClosedBetaFrameBoard(
    state: StudioState,
    palette: BetaPalette,
    width: Dp,
    height: Dp,
    showAllRings: Boolean,
    circular: Boolean = false,
    showCounter: Boolean = true,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    onMoveFrame: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val count = state.scene.frameCount
    val points = remember(width, height, circular, density) {
        val w = width.value
        val h = height.value
        // Keep clear of the resize grips at corners and edge midpoints.
        val perimeter = if (circular) PI.toFloat() * minOf(w, h) else 2f * (w + h)
        val samples = (perimeter / 34f).toInt().coerceIn(4, 120)
        val candidates = List(samples) { betaPerimeterPoint(it, samples, width, height, circular) }
        val clear = candidates.filter { (x, y) ->
            val nearSide = minOf(x.value, w - x.value) < 24f
            val nearEnd = minOf(y.value, h - y.value) < 24f
            !(nearSide && nearEnd || nearSide && abs(y.value - h / 2) < 38f ||
                nearEnd && abs(x.value - w / 2) < 38f ||
                y.value < 16f && abs(x.value - w / 2 - 76f) < 36f)
        }.ifEmpty { candidates }
        clear.map { (x, y) -> with(density) { FramePoint(x.toPx(), y.toPx()) } }
    }
    val first = firstVisibleFrame(state.currentFrame, points.size)
    val existingCount = (count - first).coerceIn(0, points.size)
    val slotCount = GlassCommandPolicy.visibleSlots(count - first, 24, points.size, showAllRings)
    val session = remember(state.activation, state.scene.id, count, points, first, slotCount) { Any() }
    var source by remember(session) { mutableIntStateOf(-1) }
    var target by remember(session) { mutableIntStateOf(-1) }
    val move by rememberUpdatedState(onMoveFrame)
    val radius = with(density) { 17.dp.toPx() }
    val cyan = Color(0xFF73EBF5)
    val ink = Color(0xFF201621)

    Box(modifier.size(width, height).zIndex(1f)) {
        repeat(slotCount) { slot ->
            val index = first + slot
            val point = points[slot]
            val existing = index < count
            val next = index == count
            val current = existing && index == state.currentFrame
            val filled = existing && state.activeLayer.cels.containsKey(index)
            val isDragged = source == slot
            val destination = target == slot && !isDragged
            val slotSize = 26.dp
            val shape = if (circular) CircleShape else RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset((point.x - slotSize.toPx() / 2).roundToInt(),
                            (point.y - slotSize.toPx() / 2).roundToInt())
                    }
                    .size(slotSize)
                    .clip(shape)
                    .background(when {
                        destination -> cyan
                        isDragged -> ink
                        current -> palette.rose
                        filled -> palette.accentDeep
                        existing || next -> palette.violet.copy(alpha = .95f)
                        else -> Color(0x551D1720)
                    })
                    .border(
                        if (isDragged || destination) 2.dp else 1.dp,
                        when {
                            isDragged || destination -> cyan
                            current -> Color.White
                            existing || next -> palette.stroke
                            else -> Color.White.copy(alpha = .12f)
                        }, shape,
                    )
                    .then(if (existing && count > 1) {
                        Modifier.pointerInput(session, slot) {
                            // The hit box stays fixed. Use the pointer in board coordinates,
                            // including grab offset and the distance consumed by touch slop.
                            fun clearDrag() {
                                if (source == slot) {
                                    source = -1
                                    target = -1
                                }
                            }
                            try {
                                detectDragGestures(
                                    onDragStart = {
                                        if (source == -1 && !state.archivePublishing) {
                                            state.stop()
                                            source = slot
                                            target = slot
                                        }
                                    },
                                    onDragEnd = {
                                        if (source == slot) {
                                            val drop = target
                                            clearDrag()
                                            if (drop >= 0 && drop != slot && !state.archivePublishing) {
                                                move(index, first + drop)
                                            }
                                        }
                                    },
                                    onDragCancel = { clearDrag() },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        if (source == slot) {
                                            target = frameTarget(points, existingCount,
                                                point.x + change.position.x - size.width / 2f,
                                                point.y + change.position.y - size.height / 2f, radius)
                                        }
                                    },
                                )
                            } finally {
                                clearDrag()
                            }
                        }
                    } else Modifier)
                    .clickable(enabled = existing || next) { if (existing) onFrame(index) else onAddFrame() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (existing) "${index + 1}" else if (next) "+" else "",
                    color = if (destination || current && !isDragged) ink else Color.White,
                    fontSize = if (index >= 99) 10.sp else 12.sp,
                    maxLines = 1,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
                if (existing && GlassCommandPolicy.holdIndicatorVisible(state.scene.holdAt(index))) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 1.dp, y = (-1).dp)
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(palette.rose),
                    )
                }
            }
        }
        val hint = when {
            source < 0 -> "${state.currentFrame + 1} / $count  ·  ×${state.currentHold}"
            target < 0 || target == source -> "Release to cancel"
            else -> "Move ${first + source + 1} → ${first + target + 1}"
        }
        if (showCounter) Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 40.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(ink)
                .border(1.dp, if (source >= 0) cyan else palette.stroke, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = hint,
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
        val radius = minOf(w, h) * 0.5f
        val cx = w * 0.5f + cos(theta).toFloat() * radius
        val cy = h * 0.5f + sin(theta).toFloat() * radius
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
 * Starts below the canvas. The grip floats the rail and snaps back to the dock on release.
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
    val minX = with(density) { (12.dp - baseX).toPx() }
    val maxX = with(density) { (maxWidth - barWidth - 12.dp - baseX).toPx().coerceAtLeast(minX) }
    val minY = with(density) { (64.dp - baseY).toPx() }
    val maxY = with(density) { (maxHeight - 60.dp - baseY).toPx().coerceAtLeast(minY) }

    val saved = Offset(dragOffsetPx.x.coerceIn(minX, maxX), dragOffsetPx.y.coerceIn(minY, maxY))
    var liveX by remember(saved, minX, maxX, minY, maxY) { mutableFloatStateOf(saved.x) }
    var liveY by remember(saved, minX, maxX, minY, maxY) { mutableFloatStateOf(saved.y) }
    val frameCount = state.scene.frameCount.coerceAtLeast(1)
    val holds = remember(state.scene.holds, frameCount) {
        List(frameCount) { i -> state.scene.holdAt(i).coerceAtLeast(1) }
    }
    val track = remember(holds) { FrameTrack(holds) }
    val seek by rememberUpdatedState(onFrame)
    val compact = barWidth < 420.dp
    val shape = RoundedCornerShape(24.dp)

    Row(
        modifier = modifier
            .offset(x = baseX, y = baseY)
            .offset { IntOffset(liveX.roundToInt(), liveY.roundToInt()) }
            .width(barWidth)
            .height(48.dp)
            .shadow(16.dp, shape, clip = false)
            .clip(shape)
            .background(UiBrush.verticalGradient(listOf(palette.violet.copy(alpha = .92f), Color(0xFA151520))))
            .border(
                width = 1.dp,
                brush = UiBrush.linearGradient(listOf(Color(0x664DF3FF), palette.stroke, Color(0x66FF5CA8))),
                shape = shape,
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 7.dp),
    ) {
        // Dedicated drag grip so the artist can float the timeline anywhere off the bottom
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0x33FFF0F3))
                .border(1.dp, palette.stroke.copy(alpha = 0.5f), CircleShape)
                .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
                .pointerInput(minX, maxX, minY, maxY, dragOffsetPx) {
                    detectDragGestures(
                        onDragEnd = {
                            liveX = snapToEdge(liveX, minX, maxX, 18.dp.toPx())
                            liveY = snapToEdge(liveY, minY, maxY, 18.dp.toPx())
                            if (kotlin.math.abs(liveX) < 18.dp.toPx()) liveX = 0f
                            if (kotlin.math.abs(liveY) < 18.dp.toPx()) liveY = 0f
                            onDragOffsetChange(Offset(liveX, liveY))
                        },
                        onDragCancel = { liveX = saved.x; liveY = saved.y },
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

        RailStepButton(palette = palette, rippleController = rippleController, enabled = state.currentFrame > 0, onClick = onPrevious) {
            RailChevronIcon(forward = false)
        }
        RailStepButton(palette = palette, rippleController = rippleController, selected = state.isPlaying, onClick = onTogglePlay) {
            RailPlayIcon(playing = state.isPlaying)
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
                .pointerInput(track, state.activation) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        state.stop()
                        var last = state.currentFrame
                        fun seekAt(x: Float, width: Int) {
                            val frame = track.frameAt(x, width.toFloat())
                            if (frame != last) {
                                last = frame
                                seek(frame)
                            }
                        }
                        seekAt(down.position.x, size.width)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.singleOrNull() ?: break
                            if (change.id != down.id || change.isConsumed) break
                            seekAt(change.position.x, size.width)
                            change.consume()
                            if (!change.pressed) break
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            // Drawing and hit testing share the same fractional edges, even below 1px per frame.
            val cels = state.activeLayer.cels
            val selected = state.currentFrame.coerceIn(0, frameCount - 1)
            Box(Modifier.fillMaxSize().padding(vertical = 10.dp)
                .clip(RoundedCornerShape(6.dp)).background(Color(0xFF534353))
                .drawBehind {
                    for (i in holds.indices) {
                        val left = track.fraction(i) * size.width
                        val right = track.fraction(i + 1) * size.width
                        val tint = when {
                            holds[i] > 1 -> palette.rose.copy(alpha = .74f)
                            i in cels -> palette.rose.copy(alpha = .34f)
                            else -> Color.Transparent
                        }
                        drawRect(tint, Offset(left, 0f), Size(right - left, size.height))
                        if (right - left > 4.dp.toPx()) {
                            drawLine(Color(0x99201621), Offset(left, 0f), Offset(left, size.height))
                        }
                    }
                })
            val center = (track.fraction(selected) + track.fraction(selected + 1)) / 2f
            Box(Modifier.offset(x = (this.maxWidth * center - 2.dp).coerceIn(0.dp, (this.maxWidth - 4.dp).coerceAtLeast(0.dp)))
                .width(4.dp).height(32.dp).background(Color(0xFF73EBF5), CircleShape))
        }

        RailStepButton(palette = palette, rippleController = rippleController, enabled = state.currentFrame < frameCount - 1, onClick = onNext) {
            RailChevronIcon(forward = true)
        }
        RailStepButton(palette = palette, rippleController = rippleController, onClick = onAddFrame) {
            Text("+", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black)
        }
        if (!compact) Text(
            text = "${state.currentFrame + 1}/$frameCount",
            color = palette.dim,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(64.dp),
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
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .alpha(if (enabled) 1f else .38f)
            .concaveFrostedPuck(palette = palette, active = selected)
            .clip(CircleShape)
            .then(if (enabled) Modifier.prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp) else Modifier)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
