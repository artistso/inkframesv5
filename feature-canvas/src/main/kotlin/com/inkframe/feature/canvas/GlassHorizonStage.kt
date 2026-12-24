package com.inkframe.feature.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.RequestDisallowInterceptTouchEvent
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
import com.inkframe.core.model.PlaybackOps
import com.inkframe.core.model.TimelineDrag
import kotlin.math.PI
import kotlin.math.cos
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
    onDuplicateFrameAt: (from: Int) -> Unit,
    onResizeStageDelta: (dwPx: Float, dhPx: Float, proportional: Boolean) -> Unit,
    onRotateDeltaDeg: (Float) -> Unit,
    onResetRotation: () -> Unit,
    onCanvasTouchBegan: () -> Unit,
    onLockedLayerTouch: () -> Unit,
    onCanvasReady: (CanvasView) -> Unit,
    onArtworkChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCircular = state.project.canvas.isCircular
    var hostView by remember { mutableStateOf<CanvasView?>(null) }
    val disallowIntercept = remember { RequestDisallowInterceptTouchEvent() }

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
            onDuplicateFrameAt = onDuplicateFrameAt,
            modifier = Modifier.align(Alignment.Center),
        )
        val frameShape = if (isCircular) CircleShape else RoundedCornerShape(30.dp)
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
                    .size(canvasWidth, canvasHeight)
                    .align(Alignment.Center)
                    .clip(paperShape)
                    .border(1.dp, Color(0x6614000E), paperShape),
            ) {
                // Pure OpenGL TextureView render surface (never competes for touches directly)
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        CanvasView(
                            context = context,
                            canvasWidth = state.project.canvas.widthPx,
                            canvasHeight = state.project.canvas.heightPx,
                            sceneProvider = { state.drawSpecsSnapshot },
                            backgroundColorProvider = { state.backgroundColorSnapshot },
                            strokeConfig = state::prepareStroke,
                            onEngineReady = state::bindEngine,
                        ).also { view ->
                            hostView = view
                            onCanvasReady(view)
                            view.setShowChecker(state.showChecker)
                            view.setCircularMask(isCircular)
                            view.onRequestDisallowIntercept = { disallow -> disallowIntercept(disallow) }
                            view.onCanvasTouchBegan = onCanvasTouchBegan
                            view.onLockedLayerTouch = onLockedLayerTouch
                            state.postUiWork = { block -> view.post(block) }
                            state.onUiInvalidate = { view.post { view.requestRender() } }
                            state.postEngineWork = { block -> view.runOnEngine(block) }
                            view.onViewportChanged = { scale, rotationRad, ax, ay, bx, by ->
                                view.post { state.setViewportMetrics(scale, rotationRad, ax, ay, bx, by) }
                            }
                            view.onSelectionChanged = { mask ->
                                state.setSelection(mask)
                                state.selectionToolActive = false
                                view.selectionActive = false
                            }
                            view.onContextRestored = { view.requestRender() }
                            view.prepareSave = state::prepareSave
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
                        view.onRequestDisallowIntercept = { disallow -> disallowIntercept(disallow) }
                        view.onCanvasTouchBegan = onCanvasTouchBegan
                        view.onLockedLayerTouch = onLockedLayerTouch
                        view.eyedropperActive = state.eyedropperActive
                        view.fillActive = state.fillActive
                        view.selectionActive = state.selectionToolActive
                        view.selectionShape = state.selectionShape
                        view.wandTolerance = state.wandTolerance
                        view.setShowChecker(state.showChecker)
                        view.setCircularMask(isCircular)
                    },
                )

                // Drawing guides + selection boundary (visual only; touches pass through
                // to the capture layer below because these canvases register no handlers).
                if (state.guideKind != com.inkframe.core.common.GuideKind.NONE) {
                    GuidesOverlay(
                        kind = state.guideKind,
                        canvasWidthPx = state.project.canvas.widthPx,
                        canvasHeightPx = state.project.canvas.heightPx,
                        ax = state.viewportAx, ay = state.viewportAy,
                        bx = state.viewportBx, by = state.viewportBy,
                        color = palette.rose,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                state.selectionMask?.let { mask ->
                    SelectionOverlay(
                        mask = mask,
                        ax = state.viewportAx, ay = state.viewportAy,
                        bx = state.viewportBx, by = state.viewportBy,
                        color = palette.rose,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (state.celTransformActive) {
                    // Interactive on-canvas Cel Pixel Transform Gizmo (translate, pinch-scale, twist-rotate, flip H/V)
                    CelTransformOverlay(
                        palette = palette,
                        rippleController = rippleController,
                        onCommit = { dxView, dyView, scale, rotationDeg, flipH, flipV ->
                            val view = hostView
                            val cel = state.activeLayer.cels[state.currentFrame]
                            if (view != null && cel != null && !state.activeLayer.locked) {
                                val deltaCanvas = view.viewDeltaToCanvasDelta(dxView, dyView)
                                view.applyCelTransform(
                                    surfaceId = cel.surfaceId,
                                    dxCanvasPx = deltaCanvas.x,
                                    dyCanvasPx = deltaCanvas.y,
                                    scaleX = scale,
                                    scaleY = scale,
                                    rotationRad = Math.toRadians(rotationDeg.toDouble()).toFloat(),
                                    flipH = flipH,
                                    flipV = flipV,
                                )
                            }
                            state.celTransformActive = false
                        },
                        onCancel = { state.celTransformActive = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    // Zero-delay Compose touch-capture layer with RequestDisallowInterceptTouchEvent
                    // locking onto PointerEventPass.Initial so strokes never cancel or lag.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInteropFilter(requestDisallowInterceptTouchEvent = disallowIntercept) { motionEvent ->
                                hostView?.handleCanvasMotionEvent(motionEvent) ?: false
                            },
                    )
                }
            }
        }

        // Optical stage frame resize & rotate arcs appear ONLY when explicitly activated,
        // keeping all 4 perimeter frame-slot edges 100% unobstructed during normal drawing.
        if (!state.zenMode && state.stageTransformActive) {
            StageResizeAndRotateHandles(
                palette = palette,
                rippleController = rippleController,
                rotationDeg = state.rotationDegrees,
                onResize = onResizeStageDelta,
                onRotateDeltaDeg = onRotateDeltaDeg,
                onResetRotation = onResetRotation,
                onDone = { state.stageTransformActive = false },
            )
        }
    }
}

