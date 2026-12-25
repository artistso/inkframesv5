package com.inkframe.feature.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Layer
import com.inkframe.core.model.MotionTrack
import com.inkframe.core.model.WeightGrid

@Composable
internal fun JointPanel(state: StudioState, layer: Layer, palette: BetaPalette, render: () -> Unit) {
    val upper = layer.motion.parent?.let { state.scene.layerById(it) }
    if (upper == null || upper.locked) {
        Text("Choose an unlocked parent in Pose. Set the parent and child pivots at the two joints.",
            color = palette.blush, fontSize = 13.sp)
        return
    }
    val spec = state.project.canvas
    var tip by remember(layer.id) { mutableStateOf<Offset?>(null) }
    var goal by remember(layer.id, state.currentFrame) { mutableStateOf<Offset?>(null) }
    var markTip by remember(layer.id) { mutableStateOf(true) }
    var flip by remember(layer.id) { mutableStateOf(false) }
    var message by remember(layer.id, state.currentFrame) { mutableStateOf("") }
    MotionRow {
        MotionButton("1 · Tip", palette, markTip) { markTip = true }
        MotionButton("2 · Target", palette, !markTip) { markTip = false }
        MotionButton("Flip bend", palette, flip) { flip = !flip }
    }
    Text("Tap the resting endpoint, then its destination. The grid uses the parent’s local canvas.",
        color = palette.dim, fontSize = 12.sp)
    Canvas(Modifier.fillMaxWidth().aspectRatio(spec.widthPx.toFloat() / spec.heightPx)
        .background(palette.glassFill).semantics { contentDescription = "IK tip and target pad" }
        .pointerInput(markTip, layer.id) {
            detectTapGestures { p ->
                val pos = Offset(p.x / size.width, p.y / size.height)
                if (markTip) { tip = pos; markTip = false } else goal = pos
                message = ""
            }
        }) {
        fun px(p: Offset) = Offset(p.x * size.width, p.y * size.height)
        for (i in 1..9) {
            drawLine(palette.stroke, px(Offset(i/10f, 0f)), px(Offset(i/10f, 1f)))
            drawLine(palette.stroke, px(Offset(0f, i/10f)), px(Offset(1f, i/10f)))
        }
        val a = px(Offset(upper.motion.pivotX, upper.motion.pivotY))
        val b = px(Offset(layer.motion.pivotX, layer.motion.pivotY))
        drawLine(palette.rose, a, b, 3.dp.toPx())
        drawCircle(palette.blush, 5.dp.toPx(), a)
        drawCircle(palette.blush, 5.dp.toPx(), b)
        tip?.let {
            drawLine(palette.rose, b, px(it), 3.dp.toPx())
            drawCircle(palette.rose, 6.dp.toPx(), px(it))
        }
        goal?.let { drawCircle(Color(0xff52e2be), 7.dp.toPx(), px(it)) }
    }
    MotionButton("Key both joints", palette) {
        val end = tip
        val dst = goal
        message = when {
            end == null || dst == null -> "Mark both the tip and target."
            state.poseJoint(layer.id, end.x, end.y, dst.x, dst.y, flip) -> {
                render()
                "Keyed frame ${state.currentFrame + 1}"
            }
            else -> "Separate the pivots and endpoint."
        }
    }
    Text(message, color = palette.blush, fontSize = 12.sp)
}

@Composable
internal fun WeightPanel(track: MotionTrack, spec: CanvasSpec, palette: BetaPalette,
                         change: (MotionTrack, Boolean) -> Unit) {
    val aspect = spec.widthPx.toFloat() / spec.heightPx
    val grid = remember(track.weights) { track.weights ?: WeightGrid.uniform(1f) }
    val current by rememberUpdatedState(track)
    val applyGrid by rememberUpdatedState(change)
    var radius by remember { mutableFloatStateOf(0.18f) }
    var strength by remember { mutableFloatStateOf(0.45f) }
    var subtract by remember { mutableStateOf(true) }
    Text("Gold follows the joint. Blue stays with the parent. Paint on the original canvas grid.",
        color = palette.dim, fontSize = 12.sp)
    MotionRow {
        MotionButton("Add", palette, !subtract) { subtract = false }
        MotionButton("Erase", palette, subtract) { subtract = true }
        MotionButton("Clear", palette) { change(track.copy(weights = WeightGrid.uniform(0f)), true) }
        MotionButton("Rigid", palette) { change(track.copy(weights = null), true) }
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(aspect).background(palette.glassFill)
        .semantics { contentDescription = "Paint layer weights" }
        .pointerInput(aspect) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val before = current
                var weights = before.weights ?: WeightGrid.uniform(1f)
                fun dab(p: Offset) {
                    weights = weights.paint(p.x / size.width, p.y / size.height, radius,
                        if (subtract) -strength else strength, aspect)
                    applyGrid(before.copy(weights = weights), false)
                }
                dab(down.position)
                while (true) {
                    val point = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    if (point == null || point.isConsumed) { applyGrid(before, true); break }
                    point.consume()
                    if (!point.pressed) {
                        applyGrid(before.copy(weights = weights), true)
                        break
                    }
                    dab(point.position)
                }
            }
        }) {
        val step = WeightGrid.SIDE - 1f
        val dx = size.width / step
        val dy = size.height / step
        for (i in grid.values.indices) {
            val x = i % WeightGrid.SIDE
            val y = i / WeightGrid.SIDE
            val p = Offset(dx*x, dy*y)
            if (x < step) drawLine(palette.stroke, p, p + Offset(dx, 0f))
            if (y < step) drawLine(palette.stroke, p, p + Offset(0f, dy))
            if (x < step && y < step) drawLine(palette.stroke, p + Offset(dx, 0f), p + Offset(0f, dy))
            drawCircle(lerp(Color(0xff4c84ee), Color(0xffffca5e), grid.values[i]),
                minOf(dx, dy) * 0.31f, p)
        }
        drawCircle(palette.blush, 4.dp.toPx(), Offset(track.pivotX * size.width, track.pivotY * size.height))
    }
    Dial("Radius", radius, 0.06f..0.6f, palette, {}) { radius = it }
    Dial("Paint", strength, 0.05f..1f, palette, {}) { strength = it }
}
