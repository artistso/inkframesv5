package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.inkframe.core.model.GlassCommandPolicy
import com.inkframe.core.model.ScrubTarget

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val ScrubSlotGap = 4.dp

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
    onCanvasReady: (CanvasView) -> Unit,
    onArtworkChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCircular = state.project.canvas.isCircular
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
                    .background(palette.blush)
                    .border(1.dp, Color(0x6614000E), paperShape),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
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
                            onCanvasReady(view)
                            view.setShowChecker(state.showChecker)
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
                        view.eyedropperActive = state.eyedropperActive
                        view.fillActive = state.fillActive
                        view.setShowChecker(state.showChecker)
                    },
                )
            }
        }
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
            val shape = RoundedCornerShape(6.dp)
            Box(
                modifier = Modifier
                    .offset(x = point.first - 9.dp, y = point.second - 9.dp)
                    .size(18.dp)
                    .shadow(if (current) 14.dp else 5.dp, shape, clip = false)
                    .clip(shape)
                    .background(
                        when {
                            current -> UiBrush.linearGradient(listOf(Color.White, palette.rose, palette.accent))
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
                    color = if (current) palette.violet else Color.White,
                    fontSize = if (next) 11.sp else 8.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
                if (existing && GlassCommandPolicy.holdIndicatorVisible(state.scene.holdAt(index))) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 1.dp, y = (-1).dp)
                            .size(4.dp)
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

@Composable
internal fun ClosedBetaScrubRail(
    state: StudioState,
    palette: BetaPalette,
    showAllRings: Boolean,
    scrubEnabled: Boolean,
    onFrame: (Int) -> Unit,
    onAddFrame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val frameCount = state.scene.frameCount
    val slotCount = GlassCommandPolicy.visibleSlots(
        frameCount = frameCount,
        minimumWhenExpanded = 36,
        capacity = 120,
        showAllRings = showAllRings,
    )
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0x6614000E))
            .border(1.dp, palette.stroke.copy(alpha = .52f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp)
            .pointerInput(frameCount, slotCount, scrubEnabled) {
                if (!scrubEnabled || frameCount <= 0 || slotCount <= 0) return@pointerInput
                val trackWidth = size.width.toFloat().coerceAtLeast(1f)
                val gapPx = ScrubSlotGap.toPx()
                fun seek(x: Float) {
                    val hit = GlassCommandPolicy.scrubHit(x, trackWidth, slotCount, gapPx, frameCount)
                    when (hit.target) {
                        ScrubTarget.FRAME -> onFrame(hit.index)
                        ScrubTarget.INSERT -> onAddFrame()
                        ScrubTarget.NONE -> Unit
                    }
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    seek(down.position.x)
                    drag(down.id) { change ->
                        seek(change.position.x)
                        change.consume()
                    }
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ScrubSlotGap),
    ) {
        repeat(slotCount) { index ->
            val existing = index < frameCount
            val next = index == frameCount
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(if (existing && index == state.currentFrame) 10.dp else 5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        when {
                            existing && index == state.currentFrame -> palette.accent
                            existing && state.activeLayer.cels.containsKey(index) -> palette.rose.copy(alpha = .55f)
                            next -> palette.rose.copy(alpha = .28f)
                            else -> Color.White.copy(alpha = .18f)
                        },
                    )
                    .clickable(enabled = (existing || next) && !scrubEnabled) {
                        if (existing) onFrame(index) else onAddFrame()
                    },
            )
        }
    }
}