/**
 * Interactive 2D Artwork / Cel Transform Gizmo:
 *  - 1-finger drag translates the active cel's artwork
 *  - 2-finger pinch & twist scales (`0.15x..5.0x`) and rotates (`-180°..+180°`) simultaneously
 *  - Corner optical pucks scale proportionally; top optical puck rotates with 1 finger
 *  - Concave frosted strip offers Flip H, Flip V, Rotate +90°, Reset, Cancel, and Commit (undoable!)
 */
@Composable
private fun CelTransformOverlay(
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    onCommit: (dxView: Float, dyView: Float, scale: Float, rotationDeg: Float, flipH: Boolean, flipV: Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dx by remember { mutableFloatStateOf(0f) }
    var dy by remember { mutableFloatStateOf(0f) }
    var scale by remember { mutableFloatStateOf(1f) }
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    var flipH by remember { mutableStateOf(false) }
    var flipV by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectTransformGestures(panZoomLock = false) { _, pan, zoom, rotation ->
                    dx += pan.x
                    dy += pan.y
                    scale = (scale * zoom).coerceIn(0.15f, 5.0f)
                    rotationDeg = ((rotationDeg + rotation + 180f) % 360f + 360f) % 360f - 180f
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f + dx
            val cy = size.height * 0.5f + dy
            val boxW = size.width * 0.68f * scale
            val boxH = size.height * 0.68f * scale
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)

            withTransform({
                translate(left = cx, top = cy)
                rotate(degrees = rotationDeg, pivot = Offset.Zero)
                scale(scaleX = if (flipH) -1f else 1f, scaleY = if (flipV) -1f else 1f, pivot = Offset.Zero)
            }) {
                // Prismatic transform cage + rule-of-thirds alignment reticle
                drawRect(
                    brush = UiBrush.linearGradient(listOf(Color(0xCC4DF3FF), palette.rim, Color(0xCCFF5CA8))),
                    topLeft = Offset(-boxW * 0.5f, -boxH * 0.5f),
                    size = androidx.compose.ui.geometry.Size(boxW, boxH),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dash),
                )
                drawLine(
                    color = Color(0x664DF3FF),
                    start = Offset(-18.dp.toPx(), 0f),
                    end = Offset(18.dp.toPx(), 0f),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0x66FF5CA8),
                    start = Offset(0f, -18.dp.toPx()),
                    end = Offset(0f, 18.dp.toPx()),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                // Top orientation stem + corner jewels
                drawLine(
                    color = Color(0xCC4DF3FF),
                    start = Offset(0f, -boxH * 0.5f),
                    end = Offset(0f, -boxH * 0.5f - 22.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(Color(0xFF4DF3FF), radius = 6.dp.toPx(), center = Offset(0f, -boxH * 0.5f - 24.dp.toPx()))
                listOf(
                    Offset(-boxW * 0.5f, -boxH * 0.5f),
                    Offset(boxW * 0.5f, -boxH * 0.5f),
                    Offset(-boxW * 0.5f, boxH * 0.5f),
                    Offset(boxW * 0.5f, boxH * 0.5f),
                ).forEach { corner ->
                    drawCircle(Color.White, radius = 5.dp.toPx(), center = corner)
                    drawCircle(palette.accent, radius = 3.dp.toPx(), center = corner)
                }
            }
        }

        // Compact floating frosted transform bar (top-center inside paper, never at screen bottom)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xB814000E))
                .border(
                    width = 1.dp,
                    brush = UiBrush.linearGradient(listOf(Color(0x884DF3FF), palette.rim, Color(0x88FF5CA8))),
                    shape = RoundedCornerShape(20.dp),
                )
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${(scale * 100).roundToInt()}% · ${rotationDeg.roundToInt()}°",
                color = palette.rose,
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            TransformIconButton(ActionIconKind.FLIP_H, palette, rippleController, active = flipH) { flipH = !flipH }
            TransformIconButton(ActionIconKind.FLIP_V, palette, rippleController, active = flipV) { flipV = !flipV }
            TransformIconButton(ActionIconKind.ROTATE_RIGHT, palette, rippleController) {
                rotationDeg = ((rotationDeg + 90f + 180f) % 360f + 360f) % 360f - 180f
            }
            TransformIconButton(ActionIconKind.ROTATE_ZERO, palette, rippleController) {
                dx = 0f; dy = 0f; scale = 1f; rotationDeg = 0f; flipH = false; flipV = false
            }
            TransformIconButton(ActionIconKind.DELETE, palette, rippleController, onClick = onCancel)
            GlassCornerMicroPill(
                text = "APPLY",
                palette = palette,
                rippleController = rippleController,
                selected = true,
                onClick = { onCommit(dx, dy, scale, rotationDeg, flipH, flipV) },
            )
        }
    }
}

