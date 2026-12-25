package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.style.TextOverflow
import com.inkframe.core.model.ArtworkEditDecision
import com.inkframe.core.model.BlendMode
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import com.inkframe.core.model.OnionSkinSettings
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val InfoPanelShape = RoundedCornerShape(28.dp)
private val InfoCardShape = RoundedCornerShape(16.dp)

@Composable
internal fun GlassExportFailure(reason: String, palette: BetaPalette, onDismiss: () -> Unit) {
    GlassModalShell("EXPORT FAILED", "YOUR PROJECT IS UNCHANGED", palette, onDismiss) {
        Text(reason, color = Color.White, fontSize = 14.sp, lineHeight = 21.sp)
        ModalPill("CLOSE", palette, selected = true, onClick = onDismiss)
    }
}

@Composable
internal fun GlassAboutDialog(
    palette: BetaPalette,
    projectSummary: String,
    onCopyReport: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassModalShell(
        title = "INKFRAME STUDIO",
        subtitle = "THE GLASS HORIZON · NATIVE ANDROID",
        palette = palette,
        onDismiss = onDismiss,
    ) {
        InfoBlock(
            heading = "OFFLINE-FIRST STUDIO",
            body = "Native Kotlin, Jetpack Compose, and OpenGL ES drawing and frame-by-frame animation studio. No ads, no subscriptions, no accounts, no analytics, and no internet permission.",
            palette = palette,
        )
        InfoBlock(
            heading = "CURRENT WORKSPACE",
            body = projectSummary,
            palette = palette,
        )
        InfoBlock(
            heading = "OPEN SOURCE · MIT LICENSE",
            body = "Created for artists who want a calm, luminous, distraction-free animation desk on Android tablets and phones.",
            palette = palette,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill("COPY STUDIO REPORT", palette, selected = true, onClick = onCopyReport)
            ModalPill("CLOSE", palette, selected = false, onClick = onDismiss)
        }
    }
}

@Composable
internal fun GlassQuickHelpDialog(
    palette: BetaPalette,
    onOpenGallery: () -> Unit,
    onSaveArchive: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassModalShell(
        title = "QUICK HELP",
        subtitle = "GESTURES, STYLUS & ANIMATION WORKFLOW",
        palette = palette,
        onDismiss = onDismiss,
    ) {
        InfoBlock(
            heading = "DRAWING & S PEN",
            body = "Draw with finger or S Pen. Pressure controls size/flow and tilt/orientation modulates calligraphic brushes. Flip or press hardware eraser to erase without switching tools. Go to Tools → Brush → Lab to tune a brush, save a named preset or exchange .inkbrush files.",
            palette = palette,
        )
        InfoBlock(
            heading = "MULTI-FINGER GESTURES",
            body = "Pinch, pan or rotate the whole sheet with two fingers. The frame board stays in reach at the edges. Tap with two fingers to undo a stroke or three to redo.",
            palette = palette,
        )
        InfoBlock(
            heading = "FRAMES & TIMING",
            body = "Tap a perimeter marker or drag the scrub rail. Frames → Cels offers copy, cut, paste and duplicate. Frames → Timing sets holds, FPS, playback range and cycles. Open Studio there to adjust onion skin and the cyan Ghost Trail.",
            palette = palette,
        )
        InfoBlock(
            heading = "COLOR & SHORTCUTS",
            body = "Color → Mix accepts RGB or hex. Pin up to 12 favorite colors. Drag a command away to keep it handy, then drag it back to its parent to return it. Studio → Reset UI restores the layout.",
            palette = palette,
        )
        InfoBlock(
            heading = "LAYERS & ARTWORK",
            body = "Open Layers → Stack to select, rename, reorder, lock, hide, blend and adjust a layer. Layers → Image adds a picture on its own layer at the selected frame. Select → Flip mirrors an authored cel. Unlock and show the layer before editing.",
            palette = palette,
        )
        InfoBlock(
            heading = "LASSO & PERSPECTIVE",
            body = "Show and unlock an authored cel. Choose Select → Lasso and trace around the ink. Drag inside to move, or pull any corner for perspective. Two fingers still pan and zoom. Keep the drawing on the paper. Reset returns to the original shape. Cancel keeps the original pixels. Apply commits one pixel edit. Use Actions → Undo to reverse it.",
            palette = palette,
        )
        InfoBlock(
            heading = "HISTORY",
            body = "Open History for document Undo/Redo (frames, holds, layers and cels). Stroke and flip Undo use the pixel history. New pixel changes discard document redo. History belongs to the open project session.",
            palette = palette,
        )
        InfoBlock(
            heading = "PROJECTS & EXPORT",
            body = "Studio → Rename changes the document title. Save an .inkframe copy before using Gallery → Recover to open the previous autosave. Gallery → Export saves the current frame as a PNG still or the playback range as GIF, video or a PNG ZIP.",
            palette = palette,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill("OPEN GALLERY", palette, selected = true, onClick = onOpenGallery)
            ModalPill("SAVE .INKFRAME", palette, selected = false, onClick = onSaveArchive)
            ModalPill("CLOSE", palette, selected = false, onClick = onDismiss)
        }
    }
}

