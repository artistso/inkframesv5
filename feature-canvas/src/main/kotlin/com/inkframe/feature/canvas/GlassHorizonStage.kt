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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.inkframe.core.model.GlassCommandPolicy
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ClosedBetaStage(
    state: StudioState,
    palette: BetaPalette,
    canvasWidth: Dp,
    canvasHeight: Dp,
    frameWidth: Dp,
    frameHeight: Dp,
    showAllRings: Boolean,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    onResizeStageDelta: (dwPx: Float, dhPx: Float, proportional: Boolean) -> Unit,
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
            width = frameWidth,
            height = frameHeight,
            showAllRings = showAllRings,
            circular = isCircular,
            onFrame = onFrame,
            onAddFrame = onAddFrame,
            modifier = Modifier.align(Alignment.Center),
        )
        val frameShape = if (isCircular) CircleShape else RoundedCornerShape(30.dp)
        val paperShape = if (isCircular) CircleShape else RoundedCornerShape(16.dp)
        Box(
            modifier = Modifier
                .size(frameWidth, frameHeight)
                .shadow(30.dp, frameShape, clip = false)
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
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInteropFilter { motionEvent ->
                            hostView?.handleCanvasMotionEvent(motionEvent) ?: false
                        },
                    factory = { context ->
                        CanvasView(
                            context = context,
                            canvasWidth = state.project.canvas.widthPx,
                            canvasHeight = state.project.canvas.heightPx,
                            sceneProvider = { state.buildDrawList() },
                            backgroundColorProvider = { state.project.canvas.backgroundColor },
                            strokeConfig = {
                                CanvasView.StrokeConfig(
                                    targetSurfaceId = state.ensureActiveCel(),
                                    brush = state.brush,
                                    color = state.color,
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
                            view.onViewportChanged = { scale -> view.post { state.setZoom(scale) } }
                            view.onContextRestored = {
                                view.requestRender()
                                state.statusMessage = "ARTWORK RESTORED"
                            }
                            view.onStrokeInput = { status -> state.statusMessage = status }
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
            }
        }

        // Four corner scale handles + four side reshape handles matching v0.4.0 `.chandle` / `.shandle`
        if (!state.zenMode) {
            StageResizeHandles(
                palette = palette,
                onResize = onResizeStageDelta,
            )
        }
    }
}

@Composable
private fun BoxScope.StageResizeHandles(
    palette: BetaPalette,
    onResize: (dwPx: Float, dhPx: Float, proportional: Boolean) -> Unit,
) {
    // 4 Corner handles (proportional scale)
    CornerHandle(Alignment.TopStart, (-10).dp, (-10).dp, RoundedCornerShape(topStart = 10.dp), palette) { dx, dy ->
        onResize(-dx * 2f, -dy * 2f, true)
    }
    CornerHandle(Alignment.TopEnd, 10.dp, (-10).dp, RoundedCornerShape(topEnd = 10.dp), palette) { dx, dy ->
        onResize(dx * 2f, -dy * 2f, true)
    }
    CornerHandle(Alignment.BottomStart, (-10).dp, 10.dp, RoundedCornerShape(bottomStart = 10.dp), palette) { dx, dy ->
        onResize(-dx * 2f, dy * 2f, true)
    }
    CornerHandle(Alignment.BottomEnd, 10.dp, 10.dp, RoundedCornerShape(bottomEnd = 10.dp), palette) { dx, dy ->
        onResize(dx * 2f, dy * 2f, true)
    }

    // 4 Side handles (axis reshape)
    SideHandle(Alignment.TopCenter, 0.dp, (-8).dp, 46.dp, 14.dp, palette) { _, dy ->
        onResize(0f, -dy * 2f, false)
    }
    SideHandle(Alignment.BottomCenter, 0.dp, 8.dp, 46.dp, 14.dp, palette) { _, dy ->
        onResize(0f, dy * 2f, false)
    }
    SideHandle(Alignment.CenterStart, (-8).dp, 0.dp, 14.dp, 46.dp, palette) { dx, _ ->
        onResize(-dx * 2f, 0f, false)
    }
    SideHandle(Alignment.CenterEnd, 8.dp, 0.dp, 14.dp, 46.dp, palette) { dx, _ ->
        onResize(dx * 2f, 0f, false)
    }
}

@Composable
private fun BoxScope.CornerHandle(
    alignment: Alignment,
    offsetX: Dp,
    offsetY: Dp,
    shape: RoundedCornerShape,
    palette: BetaPalette,
    onDrag: (Float, Float) -> Unit,
) {
    Box(
        modifier = Modifier
            .align(alignment)
            .offset(x = offsetX, y = offsetY)
            .size(26.dp)
            .clip(shape)
            .background(palette.glassFill)
            .border(2.dp, palette.rim.copy(alpha = 0.85f), shape)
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
            .border(1.5.dp, palette.rim.copy(alpha = 0.72f), shape)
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
    width: Dp,
    height: Dp,
    showAllRings: Boolean,
    circular: Boolean = false,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val capacity = 120
    val slotCount = GlassCommandPolicy.visibleSlots(
        frameCount = state.scene.frameCount,
        minimumWhenExpanded = 24,
        capacity = capacity,
        showAllRings = showAllRings,
    )
    Box(modifier.size(width, height)) {
        repeat(slotCount) { index ->
            val point = betaPerimeterPoint(index, slotCount, width, height, circular)
            val existing = index < state.scene.frameCount
            val next = index == state.scene.frameCount && state.scene.frameCount < capacity
            val current = existing && index == state.currentFrame
            val filled = existing && state.activeLayer.cels.containsKey(index)
            val slotSize = if (current) 24.dp else 18.dp
            val shape = RoundedCornerShape(6.dp)
            Box(
                modifier = Modifier
                    .offset(x = point.first - slotSize / 2, y = point.second - slotSize / 2)
                    .size(slotSize)
                    .shadow(if (current) 14.dp else 5.dp, shape, clip = false)
                    .clip(shape)
                    .background(
                        when {
                            current -> UiBrush.linearGradient(listOf(palette.blush, palette.accent))
                            filled -> UiBrush.linearGradient(listOf(palette.rose.copy(alpha = .72f), palette.accentDeep.copy(alpha = .52f)))
                            next -> UiBrush.linearGradient(listOf(palette.glassStrong, palette.accent.copy(alpha = .34f)))
                            existing -> UiBrush.linearGradient(listOf(Color(0x3DFFF0F3), Color(0x3814000E)))
                            else -> UiBrush.linearGradient(listOf(Color(0x18FFF0F3), Color(0x1114000E)))
                        },
                    )
                    .border(if (current) 2.dp else 1.dp, if (current) Color.White else palette.stroke, shape)
                    .clickable(enabled = existing || next) { if (existing) onFrame(index) else onAddFrame() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (existing) "${index + 1}" else if (next) "+" else "",
                    color = if (current) Color.White else Color.White.copy(alpha = if (existing) 0.92f else 0.7f),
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
        val atCapacity = state.scene.frameCount >= capacity
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 30.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (atCapacity) palette.accent.copy(alpha = 0.85f) else Color(0xB314000E))
                .border(1.dp, if (atCapacity) palette.rim else palette.stroke, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text(
                text = if (atCapacity) "${state.currentFrame + 1} / $capacity MAX" else "${state.currentFrame + 1} / ${state.scene.frameCount} · $capacity",
                color = Color.White,
                fontSize = 10.sp,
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
 * Physical film-rail scrubber matching `#rail` in v0.4.0 `web/index.html`:
 * prev/play/next buttons, proportional held-frame segments, loop region bar,
 * draggable glowing circular playhead, and `current / total · FPS` counter.
 */
@Composable
internal fun ClosedBetaScrubRail(
    state: StudioState,
    palette: BetaPalette,
    showAllRings: Boolean,
    scrubEnabled: Boolean,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val frameCount = state.scene.frameCount.coerceAtLeast(1)
    val holds = remember(state.scene.holds, frameCount) {
        List(frameCount) { i -> state.scene.holdAt(i).coerceAtLeast(1) }
    }
    val totalTicks = holds.sum().coerceAtLeast(1)
    val shape = RoundedCornerShape(24.dp)

    Row(
        modifier = modifier
            .height(48.dp)
            .shadow(16.dp, shape, clip = false)
            .clip(shape)
            .background(UiBrush.verticalGradient(listOf(Color(0x8814000E), Color(0x6614000E))))
            .border(1.dp, palette.stroke.copy(alpha = 0.65f), shape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RailStepButton(palette = palette, onClick = onPrevious) {
            RailChevronIcon(forward = false)
        }
        RailStepButton(palette = palette, selected = state.isPlaying, onClick = onTogglePlay) {
            RailPlayIcon(playing = state.isPlaying)
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(26.dp)
                .pointerInput(frameCount, totalTicks, holds, scrubEnabled) {
                    if (!scrubEnabled || frameCount <= 0) return@pointerInput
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
            // Track trough
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0x44FFF0F3))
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

            // Glowing circular playhead knob centered on current frame's proportional span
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
                    .shadow(10.dp, CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(UiBrush.linearGradient(listOf(palette.blush, palette.accent)))
                    .border(2.dp, palette.rim, CircleShape),
            )
        }

        RailStepButton(palette = palette, onClick = onNext) {
            RailChevronIcon(forward = true)
        }
        RailStepButton(palette = palette, onClick = onAddFrame) {
            Text("+", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
        }
        Text(
            text = "${state.currentFrame + 1} / $frameCount",
            color = palette.dim,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.1.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(56.dp),
        )
    }
}

@Composable
private fun RailStepButton(
    palette: BetaPalette,
    selected: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(
                if (selected) {
                    UiBrush.linearGradient(listOf(palette.accent, palette.accentDeep))
                } else {
                    UiBrush.linearGradient(listOf(palette.glassFill, palette.glassFill))
                },
            )
            .border(1.dp, if (selected) palette.rim else palette.stroke.copy(alpha = 0.65f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