@Composable
private fun TransformIconButton(
    icon: ActionIconKind,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .concaveFrostedPuck(palette = palette, active = active)
            .clip(CircleShape)
            .prismaticTapFeedback(rippleController, maxRadiusDp = 56.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GlassActionVectorIcon(kind = icon, size = 14.dp, tint = Color.White)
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
    onDone: () -> Unit,
) {
    // Positioned OUTSIDE (-24dp / +24dp) the perimeter slot ring so frame slots stay clear
    CornerHandle(Alignment.TopStart, (-24).dp, (-24).dp, palette, rippleController) { dx, dy ->
        onResize(-dx * 2f, -dy * 2f, true)
    }
    CornerHandle(Alignment.TopEnd, 24.dp, (-24).dp, palette, rippleController) { dx, dy ->
        onResize(dx * 2f, -dy * 2f, true)
    }
    CornerHandle(Alignment.BottomStart, (-24).dp, 24.dp, palette, rippleController) { dx, dy ->
        onResize(-dx * 2f, dy * 2f, true)
    }
    CornerHandle(Alignment.BottomEnd, 24.dp, 24.dp, palette, rippleController) { dx, dy ->
        onResize(dx * 2f, dy * 2f, true)
    }
    SideHandle(Alignment.CenterStart, (-24).dp, 0.dp, palette, rippleController) { dx, _ ->
        onResize(-dx * 2f, 0f, false)
    }
    SideHandle(Alignment.CenterEnd, 24.dp, 0.dp, palette, rippleController) { dx, _ ->
        onResize(dx * 2f, 0f, false)
    }

    val degInt = rotationDeg.roundToInt()
    Row(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .offset(y = (-34).dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .height(26.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Color(0x8814000E))
                .border(
                    width = 1.dp,
                    brush = UiBrush.linearGradient(listOf(Color(0x994DF3FF), palette.rim, Color(0x99FF5CA8))),
                    shape = RoundedCornerShape(13.dp),
                )
                .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onRotateDeltaDeg(dragAmount.x * 0.35f)
                    }
                }
                .clickable(onClick = onResetRotation)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "↻ ${degInt}°",
                color = Color.White,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp,
            )
        }
        GlassCornerMicroPill(
            text = "DONE",
            palette = palette,
            rippleController = rippleController,
            selected = true,
            onClick = onDone,
        )
    }
}