@Composable
internal fun GlassReportDialog(
    palette: BetaPalette,
    drawingSummary: String,
    projectSummary: String,
    copied: Boolean,
    onCopyReport: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassModalShell(
        title = "STUDIO REPORT",
        subtitle = "LIVE DRAWING, TOUCH & OPENGL VERIFICATION",
        palette = palette,
        onDismiss = onDismiss,
    ) {
        InfoBlock(
            heading = "DRAWING & ENGINE TELEMETRY",
            body = drawingSummary,
            palette = palette,
        )
        InfoBlock(
            heading = "WORKSPACE STATE",
            body = projectSummary,
            palette = palette,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill(if (copied) "COPIED" else "COPY REPORT", palette, selected = true, onClick = onCopyReport)
            ModalPill("CLOSE", palette, selected = false, onClick = onDismiss)
        }
    }
}

@Composable
internal fun GlassModalShell(
    title: String,
    subtitle: String,
    palette: BetaPalette,
    onDismiss: () -> Unit,
    wide: Boolean = false,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x99080008))
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .then(
                        if (wide) Modifier.widthIn(max = 640.dp).fillMaxWidth()
                        else Modifier.fillMaxWidth(0.76f).widthIn(min = 340.dp, max = 760.dp),
                    )
                    .clip(InfoPanelShape)
                    .background(UiBrush.verticalGradient(listOf(palette.violet.copy(alpha = 0.97f), Color(0xFA140712))))
                    .border(1.dp, palette.stroke, InfoPanelShape)
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = title,
                            color = Color.White,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            letterSpacing = 2.4.sp,
                        )
                        Text(
                            text = subtitle,
                            color = palette.dim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp,
                        )
                    }
                    ModalPill("×", palette, selected = false, onClick = onDismiss)
                }
                content()
            }
        }
    }
}

@Composable
private fun InfoBlock(heading: String, body: String, palette: BetaPalette) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(InfoCardShape)
            .background(Color(0x22FFF0F3))
            .border(1.dp, palette.stroke.copy(alpha = 0.5f), InfoCardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = heading,
            color = palette.rose,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.2.sp,
        )
        Text(
            text = body,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
    }
}

@Composable
internal fun ModalPill(
    label: String,
    palette: BetaPalette,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(
                if (selected) UiBrush.linearGradient(listOf(palette.accent, palette.accentDeep))
                else UiBrush.linearGradient(listOf(Color(0x6614000E), palette.glassStrong)),
            )
            .border(1.dp, if (selected) palette.rim else palette.stroke, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = if (enabled) 1f else 0.40f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.9.sp,
        )
    }
}

