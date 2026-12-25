package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.inkframe.core.model.ExposureColumn
import com.inkframe.core.model.ExposureSheet
import com.inkframe.core.model.PlaybackOps
import com.inkframe.core.model.Scene
import kotlin.math.roundToInt

@Composable
internal fun GlassExposureSheet(
    state: StudioState,
    voiceMode: Boolean,
    palette: BetaPalette,
    onSelect: (Int) -> Unit,
    onRender: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scene = state.scene
    val fps = state.project.canvas.fps
    val range = PlaybackOps.clampRange(scene.playbackRange, scene.frameCount)
    val sheet = remember(scene.holds) { ExposureSheet(scene.holds) }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = state.currentFrame)
    val audio = rememberSheetAudio()
    fun seek(frame: Int) {
        onSelect(frame)
        audio.preview(sheet.startMillis(frame, fps))
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            Modifier.padding(8.dp).widthIn(max = 1000.dp).heightIn(max = 760.dp)
                .fillMaxSize().clip(RoundedCornerShape(24.dp))
                .background(palette.violet).border(1.dp, palette.rim, RoundedCornerShape(24.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            val showLegend = maxHeight > 320.dp
            val pageSize = ((maxWidth.value - 232f) / 92f).toInt().coerceIn(1, 8)
            val layers = remember(scene.layers) { scene.layers.reversed() }
            val pages = ((layers.size + pageSize - 1) / pageSize).coerceAtLeast(1)
            var page by remember(pageSize, layers) {
                mutableIntStateOf(layers.indexOfFirst { it.id == state.activeLayerId }.coerceAtLeast(0) / pageSize)
            }
            val visible = remember(layers, page, pageSize) { layers.drop(page * pageSize).take(pageSize) }
            val columns = remember(visible) { visible.map { ExposureColumn(it) } }
            val left = (maxWidth * 0.28f).coerceIn(72.dp, 106.dp)
            val timing = (maxWidth * 0.44f).coerceIn(100.dp, 172.dp)
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (voiceMode) "LIP SYNC" else "X-SHEET", color = palette.blush, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("   $fps fps  ·  ${sheet.totalTicks} ticks", Modifier.weight(1f),
                        color = palette.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    SheetButton("Done", palette, onDismiss)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    if (!voiceMode && pages > 1) {
                        SheetButton("Layers ${page + 1}/$pages  ›", palette) { page = (page + 1) % pages }
                    }
                    SheetAudioControls(audio, palette)
                    if (scene.layers.isNotEmpty()) VoiceControls(state, audio, palette, onRender)
                    if (voiceMode && pages > 1) {
                        SheetButton("Layers ${page + 1}/$pages  ›", palette) { page = (page + 1) % pages }
                    }
                    SheetButton("Set in", palette) { state.setInPointToCurrent(); onRender() }
                    SheetButton("Set out", palette) { state.setOutPointToCurrent(); onRender() }
                    SheetButton("Full range", palette) { state.clearPlaybackRange(); onRender() }
                    Text(" F${range.first + 1}–${range.last + 1}  ·  ${sheet.durationTicks(range)} ticks",
                        color = palette.dim, fontSize = 12.sp)
                }
                if (voiceMode) {
                    Text("Tap a mouth layer, add a voice clip and apply the generated keys.  •  Selected: ${state.activeLayer.name}",
                        Modifier.padding(vertical = 3.dp), color = palette.blush, fontSize = 12.sp)
                }
                Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Frame / tick", Modifier.width(left), color = palette.dim, fontSize = 11.sp, maxLines = 1)
                    Text("Hold · drag", Modifier.width(timing), color = palette.dim, fontSize = 11.sp)
                    visible.forEach { layer ->
                        Text(layer.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (layer.id == state.activeLayerId) palette.blush else palette.dim,
                            textAlign = TextAlign.Center, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                LazyColumn(Modifier.weight(1f), state = list) {
                    items(scene.frameCount) { frame ->
                        val selected = frame == state.currentFrame
                        val fill = when {
                            selected -> palette.glassStrong
                            frame % 2 == 0 -> palette.glassFill
                            else -> palette.violet
                        }
                        Row(Modifier.fillMaxWidth().background(fill), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.width(left).heightIn(min = 52.dp).clickable { seek(frame) }
                                .padding(start = 6.dp), verticalArrangement = Arrangement.Center) {
                                Text("F${frame + 1}", fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                    color = if (frame in range) palette.blush else palette.dim)
                                Text("T${sheet.startTick(frame) + 1}", fontSize = 11.sp,
                                    color = palette.dim, fontFamily = FontFamily.Monospace)
                            }
                            HoldSlider(frame, scene.holdAt(frame), palette, Modifier.width(timing)) { hold ->
                                if (state.scene.holdAt(frame) != hold) {
                                    onSelect(frame)
                                    state.setCurrentHold(hold)
                                    onRender()
                                }
                            }
                            visible.forEachIndexed { i, layer ->
                                val source = columns[i].sourceFrame(frame)
                                val label = when (source) {
                                    null -> "—"
                                    frame -> "●"
                                    else -> "↑${source + 1}"
                                }
                                val description = when (source) {
                                    null -> "empty"
                                    frame -> "key"
                                    else -> "held from frame ${source + 1}"
                                }
                                Box(Modifier.weight(1f).heightIn(min = 52.dp)
                                    .border(0.5.dp, palette.stroke)
                                    .semantics { contentDescription = "${layer.name}, frame ${frame + 1}, $description" }
                                    .clickable {
                                        seek(frame)
                                        state.activeLayerId = layer.id
                                        state.refreshRenderSnapshot()
                                        onRender()
                                    }, contentAlignment = Alignment.Center) {
                                    Text(label, color = if (source == frame) palette.blush else palette.dim,
                                        fontSize = 13.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                if (showLegend) {
                    Text("● Key     ↑ Source frame     — Empty     ·     Tap a cell to select its layer",
                        Modifier.padding(vertical = 8.dp), color = palette.dim, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun HoldSlider(frame: Int, hold: Int, palette: BetaPalette, modifier: Modifier, commit: (Int) -> Unit) {
    // Keep intermediate changes local. A finished drag produces a single document command.
    var draft by remember(frame, hold) { mutableIntStateOf(hold) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("${draft}×", color = palette.blush, fontSize = 12.sp)
        Slider(
            value = draft.toFloat(),
            onValueChange = { draft = it.roundToInt() },
            onValueChangeFinished = { if (draft != hold) commit(draft) },
            valueRange = Scene.MIN_HOLD.toFloat()..Scene.MAX_HOLD.toFloat(),
            steps = Scene.MAX_HOLD - Scene.MIN_HOLD - 1,
            colors = SliderDefaults.colors(thumbColor = palette.blush, activeTrackColor = palette.rose,
                inactiveTrackColor = palette.stroke),
            modifier = Modifier.weight(1f).semantics { contentDescription = "Frame ${frame + 1} hold in ticks" },
        )
    }
}

@Composable
internal fun SheetButton(label: String, palette: BetaPalette, onClick: () -> Unit) {
    Box(Modifier.padding(end = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
        .background(palette.glassFill).clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = palette.blush, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
    }
}