@Composable
private fun BoxScope.CornerHandle(
    alignment: Alignment,
    offsetX: Dp,
    offsetY: Dp,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    onDrag: (Float, Float) -> Unit,
) {
    Box(
        modifier = Modifier
            .align(alignment)
            .offset(x = offsetX, y = offsetY)
            .size(28.dp)
            .concaveFrostedPuck(palette = palette, active = true)
            .clip(CircleShape)
            .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
            .pointerInput(alignment) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        GlassActionVectorIcon(kind = ActionIconKind.FIT_VIEW, size = 13.dp, tint = Color.White)
    }
}

@Composable
private fun BoxScope.SideHandle(
    alignment: Alignment,
    offsetX: Dp,
    offsetY: Dp,
    palette: BetaPalette,
    rippleController: PrismaticRippleController,
    onDrag: (Float, Float) -> Unit,
) {
    Box(
        modifier = Modifier
            .align(alignment)
            .offset(x = offsetX, y = offsetY)
            .size(24.dp)
            .concaveFrostedPuck(palette = palette, active = false)
            .clip(CircleShape)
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
    onDuplicateFrameAt: (from: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val capacity = 120
    val frameCount = state.scene.frameCount
    val firstFrame = TimelineDrag.windowStart(state.currentFrame, frameCount, capacity)
    val visible = (frameCount - firstFrame).coerceIn(0, capacity)
    val slotCount = GlassCommandPolicy.visibleSlots(
        frameCount = visible,
        minimumWhenExpanded = 24,
        capacity = capacity,
        showAllRings = showAllRings,
    )
    val slotPoints = remember(slotCount, width, height, circular) {
        List(slotCount) { idx -> betaPerimeterPoint(idx, slotCount, width, height, circular) }
    }
    val dropRadiusPx = with(density) { 20.dp.toPx() }
    val dropTargets = remember(slotPoints, density, visible, firstFrame, frameCount, dropRadiusPx) {
        TimelineDrag.DropTargets(
            slotPoints.map { (x, y) -> with(density) { x.toPx() to y.toPx() } },
            existing = visible,
            radiusPx = dropRadiusPx,
        )
    }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }

    Box(modifier.size(width, height)) {
        repeat(slotCount) { slot ->
            val point = slotPoints[slot]
            val index = firstFrame + slot
            val existing = slot < visible
            val next = index == frameCount && frameCount < capacity && firstFrame + visible >= frameCount
            val current = existing && index == state.currentFrame
            val filled = existing && state.activeLayer.cels.containsKey(index)
            val isDragged = draggingIndex == index
            val slotSize = if (current || isDragged) 23.dp else 18.dp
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
                    .shadow(if (current || isDragged) 12.dp else 4.dp, shape, clip = false)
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
                    .border(if (current || isDragged) 1.8.dp else 1.dp, if (current || isDragged) Color.White else palette.stroke, shape)
                    .prismaticTapFeedback(rippleController, maxRadiusDp = 56.dp)
                    .then(
                        if (existing) {
                            Modifier.pointerInput(index, slot, state.scene.frameCount, slotPoints, firstFrame) {
                                detectDragGestures(
                                    onDragStart = {
                                        if (state.isPlaying) state.stop()
                                        draggingIndex = index
                                        dragDelta = Offset.Zero
                                    },
                                    onDragEnd = {
                                        val dropSlot = dropTargets.slotWithinRadius(slot, dragDelta.x, dragDelta.y)
                                        draggingIndex = -1
                                        dragDelta = Offset.Zero
                                        if (dropSlot == null) return@detectDragGestures
                                        val dropFrame = firstFrame + dropSlot
                                        if (dropFrame == state.scene.frameCount && state.scene.frameCount < capacity) {
                                            // Dropping any frame onto the '+' slot duplicates that frame!
                                            onDuplicateFrameAt(index)
                                        } else if (dropSlot < visible && dropFrame != index) {
                                            onMoveFrame(index, dropFrame)
                                        }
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
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(palette.rose),
                    )
                }
            }
        }
        Text(
            text = if (frameCount > capacity) {
                "${state.currentFrame + 1} / $frameCount · ${firstFrame + 1}–${firstFrame + visible}"
            } else {
                "${state.currentFrame + 1} / $frameCount"
            },
            color = Color.White,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 22.dp),
        )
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
 * Floating, freely draggable see-through frosted-glass timeline rail — NEVER pinned to the bottom
 * edge and NEVER spawned on top of the canvas. Features proportional held-frame blocks, draggable
 * Loop-In / Loop-Out range brackets, inline hold stepper (`− H1 +`), and transport controls.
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
    onAdjustHold: (Int) -> Unit,
    onSetLoopIn: (Int) -> Unit,
    onSetLoopOut: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var liveX by remember(dragOffsetPx.x) { mutableFloatStateOf(dragOffsetPx.x) }
    var liveY by remember(dragOffsetPx.y) { mutableFloatStateOf(dragOffsetPx.y) }
    val minX = with(density) { (12.dp - baseX).toPx() }
    val maxX = with(density) { (maxWidth - barWidth - 12.dp - baseX).toPx().coerceAtLeast(minX) }
    val minY = with(density) { (12.dp - baseY).toPx() }
    val maxY = with(density) { (maxHeight - 68.dp - baseY).toPx().coerceAtLeast(minY) }

    val frameCount = state.scene.frameCount.coerceAtLeast(1)
    val holds = remember(state.scene.holds, frameCount) {
        List(frameCount) { i -> state.scene.holdAt(i).coerceAtLeast(1) }
    }
    val totalTicks = holds.sum().coerceAtLeast(1)
    val loopRange = PlaybackOps.clampRange(state.scene.playbackRange, frameCount)
    val shape = RoundedCornerShape(24.dp)

    Row(
        modifier = modifier
            .offset(x = baseX, y = baseY)
            .offset { IntOffset(liveX.roundToInt(), liveY.roundToInt()) }
            .width(barWidth)
            .height(48.dp)
            .shadow(16.dp, shape, clip = false)
            .clip(shape)
            .background(UiBrush.verticalGradient(listOf(Color(0x5A14000E), Color(0x4214000E))))
            .border(
                width = 1.dp,
                brush = UiBrush.linearGradient(listOf(Color(0x664DF3FF), palette.stroke, Color(0x66FF5CA8))),
                shape = shape,
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Drag grip to float the timeline anywhere in the workspace
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0x2EFFF0F3))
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
            Text("⋮⋮", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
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
                .height(28.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val trackWidthDp = this.maxWidth
            val trackWidthPx = with(density) { trackWidthDp.toPx().coerceAtLeast(1f) }
            fun frameForX(x: Float): Int {
                val frac = (x / trackWidthPx).coerceIn(0f, 0.9999f)
                val targetTick = frac * totalTicks
                var acc = 0
                for (i in 0 until frameCount) {
                    acc += holds[i]
                    if (targetTick < acc) return i
                }
                return frameCount - 1
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x2EFFF0F3))
                    .border(1.dp, palette.stroke.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .pointerInput(frameCount, totalTicks, holds, trackWidthPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (state.isPlaying) state.stop()
                            onFrame(frameForX(down.position.x))
                            drag(down.id) { change ->
                                onFrame(frameForX(change.position.x))
                                change.consume()
                            }
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (i in 0 until frameCount) {
                    val weight = holds[i].toFloat()
                    val isCurrent = i == state.currentFrame
                    val inLoop = i in loopRange
                    val isHeld = holds[i] > 1
                    val hasArt = state.activeLayer.cels.containsKey(i)
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .fillMaxHeight()
                            .background(
                                when {
                                    isCurrent -> palette.accent.copy(alpha = 0.72f)
                                    isHeld && inLoop -> palette.accent.copy(alpha = 0.36f)
                                    hasArt && inLoop -> palette.rose.copy(alpha = 0.38f)
                                    inLoop -> Color(0x184DF3FF)
                                    else -> Color.Transparent
                                },
                            )
                            .border(0.5.dp, Color(0x552A001A)),
                    )
                }
            }

            // Draggable Loop-In & Loop-Out handles
            if (frameCount > 1) {
                var inStartTick = 0
                for (i in 0 until loopRange.first) inStartTick += holds[i]
                var outEndTick = 0
                for (i in 0..loopRange.last) outEndTick += holds[i]
                val inX = (trackWidthDp * (inStartTick.toFloat() / totalTicks)).coerceIn(0.dp, (trackWidthDp - 8.dp).coerceAtLeast(0.dp))
                val outX = (trackWidthDp * (outEndTick.toFloat() / totalTicks) - 8.dp).coerceIn(0.dp, (trackWidthDp - 8.dp).coerceAtLeast(0.dp))

                Box(
                    modifier = Modifier
                        .offset(x = inX)
                        .size(8.dp, 24.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xBB4DF3FF))
                        .pointerInput(frameCount, totalTicks, holds, trackWidthPx) {
                            var curPx = with(density) { inX.toPx() }
                            detectDragGestures { change, amount ->
                                change.consume()
                                curPx = (curPx + amount.x).coerceIn(0f, trackWidthPx)
                                onSetLoopIn(frameForX(curPx))
                            }
                        },
                )
                Box(
                    modifier = Modifier
                        .offset(x = outX)
                        .size(8.dp, 24.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xBBFF5CA8))
                        .pointerInput(frameCount, totalTicks, holds, trackWidthPx) {
                            var curPx = with(density) { outX.toPx() }
                            detectDragGestures { change, amount ->
                                change.consume()
                                curPx = (curPx + amount.x).coerceIn(0f, trackWidthPx)
                                onSetLoopOut(frameForX(curPx))
                            }
                        },
                )
            }

            // Concave frosted playhead puck
            var startTick = 0
            for (i in 0 until state.currentFrame.coerceIn(0, frameCount - 1)) {
                startTick += holds[i]
            }
            val currentSpan = holds[state.currentFrame.coerceIn(0, frameCount - 1)]
            val centerFraction = (startTick + currentSpan * 0.5f) / totalTicks.toFloat()
            val knobSize = 20.dp
            val knobX = (trackWidthDp * centerFraction - knobSize / 2).coerceIn(0.dp, (trackWidthDp - knobSize).coerceAtLeast(0.dp))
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

        // Inline frame exposure hold stepper (− H1 +)
        RailStepButton(palette = palette, rippleController = rippleController, onClick = { onAdjustHold(-1) }) {
            GlassActionVectorIcon(kind = ActionIconKind.MINUS, size = 12.dp)
        }
        Text(
            text = "H${state.currentHold}",
            color = palette.rose,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(24.dp),
        )
        RailStepButton(palette = palette, rippleController = rippleController, onClick = { onAdjustHold(1) }) {
            GlassActionVectorIcon(kind = ActionIconKind.PLUS, size = 12.dp)
        }

        RailStepButton(palette = palette, rippleController = rippleController, onClick = onAddFrame) {
            GlassActionVectorIcon(kind = ActionIconKind.PLUS, size = 14.dp)
        }
        Text(
            text = "${state.currentFrame + 1}/$frameCount",
            color = palette.dim,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(40.dp),
        )
        RailStepButton(palette = palette, rippleController = rippleController, onClick = onClose) {
            GlassActionVectorIcon(kind = ActionIconKind.DELETE, size = 12.dp)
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
            .size(28.dp)
            .concaveFrostedPuck(palette = palette, active = selected)
            .clip(CircleShape)
            .prismaticTapFeedback(rippleController, maxRadiusDp = 64.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