/** Preview settings are isolated in a dialog so a stylus cannot paint through the controls. */
@Composable
internal fun GlassAnimationDialog(
    state: StudioState,
    palette: BetaPalette,
    onRender: () -> Unit,
    onOpenHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val fps = state.project.canvas.fps
    val scene = state.scene
    val range = scene.playbackRange
    val duration = range.sumOf { scene.holdAt(it).toLong() }.toDouble() / fps
    val onion = state.onionSkin
    fun seek(frame: Int) {
        state.setFrame(frame)
        onRender()
    }
    GlassModalShell(
        title = "ANIMATION PREVIEW",
        subtitle = "TIMING & ONION SKIN",
        palette = palette,
        onDismiss = onDismiss,
        wide = true,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("PLAYBACK · $fps FPS", color = palette.rose, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            ModalPill("HISTORY", palette, false, onClick = onOpenHistory)
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ModalPill("−", palette, false) { state.setFps(fps - 1) }
            for (preset in listOf(8, 12, 24, 30)) {
                ModalPill("$preset", palette, fps == preset) { state.setFps(preset) }
            }
            ModalPill("+", palette, false) { state.setFps(fps + 1) }
        }
        Text(
            "Range ${range.first + 1}–${range.last + 1} · ${String.format(java.util.Locale.US, "%.2f", duration)} s",
            color = Color.White, fontSize = 13.sp,
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ModalPill("SET IN", palette, state.currentFrame == range.first) { state.setInPointToCurrent(); onRender() }
            ModalPill("SET OUT", palette, state.currentFrame == range.last) { state.setOutPointToCurrent(); onRender() }
            ModalPill("FULL RANGE", palette, false) { state.clearPlaybackRange(); onRender() }
            ModalPill(if (scene.loop) "LOOP" else "PLAY ONCE", palette, scene.loop) { state.toggleLoop() }
        }
        if (scene.frameCount > 1) {
            AnimationSlider("Frame ${state.currentFrame + 1} / ${scene.frameCount}", state.currentFrame.toFloat(),
                0f..(scene.frameCount - 1).toFloat(), palette) { value -> seek(value.roundToInt()) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ModalPill("◀", palette, false) { seek(state.currentFrame - 1) }
            Text("HOLD ${state.currentHold}", color = Color.White, fontSize = 12.sp)
            ModalPill("−", palette, false) { state.adjustCurrentHold(-1); onRender() }
            ModalPill("+", palette, false) { state.adjustCurrentHold(1); onRender() }
            ModalPill("▶", palette, false) { seek(state.currentFrame + 1) }
        }
        val trail = state.ghostTrail
        Text("GHOST TRAIL", color = palette.rose, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ModalPill(if (trail.enabled) "TRAIL ON" else "TRAIL OFF", palette, trail.enabled) {
                state.updateGhostTrail { it.copy(enabled = !it.enabled) }
            }
            ModalPill("DURING PLAY", palette, trail.duringPlayback && trail.enabled) {
                state.updateGhostTrail { it.copy(enabled = true, duringPlayback = !it.duringPlayback || !it.enabled) }
            }
            ModalPill("PREVIEW", palette, state.isPlaying) {
                state.togglePlay()
                onRender()
                if (state.isPlaying) onDismiss()
            }
        }
        Text("Cyan afterimages replace past onions while enabled. Exports stay clean.",
            color = Color.White, fontSize = 12.sp)
        if (trail.enabled) {
            AnimationSlider("Look back · ${trail.depth} frames", trail.depth.toFloat(), 1f..8f, palette, steps = 6) {
                value -> state.updateGhostTrail { it.copy(depth = value.roundToInt()) }
            }
            AnimationSlider("Trail strength · ${(trail.strength * 100).roundToInt()}%", trail.strength, .05f..1f, palette) {
                value -> state.updateGhostTrail { it.copy(strength = value) }
            }
        }
        Text("ONION SKIN", color = palette.rose, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ModalPill(if (onion.enabled) "ON" else "OFF", palette, onion.enabled) {
                state.updateOnionSkin { it.copy(enabled = !it.enabled) }
            }
            ModalPill(if (onion.allVisibleLayers) "VISIBLE LAYERS" else "ACTIVE LAYER", palette, onion.allVisibleLayers) {
                state.updateOnionSkin { it.copy(allVisibleLayers = !it.allVisibleLayers) }
            }
            ModalPill("RESET", palette, false) { state.updateOnionSkin { OnionSkinSettings() } }
        }
        if (onion.enabled) {
            val maxRange = OnionSkinSettings.MAX_RANGE.toFloat()
            if (!trail.enabled) AnimationSlider("Past (red) · ${onion.framesBefore}", onion.framesBefore.toFloat(), 0f..maxRange, palette,
                steps = OnionSkinSettings.MAX_RANGE - 1) { v ->
                state.updateOnionSkin { it.copy(framesBefore = v.roundToInt()) }
            }
            AnimationSlider("Future (blue) · ${onion.framesAfter}", onion.framesAfter.toFloat(), 0f..maxRange, palette,
                steps = OnionSkinSettings.MAX_RANGE - 1) { v ->
                state.updateOnionSkin { it.copy(framesAfter = v.roundToInt()) }
            }
            AnimationSlider("Near opacity · ${(onion.nearOpacity * 100).roundToInt()}%", onion.nearOpacity, 0f..1f, palette) { v ->
                state.updateOnionSkin { it.copy(nearOpacity = v, farOpacity = minOf(it.farOpacity, v)) }
            }
            AnimationSlider("Far opacity · ${(onion.farOpacity * 100).roundToInt()}%", onion.farOpacity, 0f..1f, palette) { v ->
                state.updateOnionSkin { it.copy(farOpacity = v, nearOpacity = maxOf(it.nearOpacity, v)) }
            }
            AnimationSlider("Tint · ${(onion.tintStrength * 100).roundToInt()}%", onion.tintStrength, 0f..1f, palette) { v ->
                state.updateOnionSkin { it.copy(tintStrength = v) }
            }
        }
        ModalPill("DONE", palette, true, onClick = onDismiss)
    }
}

@Composable
internal fun AnimationSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    palette: BetaPalette,
    steps: Int = 0,
    onFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    Column {
        Text(label, color = Color.White, fontSize = 12.sp)
        Slider(
            modifier = Modifier.fillMaxWidth(),
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = palette.rim,
                activeTrackColor = palette.accent,
                inactiveTrackColor = palette.stroke.copy(alpha = 0.45f),
            ),
        )
    }
}

