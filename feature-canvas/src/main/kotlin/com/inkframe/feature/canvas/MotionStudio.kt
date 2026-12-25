package com.inkframe.feature.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.inkframe.core.model.DepthGroup
import com.inkframe.core.model.MotionKey
import com.inkframe.core.model.MotionRig
import com.inkframe.core.model.MotionTrack
import kotlin.math.roundToInt

/** Keep the underlying canvas visible but block painting while it is transformed. */
@Composable
internal fun MotionStudio(state: StudioState, palette: BetaPalette, entry: AnimationTool, render: () -> Unit) {
    val scene = state.scene
    val frame = state.currentFrame
    var target by remember(scene.id) { mutableStateOf(entry.initialLayer(scene, state.activeLayerId)) }
    val layer = target?.let { scene.layerById(it) }
    val track = layer?.motion ?: scene.camera
    var left by remember { mutableStateOf(false) }
    var compact by remember { mutableStateOf(false) }
    var panel by remember(target) {
        mutableStateOf(when {
            target == null -> "Pose"
            entry == AnimationTool.JOINTS -> "IK"
            entry == AnimationTool.MESH -> "Weights"
            else -> "Pose"
        })
    }
    var draft by remember(track, target, frame) { mutableStateOf(track) }
    val pose = draft.sample(scene, frame)

    fun close() { state.showMotion(false); render() }
    fun seek(f: Int) { state.setFrame(f); render() }
    fun change(next: MotionTrack, commit: Boolean = true) {
        draft = next
        state.editMotion(target, next, commit)
        render()
    }
    fun key(value: MotionKey, commit: Boolean = true) = change(draft.put(value), commit)
    fun finish() = change(draft)

    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().padding(8.dp),
            contentAlignment = if (left) Alignment.TopStart else Alignment.TopEnd) {
            val shape = RoundedCornerShape(22.dp)
            Column(Modifier.widthIn(max = 354.dp).clip(shape).background(palette.violet)
                .border(1.dp, palette.rim, shape).padding(12.dp)) {
                MotionRow {
                    MotionButton(if (compact) "Expand" else "Hide", palette) { compact = !compact }
                    MotionButton("Flip side", palette) { left = !left }
                    MotionButton(if (state.isPlaying) "Pause" else "Play", palette) { state.togglePlay(); render() }
                    MotionButton("Done", palette) { close() }
                }
                if (!compact) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MotionButton("‹", palette) { seek(frame - 1) }
                        Text(" F${frame + 1} / ${scene.frameCount} ", color = palette.blush, fontSize = 13.sp)
                        Slider(value = frame.toFloat(), onValueChange = { seek(it.roundToInt()) },
                            enabled = scene.frameCount > 1,
                            valueRange = 0f..(scene.frameCount - 1).coerceAtLeast(1).toFloat(),
                            modifier = Modifier.weight(1f).semantics { contentDescription = "Frame" })
                        MotionButton("›", palette) { seek(frame + 1) }
                    }
                    if (!state.isPlaying) {
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                            Text(if (target == null) "Camera motion" else "${layer?.name}  ·  $panel",
                                color = palette.blush, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            MotionRow {
                                MotionButton("Camera", palette, target == null) { target = null }
                                scene.layers.asReversed().forEach { part ->
                                    MotionButton(part.name, palette, target == part.id) { target = part.id }
                                }
                            }
                            MotionRow {
                                Text("${track.keys.size} keys  ", color = palette.dim, fontSize = 12.sp)
                                if (layer?.locked != true) {
                                    if (track.keys.any { it.frame == frame }) {
                                        MotionButton("Delete key", palette) { change(track.remove(frame)) }
                                    } else {
                                        MotionButton("+ Key", palette) { key(pose) }
                                    }
                                }
                            }
                            LazyRow(Modifier.fillMaxWidth()) {
                                items(track.keys, key = { it.frame }) { k ->
                                    MotionButton("F${k.frame + 1}", palette, k.frame == frame) { seek(k.frame) }
                                }
                            }
                            if (layer?.locked == true) {
                                Text("Unlock this layer to edit its rig.", color = palette.dim)
                            } else {
                                MotionRow {
                                    MotionButton("Pose", palette, panel == "Pose") { panel = "Pose" }
                                    MotionButton("Curve", palette, panel == "Curve") { panel = "Curve" }
                                    if (layer != null) {
                                        MotionButton("IK", palette, panel == "IK") { panel = "IK" }
                                        MotionButton("Weights", palette, panel == "Weights") { panel = "Weights" }
                                    }
                                    MotionButton("Neutral key", palette) { key(MotionKey(frame)) }
                                }
                                if (panel == "IK" && layer != null) {
                                    JointPanel(state, layer, palette, render)
                                } else if (panel == "Weights" && layer != null) {
                                    WeightPanel(draft, state.project.canvas, palette, ::change)
                                } else if (panel == "Curve") {
                                    CurveGraph(pose, palette)
                                    Text("Controls timing from this key to the next.", color = palette.dim, fontSize = 12.sp)
                                    MotionRow {
                                        MotionButton("Linear", palette) { key(pose.copy(out = 1f/3f, into = 2f/3f)) }
                                        MotionButton("Smooth", palette) { key(pose.copy(out = 0f, into = 1f)) }
                                        MotionButton("Ease in", palette) { key(pose.copy(out = 0f, into = 1f/3f)) }
                                        MotionButton("Ease out", palette) { key(pose.copy(out = 2f/3f, into = 1f)) }
                                    }
                                    Dial("Start", pose.out, 0f..1f, palette, ::finish) { key(pose.copy(out = it), false) }
                                    Dial("End", pose.into, 0f..1f, palette, ::finish) { key(pose.copy(into = it), false) }
                                } else {
                                    Text("Adjust a slider to key this frame.", color = palette.dim, fontSize = 12.sp)
                                    Dial("X", pose.x, -1f..1f, palette, ::finish) { key(pose.copy(x = it), false) }
                                    Dial("Y", pose.y, -1f..1f, palette, ::finish) { key(pose.copy(y = it), false) }
                                    Dial("Scale", pose.scale, 0.25f..4f, palette, ::finish) { key(pose.copy(scale = it), false) }
                                    Dial("Roll", pose.degrees, -360f..360f, palette, ::finish) { key(pose.copy(degrees = it), false) }
                                    if (layer == null) {
                                        Dial("Depth", pose.depth, 0f..1f, palette, ::finish) { key(pose.copy(depth = it), false) }
                                        Text("Depth offsets pan using each layer’s rail.", color = palette.dim, fontSize = 12.sp)
                                    } else {
                                        Dial("Mouth", pose.jaw, 0.05f..1f, palette, ::finish) { key(pose.copy(jaw = it), false) }
                                        Text("Layer settings  ·  all frames", color = palette.blush, fontWeight = FontWeight.Bold)
                                        Dial("Pivot X", draft.pivotX, 0f..1f, palette, ::finish) { change(draft.copy(pivotX = it), false) }
                                        Dial("Pivot Y", draft.pivotY, 0f..1f, palette, ::finish) { change(draft.copy(pivotY = it), false) }
                                        Text("Parent", color = palette.dim, fontSize = 12.sp)
                                        MotionRow {
                                            MotionButton("None", palette, track.parent == null) { change(track.copy(parent = null)) }
                                            scene.layers.filter { MotionRig.canParent(scene, layer.id, it.id) }.forEach { parent ->
                                                MotionButton(parent.name, palette, track.parent == parent.id) {
                                                    change(track.copy(parent = parent.id))
                                                }
                                            }
                                        }
                                        Text("Depth rail", color = palette.dim, fontSize = 12.sp)
                                        MotionRow {
                                            DepthGroup.entries.forEach { group ->
                                                MotionButton(group.shortLabel, palette, layer.depthGroup == group) {
                                                    if (layer.depthGroup != group) { state.setLayerDepthGroup(layer.id, group); render() }
                                                }
                                            }
                                            MotionButton("Reset joint", palette) {
                                                change(track.copy(parent = null, pivotX = 0.5f, pivotY = 0.5f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MotionRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun MotionButton(label: String, p: BetaPalette, active: Boolean = false, click: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Box(Modifier.padding(2.dp).clip(shape).background(if (active) p.glassStrong else p.glassFill)
        .border(1.dp, if (active) p.blush else p.stroke, shape)
        .clickable(onClick = click).sizeIn(minWidth = 44.dp, minHeight = 44.dp).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center) {
        Text(label, fontSize = 13.sp, color = p.blush, maxLines = 1)
    }
}

@Composable
internal fun Dial(label: String, value: Float, range: ClosedFloatingPointRange<Float>, p: BetaPalette,
                 finish: () -> Unit, update: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(56.dp), fontSize = 13.sp, color = p.dim)
        Slider(value, update, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = range,
            onValueChangeFinished = finish, colors = SliderDefaults.colors(thumbColor = p.blush,
                activeTrackColor = p.rose, inactiveTrackColor = p.stroke))
        Text(if (label == "Roll") "${value.roundToInt()}°" else "${(value * 100).roundToInt()}%",
            Modifier.width(52.dp), color = p.blush, fontSize = 12.sp)
    }
}

@Composable
private fun CurveGraph(pose: MotionKey, p: BetaPalette) {
    Canvas(Modifier.fillMaxWidth().height(146.dp).padding(10.dp)
        .semantics { contentDescription = "Outgoing timing curve" }) {
        val w = size.width
        val h = size.height
        for (i in 0..4) {
            drawLine(p.stroke, Offset(w*i/4, 0f), Offset(w*i/4, h))
            drawLine(p.stroke, Offset(0f, h*i/4), Offset(w, h*i/4))
        }
        val a = Offset(w/3, h*(1-pose.out))
        val b = Offset(2*w/3, h*(1-pose.into))
        drawLine(p.dim, Offset(0f, h), a, 2.dp.toPx())
        drawLine(p.dim, b, Offset(w, 0f), 2.dp.toPx())
        drawPath(Path().apply { moveTo(0f, h); cubicTo(a.x, a.y, b.x, b.y, w, 0f) },
            p.blush, style = Stroke(3.dp.toPx()))
        drawCircle(p.rose, 5.dp.toPx(), a)
        drawCircle(p.rose, 5.dp.toPx(), b)
    }
}
