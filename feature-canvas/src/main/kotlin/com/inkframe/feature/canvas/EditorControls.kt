package com.inkframe.feature.canvas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkframe.core.common.Vec2
import com.inkframe.engine.gl.CelPlacement
import kotlin.math.roundToInt

private val Paper = Color(0xFFF8F6FF)
private val Mint = Color(0xFF82F1DE)
private val Charcoal = Color(0xFF152023)

private fun Modifier.glass(palette: BetaPalette): Modifier {
    val shape = RoundedCornerShape(19.dp)
    return clip(shape).background(palette.violet.copy(alpha = .92f))
        .border(1.dp, palette.rim.copy(alpha = .32f), shape)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Key(
    text: String, active: Boolean = false, enabled: Boolean = true, swatch: Color? = null,
    longPress: (() -> Unit)? = null, action: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.height(42.dp).widthIn(min = 42.dp).alpha(if (enabled) 1f else .44f)
        .clip(shape).background(if (active) Mint else Color.White.copy(alpha = .055f))
        .semantics { selected = active }
        .combinedClickable(enabled = enabled, role = Role.Button, onLongClick = longPress, onClick = action)
        .padding(horizontal = 11.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (swatch != null) {
            Box(Modifier.size(19.dp).background(swatch, CircleShape).border(1.dp, Paper, CircleShape))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = if (active) Charcoal else Paper, fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun Strip(palette: BetaPalette, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.glass(palette).horizontalScroll(rememberScrollState()).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun EditorHeader(
    state: StudioState, palette: BetaPalette, view: CanvasView?, wide: Boolean,
    timelineOpen: Boolean, timingOpen: Boolean, showAllRings: Boolean,
    onMove: () -> Unit, togglePaper: () -> Unit, fit: () -> Unit, timeline: () -> Unit, timing: () -> Unit,
    rings: () -> Unit, zen: () -> Unit, modifier: Modifier,
) {
    val hand = view?.handTool == true
    fun chooseHand(value: Boolean) {
        state.stop()
        state.fillActive = false
        state.eyedropperActive = false
        view?.handTool = value
    }
    Strip(palette, modifier) {
        if (wide) Text("INKFRAME", Modifier.padding(horizontal = 12.dp),
            color = palette.rose, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Key("Draw", !hand && !state.fillActive && !state.eyedropperActive,
            swatch = Color(state.color.toArgb())) { chooseHand(false) }
        Key("Hand", hand) { chooseHand(true) }
        Key("Move", enabled = view != null && !state.isBusy && !state.archivePublishing, action = onMove)
        Key("Undo", enabled = state.canUndo) { view?.undo() }
        Key("Redo", enabled = state.canRedo) { view?.redo() }
        Key("Fit", action = fit)
        Key(if (state.project.canvas.isCircular) "Circle" else "Rectangle",
            active = state.project.canvas.isCircular,
            enabled = view != null && !state.isBusy && !state.archivePublishing, action = togglePaper)
        Key("Brush Lab") { state.showBrushSettings = true }
        Key("Timeline", timelineOpen, action = timeline)
        Key("Timing", timingOpen, action = timing)
        Key("Rings", showAllRings, action = rings)
        Key("Focus", action = zen)
    }
}

@Composable
internal fun EditorActions(
    palette: BetaPalette, state: StudioState, actions: List<BetaAction>, modifier: Modifier,
    close: () -> Unit,
) {
    Strip(palette, modifier) {
        Key("Close", action = close)
        actions.forEach { item ->
            val enabled = when (item.id) {
                "undo" -> state.canUndo
                "redo" -> state.canRedo
                "paste" -> state.canPaste
                else -> true
            }
            Key(item.label, item.selected, enabled, item.color, item.onLongClick, item.onClick)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EditorShelf(
    nodes: List<BetaNode>, open: BetaNode?, palette: BetaPalette, vertical: Boolean,
    modifier: Modifier, pin: (BetaNode) -> Unit, toggle: (BetaNode) -> Unit,
) {
    @Composable fun items() {
        for (node in nodes) {
            val active = open == node
            val tint = if (active) Charcoal else Paper
            Column(Modifier.size(width = 66.dp, height = 58.dp)
                .clip(RoundedCornerShape(14.dp)).background(if (active) Mint else Color.Transparent)
                .semantics { selected = active }
                .combinedClickable(role = Role.Button, onLongClickLabel = "Pin or unpin",
                    onLongClick = { pin(node) }, onClick = { toggle(node) }),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                GlassNodeVectorIcon(node, size = 22.dp, tint = tint)
                Text(node.label, color = tint, fontSize = 10.sp, maxLines = 1,
                    fontWeight = FontWeight.Bold, letterSpacing = .4.sp)
            }
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(nodes.firstOrNull()) { scroll.scrollTo(0) }
    if (vertical) Column(modifier.glass(palette).verticalScroll(scroll).padding(4.dp)) { items() }
    else Row(modifier.glass(palette).horizontalScroll(scroll).padding(4.dp)) { items() }
}

@Composable
internal fun BoxScope.MoveControls(editor: MoveEditor, view: CanvasView, palette: BetaPalette) {
    BackHandler { view.cancelMove() }
    val value = editor.value
    val clipped = value?.clips(editor.width, editor.height) == true
    val editing = editor.ready && !editor.selecting
    Row(Modifier.align(Alignment.TopCenter).padding(8.dp).widthIn(max = 720.dp).fillMaxWidth()
        .glass(palette).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Key("Cancel", enabled = !editor.saving, action = view::cancelMove)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val text = when {
                editor.saving -> "Applying…"
                value == null -> "Reading artwork…"
                editor.selecting -> "Drag a rectangle"
                editor.message != null -> editor.message.orEmpty()
                clipped -> "Keep inside canvas"
                else -> "Move artwork"
            }
            Text(text, color = if (clipped) Color(0xFFFFB0A3) else Paper, fontSize = 13.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value != null) {
                val degrees = Math.toDegrees(value.angle.toDouble()).roundToInt() % 360
                Text("${value.dx.roundToInt()}, ${value.dy.roundToInt()} px   ·   ${(value.scale * 100).roundToInt()}%   ·   $degrees°",
                    color = palette.rose, fontSize = 11.sp, maxLines = 1)
            }
        }
        Key("Apply", active = true, enabled = editing && !clipped && value?.changed == true, action = view::applyMove)
    }
    Strip(palette, Modifier.align(Alignment.BottomCenter).padding(8.dp)) {
        Key("Select area", editor.selecting, editor.ready && value?.changed == false, action = editor::selectBox)
        Key("Pixel snap", value?.pixel == true, editing, action = editor::togglePixel)
        Key("Reset", enabled = editor.ready) { editor.reset() }
        Key("All ink", enabled = editor.ready) { editor.reset(all = true) }
        Key("−", enabled = editing) { editor.scale(.8f) }
        Key("+", enabled = editing) { editor.scale(1.25f) }
        Key("Rotate 90°", enabled = editing) { editor.rotate() }
        Key("←", enabled = editing) { editor.nudge(-1, 0) }
        Key("↑", enabled = editing) { editor.nudge(0, -1) }
        Key("↓", enabled = editing) { editor.nudge(0, 1) }
        Key("→", enabled = editing) { editor.nudge(1, 0) }
    }
}

@Composable
internal fun MoveOutline(editor: MoveEditor, view: CanvasView) {
    Canvas(Modifier.fillMaxSize()) {
        val value = editor.marquee?.let { CelPlacement(editor.id, it) } ?: editor.value ?: return@Canvas
        val viewport = view.gestureViewport
        fun project(point: Vec2) = viewport.canvasToView(point).let { Offset(it.x, it.y) }
        // Only draw visible pixel boundaries at magnifications where they are legible.
        if (value.pixel && viewport.scale >= 8.dp.toPx()) {
            val extents = listOf(Vec2(0f, 0f), Vec2(size.width, 0f), Vec2(0f, size.height),
                Vec2(size.width, size.height)).map(viewport::viewToCanvas)
            val x0 = extents.minOf { it.x }.toInt().coerceIn(0, editor.width)
            val x1 = extents.maxOf { it.x }.toInt().coerceIn(0, editor.width)
            val y0 = extents.minOf { it.y }.toInt().coerceIn(0, editor.height)
            val y1 = extents.maxOf { it.y }.toInt().coerceIn(0, editor.height)
            val grid = Color(0x38122131)
            for (x in x0..x1) drawLine(grid, project(Vec2(x.toFloat(), 0f)),
                project(Vec2(x.toFloat(), editor.height.toFloat())))
            for (y in y0..y1) drawLine(grid, project(Vec2(0f, y.toFloat())),
                project(Vec2(editor.width.toFloat(), y.toFloat())))
        }
        val corners = value.corners().map(::project)
        val ink = if (value.clips(editor.width, editor.height)) Color(0xFFFF826B) else Mint
        val edge = 1.dp.toPx()
        val dash = PathEffect.dashPathEffect(floatArrayOf(5 * edge, 3 * edge))
        corners.forEachIndexed { i, a ->
            val b = corners[(i + 1) % 4]
            drawLine(Charcoal, a, b, 3 * edge)
            drawLine(ink, a, b, 1.5f * edge, pathEffect = dash)
        }
        if (!editor.selecting) {
            val stem = project(value.position(.5f, 0f))
            val grip = project(value.rotationGrip(30.dp.toPx() / viewport.scale))
            drawLine(Charcoal, stem, grip, 2 * edge)
            drawCircle(ink, 7 * edge, grip)
            drawCircle(Charcoal, 7 * edge, grip, style = Stroke(2 * edge))
            corners.forEach {
                drawCircle(Paper, 5 * edge, it)
                drawCircle(Charcoal, 5 * edge, it, style = Stroke(2 * edge))
            }
        }
    }
}

@Composable
internal fun EditorReadout(state: StudioState, palette: BetaPalette, modifier: Modifier) {
    val canvas = state.project.canvas
    val layer = state.activeLayer
    val name = if (layer.locked) "Locked · ${layer.name}" else layer.name
    Text("$name   /   ${state.currentFrame + 1} of ${state.scene.frameCount}    ·    ${canvas.fps} fps    ·    ${state.zoomPercent}%",
        modifier.glass(palette).padding(horizontal = 14.dp, vertical = 6.dp),
        color = Paper, fontWeight = FontWeight.Medium, fontSize = 12.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}