/** Layer ordering is top-to-bottom in the panel, matching the rendered stack. */
@Composable
internal fun GlassLayersDialog(
    state: StudioState,
    palette: BetaPalette,
    onDelete: () -> Unit,
    onOpenHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val layer = state.activeLayer
    val layers = state.scene.layers
    val index = layers.indexOfFirst { it.id == layer.id }
    var name by remember(layer.id, layer.name) { mutableStateOf(layer.name) }
    var opacityGesture by remember(layer.id) { mutableStateOf(Any()) }
    GlassModalShell("LAYER STUDIO", "${layers.size} LAYERS · FRAME ${state.currentFrame + 1}",
        palette, onDismiss, wide = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ModalPill("+ ADD LAYER", palette, false) { state.addLayer() }
            ModalPill("HISTORY", palette, false, onClick = onOpenHistory)
            ModalPill("DONE", palette, true, onClick = onDismiss)
        }
        Text("TOP OF STACK", color = palette.rose, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        for (item in layers.asReversed()) {
            val selected = item.id == layer.id
            Row(
                modifier = Modifier.fillMaxWidth().clip(InfoCardShape)
                    .background(if (selected) palette.accent.copy(alpha = 0.24f) else Color(0x22FFF0F3))
                    .border(1.dp, if (selected) palette.rim else palette.stroke.copy(alpha = 0.45f), InfoCardShape)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(1f).clickable { state.selectLayer(item.id) }.padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(item.name, color = Color.White, fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${if (selected) "ACTIVE · " else ""}${(item.opacity * 100).roundToInt()}% · ${item.blendMode.displayName}",
                        color = palette.dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                ModalPill(if (item.visible) "VISIBLE" else "HIDDEN", palette, item.visible) {
                    state.toggleLayerVisible(item.id)
                }
                ModalPill(if (item.locked) "LOCKED" else "UNLOCKED", palette, item.locked) {
                    state.toggleLayerLocked(item.id)
                }
            }
        }
        Text("ACTIVE LAYER", color = palette.rose, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(64) },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = palette.rim,
                    unfocusedBorderColor = palette.stroke,
                    focusedLabelColor = palette.rim,
                    unfocusedLabelColor = palette.dim,
                    cursorColor = palette.rim,
                ),
            )
            ModalPill("RENAME", palette, false) { state.renameLayer(layer.id, name) }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (index < layers.lastIndex) ModalPill("MOVE UP", palette, false) { state.moveLayerUp(layer.id) }
            if (index > 0) ModalPill("MOVE DOWN", palette, false) { state.moveLayerDown(layer.id) }
            ModalPill("DELETE", palette, false, onClick = onDelete)
        }
        AnimationSlider(
            "Opacity · ${(layer.opacity * 100).roundToInt()}%", layer.opacity, 0f..1f, palette,
            onFinished = { opacityGesture = Any() },
        ) {
            state.setLayerOpacity(layer.id, it, group = opacityGesture)
        }
        Text("BLEND · ${layer.blendMode.displayName}", color = Color.White, fontSize = 12.sp)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (mode in BlendMode.entries) {
                ModalPill(mode.displayName.uppercase(), palette, layer.blendMode == mode) {
                    state.setLayerBlendMode(layer.id, mode)
                }
            }
        }
    }
}

@Composable
internal fun GlassArtworkConfirmation(
    decision: ArtworkEditDecision.Confirm,
    palette: BetaPalette,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    GlassModalShell("CONFIRM EDIT", "ARTWORK SAFETY", palette, onDismiss, wide = true) {
        Text(decision.description, color = Color.White, fontSize = 14.sp, lineHeight = 21.sp)
        Text("Recover this edit from History during the current project session.", color = palette.dim, fontSize = 12.sp)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ModalPill("CANCEL", palette, true, onClick = onDismiss)
            ModalPill(decision.actionLabel, palette, false, onClick = onConfirm)
        }
    }
}

/** Separate document and brush histories, with the next document actions explicitly named. */
@Composable
internal fun GlassHistoryDialog(
    state: StudioState,
    palette: BetaPalette,
    onPixelUndo: () -> Unit,
    onPixelRedo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val history = state.editHistory
    val available = !state.isBusy
    GlassModalShell("HISTORY STUDIO", "FRAME ${state.currentFrame + 1}",
        palette, onDismiss, wide = true) {
        Text("DOCUMENT EDITS", color = palette.rose, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(state.activeLayer.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${history.undoLabels.size} undo · ${history.redoLabels.size} redo",
            color = Color.White, fontSize = 13.sp)
        Column(
            Modifier.fillMaxWidth().clip(InfoCardShape).background(Color(0x22FFF0F3)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModalPill("↶ UNDO EDIT", palette, history.canUndo, enabled = available && history.canUndo) {
                    state.undoDocumentEdit()
                }
                Text(history.undoLabels.firstOrNull() ?: "Nothing to undo", color = Color.White, fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModalPill("↷ REDO EDIT", palette, history.canRedo, enabled = available && history.canRedo) {
                    state.redoDocumentEdit()
                }
                Text(history.redoLabels.firstOrNull() ?: "Nothing to redo", color = Color.White, fontSize = 12.sp)
            }
        }
        if (history.undoLabels.isNotEmpty()) {
            Text("RECENT EDITS", color = palette.rose, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            for ((index, label) in history.undoLabels.take(12).withIndex()) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                        .background(if (index == 0) palette.accent.copy(alpha = 0.24f) else Color(0x12FFF0F3))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (index == 0) Text("LATEST", color = palette.rose, fontSize = 10.sp)
                }
            }
        }
        Text("BRUSH & PIXEL HISTORY", color = palette.rose, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill("↶ UNDO PIXELS", palette, state.canUndo, enabled = available && state.canUndo, onClick = onPixelUndo)
            ModalPill("↷ REDO PIXELS", palette, state.canRedo, enabled = available && state.canRedo, onClick = onPixelRedo)
        }
        Text(
            "Document edits restore frame/layer structure and cel references, not earlier pixel versions. " +
                "Pixel changes discard document redo. The last 48 document edits are kept for this open project; reopening a project starts a new history.",
            color = palette.dim, fontSize = 12.sp, lineHeight = 17.sp,
        )
        ModalPill("DONE", palette, true, onClick = onDismiss)
    }
}
