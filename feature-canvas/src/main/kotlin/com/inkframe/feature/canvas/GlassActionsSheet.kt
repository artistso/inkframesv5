package com.inkframe.feature.canvas

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.inkframe.core.model.RadialSymmetrySettings
import com.inkframe.core.model.RgbaColor
import kotlin.math.roundToInt

/**
 * Glass Actions & Plugins sheet implementing the canonical Actions menu:
 * Header ("Actions" + "Import"), 7 uniquely color-coded tabs (Add, Canvas, Share, Video,
 * Prefs, Help, Plugins), Plugins controls (Turn on, Remove, Edit layout + movable panel
 * options with 16 pt snap distance), Video time-lapse controls, Interface look switches,
 * and Canvas quick tools (Mirror View, Depth Rails, Lasso fill Alt+F, Trace Alt+T, Solo Alt+S).
 */
@Composable
internal fun GlassActionsSheet(
    state: StudioState,
    palette: BetaPalette,
    onImport: () -> Unit,
    onAddLayer: () -> Unit,
    onAddFrame: () -> Unit,
    onExportPng: () -> Unit,
    onExportGif: () -> Unit,
    onExportVideo: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onRequestRender: () -> Unit,
    currentTheme: BetaTheme = BetaTheme.PLUM,
    onSelectTheme: (BetaTheme) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val activeTab = state.interfacePrefs.activeActionsTab
    val tabAccent by animateColorAsState(
        targetValue = Color(activeTab.accentHex),
        label = "actions-tab-accent",
    )

    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 340.dp, max = 520.dp)
                .heightIn(max = 640.dp)
                .clip(shape)
                .background(UiBrush.verticalGradient(listOf(Color(0xF015071B), Color(0xEC0C0412))))
                .border(
                    1.2.dp,
                    UiBrush.linearGradient(listOf(tabAccent.copy(alpha = 0.75f), palette.stroke.copy(alpha = 0.4f), tabAccent.copy(alpha = 0.5f))),
                    shape,
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header: "Actions" title + "Import" button + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Actions",
                    color = tabAccent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.4.sp,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x224DF3FF))
                        .border(1.dp, Color(0x884DF3FF), RoundedCornerShape(10.dp))
                        .clickable {
                            onDismiss()
                            onImport()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Import",
                        color = Color(0xFF4DF3FF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0x22FFFFFF))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
            }

            // 7 uniquely color-coded tabs: Add, Canvas, Share, Video, Prefs, Help, Plugins
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ActionsTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    val accent = Color(tab.accentHex)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) accent.copy(alpha = 0.24f) else Color(0x16FFFFFF))
                            .border(
                                width = if (selected) 1.3.dp else 0.8.dp,
                                color = accent.copy(alpha = if (selected) 0.95f else 0.35f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable {
                                state.interfacePrefs = state.interfacePrefs.copy(activeActionsTab = tab)
                            }
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = tab.label,
                            color = if (selected) Color.White else accent.copy(alpha = 0.92f),
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Scrollable section body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (activeTab) {
                    ActionsTab.ADD -> AddTabContent(tabAccent, onAddLayer, onAddFrame, onImport, onDismiss)
                    ActionsTab.CANVAS -> CanvasTabContent(state, tabAccent, onRequestRender, onDismiss)
                    ActionsTab.SHARE -> ShareTabContent(tabAccent, onExportPng, onExportGif, onDismiss)
                    ActionsTab.VIDEO -> VideoTabContent(state, tabAccent, onExportVideo, onDismiss)
                    ActionsTab.PREFS -> PrefsTabContent(state, palette, tabAccent, currentTheme, onSelectTheme)
                    ActionsTab.HELP -> HelpTabContent(tabAccent, onOpenHelp, onOpenAbout, onDismiss)
                    ActionsTab.PLUGINS -> PluginsTabContent(state, tabAccent)
                }
            }
        }
    }
}

@Composable
private fun AddTabContent(
    accent: Color,
    onAddLayer: () -> Unit,
    onAddFrame: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetSectionHeader("Create & Import", accent)
    SheetActionRow("Add layer", "Create a new blank layer above the active layer", accent) {
        onAddLayer(); onDismiss()
    }
    SheetActionRow("Add frame", "Insert a new frame after the current frame", accent) {
        onAddFrame(); onDismiss()
    }
    SheetActionRow("Import artwork or archive", "Load an image or InkFrame project archive", accent) {
        onDismiss(); onImport()
    }
}

@Composable
private fun CanvasTabContent(
    state: StudioState,
    accent: Color,
    onRequestRender: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetSectionHeader("View & Drawing Tools", accent)
    SheetToggleRow(
        title = "Mirror View",
        description = "Flip the view horizontally without modifying source artwork",
        checked = state.mirrorViewEnabled,
        accent = accent,
    ) {
        state.toggleMirrorView()
        onRequestRender()
    }
    SheetToggleRow(
        title = "Lasso fill (Alt+F)",
        description = "Fill what lasso strokes go around while enabled",
        checked = state.interfacePrefs.lassoFillEnabled,
        accent = accent,
    ) {
        state.toggleLassoFill()
    }
    SheetToggleRow(
        title = "Solo view (Alt+S)",
        description = "Show only the current layer on screen (export unchanged)",
        checked = state.layerViewMode == LayerViewMode.SOLO,
        accent = accent,
    ) {
        state.toggleSoloLayerView()
        onRequestRender()
    }
    SheetToggleRow(
        title = "Trace view (Alt+T)",
        description = "Dim all other layers on screen (export unchanged)",
        checked = state.layerViewMode == LayerViewMode.TRACE,
        accent = accent,
    ) {
        state.toggleTraceLayerView()
        onRequestRender()
    }
    SheetToggleRow(
        title = "Eyedropper: current layer alone",
        description = "Sample colours from the active layer alone instead of all layers",
        checked = state.interfacePrefs.eyedropperCurrentLayerOnly,
        accent = accent,
    ) { checked ->
        state.interfacePrefs = state.interfacePrefs.copy(eyedropperCurrentLayerOnly = checked)
    }
    SheetActionRow(
        title = "In-between frame (Tweening)",
        subtitle = "Draw a slid-and-faded frame between this frame and the next; tap again for more",
        accent = accent,
    ) {
        if (state.insertInBetweenFrame()) {
            onRequestRender()
        }
    }
    SheetActionRow("Depth Rails (FG / MG / BG)", "Open the three-section rail panel and parallax preview", accent) {
        state.depthRailsOpen = true
        onDismiss()
    }
    SheetActionRow("Command Palette (Ctrl+K)", "Fuzzy-search tools, brushes, fills, effects, and themes", accent) {
        state.showCommandPalette = true
        onDismiss()
    }

    SheetSectionHeader("Layer Fills & Effects", accent)
    SheetActionRow("Grid fill", "Draw a crisp reference grid in the active brush colour", accent) {
        if (state.fillActiveLayerGrid()) onRequestRender()
        onDismiss()
    }
    SheetActionRow("Paper fill", "Place tactile warm paper grain behind existing paint on this cel", accent) {
        if (state.fillActiveLayerPaper()) onRequestRender()
        onDismiss()
    }
    SheetActionRow("Extract scanned lines", "Strip white paper into transparency while keeping dark ink lines", accent) {
        if (state.extractActiveLayerScannedLines()) onRequestRender()
        onDismiss()
    }
    SheetActionRow("Outline paint", "Add an outer ring in the active colour around opaque paint", accent) {
        if (state.outlineActiveLayer()) onRequestRender()
        onDismiss()
    }
    SheetActionRow("Flat steps (Posterize)", "Hold cel colours to 4 crisp flat steps", accent) {
        if (state.posterizeActiveLayerFlatSteps()) onRequestRender()
        onDismiss()
    }
}

@Composable
private fun ShareTabContent(
    accent: Color,
    onExportPng: () -> Unit,
    onExportGif: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetSectionHeader("Export Artwork", accent)
    SheetActionRow("Export PNG", "Save the current frame as a lossless PNG image", accent) {
        onDismiss(); onExportPng()
    }
    SheetActionRow("Export GIF", "Save the animation loop as an animated GIF", accent) {
        onDismiss(); onExportGif()
    }
}

@Composable
private fun VideoTabContent(
    state: StudioState,
    accent: Color,
    onExportVideo: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetSectionHeader("Time-lapse & Video", accent)
    SheetActionRow("Time-lapse Replay", "Replay the recorded drawing session in-app", accent) {
        state.statusMessage = if (state.interfacePrefs.timeLapseRecording) {
            "Time-lapse Replay ready"
        } else {
            "Turn on Time-lapse Recording to capture replay frames"
        }
        onDismiss()
    }
    SheetToggleRow(
        title = "Time-lapse Recording",
        description = "Record drawing progress for replay and video export",
        checked = state.interfacePrefs.timeLapseRecording,
        accent = accent,
    ) { checked ->
        state.interfacePrefs = state.interfacePrefs.copy(timeLapseRecording = checked)
    }
    SheetActionRow("Export time-lapse video", "Encode and export the animation as MP4 video", accent) {
        onDismiss(); onExportVideo()
    }
}

@Composable
private fun PrefsTabContent(
    state: StudioState,
    palette: BetaPalette,
    accent: Color,
    currentTheme: BetaTheme,
    onSelectTheme: (BetaTheme) -> Unit,
) {
    val prefs = state.interfacePrefs
    val panelPrefs = state.panelBehavior

    SheetSectionHeader("Studio Themes", accent)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BetaTheme.entries.forEach { candidate ->
            val selected = candidate == currentTheme
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) accent.copy(alpha = 0.22f) else Color(0x14FFFFFF))
                    .border(
                        1.dp,
                        if (selected) accent else palette.stroke.copy(alpha = 0.30f),
                        RoundedCornerShape(12.dp),
                    )
                    .clickable { onSelectTheme(candidate) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = candidate.displayName,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = candidate.shortDesc,
                        color = palette.dim,
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    candidate.swatchBar.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(0.8.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                        )
                    }
                }
            }
        }
    }

    SheetSectionHeader("Interface Look", accent)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x16FFFFFF))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Interface size", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${(prefs.uiScaleFactor * 100).roundToInt()}%", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = prefs.uiScaleFactor,
            onValueChange = { state.interfacePrefs = prefs.withScale(it) },
            valueRange = 0.8f..1.35f,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = accent,
                inactiveTrackColor = Color(0x33FFFFFF),
            ),
        )
    }
    SheetToggleRow(
        title = "Undo/redo notices",
        description = "Show brief toast notices when actions are undone or redone",
        checked = prefs.showUndoRedoNotices,
        accent = accent,
    ) { state.interfacePrefs = prefs.copy(showUndoRedoNotices = it) }
    SheetToggleRow(
        title = "Frosted glass sliders",
        description = "Use translucent frosted glass styling on side sliders",
        checked = prefs.frostedGlassSliders,
        accent = accent,
    ) { state.interfacePrefs = prefs.copy(frostedGlassSliders = it) }
    SheetToggleRow(
        title = "Coloured brush previews",
        description = "Draw brush sample strokes in the active colour instead of white",
        checked = prefs.coloredBrushPreviews,
        accent = accent,
    ) { state.interfacePrefs = prefs.copy(coloredBrushPreviews = it) }

    SheetSectionHeader("Pen Buttons", accent)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PenButtonAction.entries.forEach { action ->
            val selected = panelPrefs.penButtonAction == action
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) accent.copy(alpha = 0.28f) else Color(0x18FFFFFF))
                    .border(1.dp, accent.copy(alpha = if (selected) 0.95f else 0.35f), RoundedCornerShape(8.dp))
                    .clickable { state.panelBehavior = panelPrefs.copy(penButtonAction = action) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = action.label.replace("Pop-up palette", "Palette"),
                    color = if (selected) Color.White else accent.copy(alpha = 0.9f),
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }

    SheetSectionHeader("Canvas Surround & Symmetry", accent)
    val surroundPresets = listOf(
        "Plum" to RgbaColor(0.09f, 0.01f, 0.07f, 1f),
        "Black" to RgbaColor(0f, 0f, 0f, 1f),
        "Charcoal" to RgbaColor(0.11f, 0.11f, 0.13f, 1f),
        "Grey" to RgbaColor(0.28f, 0.28f, 0.30f, 1f),
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        surroundPresets.forEach { (label, swatch) ->
            val selected = (state.canvasSurroundColor.toArgb() and 0xFFFFFF) == (swatch.toArgb() and 0xFFFFFF)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x18FFFFFF))
                    .border(1.dp, if (selected) accent else palette.stroke.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                    .clickable { state.canvasSurroundColor = swatch }
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(Color(swatch.toArgb()))
                        .border(0.8.dp, Color.White.copy(alpha = 0.6f), CircleShape),
                )
                Text(label, color = if (selected) Color.White else palette.dim, fontSize = 8.5.sp, maxLines = 1)
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x16FFFFFF))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Radial symmetry segments", color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${state.radialSymmetry.clampedSegments}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = state.radialSymmetry.clampedSegments.toFloat(),
            onValueChange = { state.radialSymmetry = state.radialSymmetry.withSegments(it.roundToInt()) },
            valueRange = RadialSymmetrySettings.MIN_SEGMENTS.toFloat()..RadialSymmetrySettings.MAX_SEGMENTS.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = accent,
                inactiveTrackColor = Color(0x33FFFFFF),
            ),
        )
    }
}

@Composable
private fun HelpTabContent(
    accent: Color,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetSectionHeader("Help & Shortcuts", accent)
    SheetActionRow("User guide & gestures", "View touch, S Pen, and radial node shortcuts", accent) {
        onDismiss(); onOpenHelp()
    }
    SheetActionRow("Keyboard shortcuts", "Alt+S Solo · Alt+T Trace · Alt+F Lasso fill", accent) {}
    SheetActionRow("About InkFrame Studio", "Version and runtime information", accent) {
        onDismiss(); onOpenAbout()
    }
}

@Composable
private fun PluginsTabContent(
    state: StudioState,
    accent: Color,
) {
    val p = state.panelBehavior
    val ip = state.interfacePrefs

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (ip.pluginsEnabled) accent.copy(alpha = 0.28f) else Color(0x18FFFFFF))
                .border(1.dp, accent.copy(alpha = if (ip.pluginsEnabled) 0.95f else 0.4f), RoundedCornerShape(10.dp))
                .clickable { state.interfacePrefs = ip.copy(pluginsEnabled = !ip.pluginsEnabled) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (ip.pluginsEnabled) "Turn on ✓" else "Turn on",
                color = if (ip.pluginsEnabled) Color.White else accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x18FF5C8A))
                .border(1.dp, Color(0x77FF5C8A), RoundedCornerShape(10.dp))
                .clickable {
                    state.interfacePrefs = ip.copy(pluginsEnabled = false)
                    state.statusMessage = "Plugin removed from active layout"
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("Remove", color = Color(0xFFFF8AA8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }

    SheetSectionHeader("Edit layout", accent)
    Text(
        text = "Panels that float, snap to the edges and to each other, fold to a tab and make room for the canvas, and bars you move anywhere, kept for each way the screen turns.",
        color = Color.White.copy(alpha = 0.72f),
        fontSize = 10.sp,
        lineHeight = 14.sp,
    )

    SheetToggleRow(
        title = "Movable panels",
        description = "Layers, brush library, and colour panel float where placed and snap to edges",
        checked = p.movablePanels,
        accent = accent,
    ) { state.panelBehavior = p.copy(movablePanels = it) }
    SheetToggleRow(title = "Layers panel can float", description = null, checked = p.layersCanFloat, accent = accent) {
        state.panelBehavior = p.copy(layersCanFloat = it)
    }
    SheetToggleRow(title = "Brush library can float", description = null, checked = p.brushLibraryCanFloat, accent = accent) {
        state.panelBehavior = p.copy(brushLibraryCanFloat = it)
    }
    SheetToggleRow(title = "Snap to edges and panels", description = null, checked = p.snapToEdgesAndPanels, accent = accent) {
        state.panelBehavior = p.copy(snapToEdgesAndPanels = it)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x16FFFFFF))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Snap distance", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${p.snapDistancePt.roundToInt()} pt", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = p.snapDistancePt,
            onValueChange = { state.panelBehavior = p.copy(snapDistancePt = it) },
            valueRange = 0f..40f,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = accent,
                inactiveTrackColor = Color(0x33FFFFFF),
            ),
        )
    }

    SheetToggleRow(title = "Panels fold to a tab", description = null, checked = p.panelsFoldToTab, accent = accent) {
        state.panelBehavior = p.copy(panelsFoldToTab = it)
    }
    SheetToggleRow(title = "Docked panels make room", description = null, checked = p.dockedPanelsMakeRoom, accent = accent) {
        state.panelBehavior = p.copy(dockedPanelsMakeRoom = it)
    }
    SheetToggleRow(
        title = "All panels float",
        description = "Every other panel tears off and floats with Fold, Hide, Pin to Top and Reset Position",
        checked = p.allPanelsFloat,
        accent = accent,
    ) { state.panelBehavior = p.copy(allPanelsFloat = it) }
}

@Composable
private fun SheetSectionHeader(title: String, accent: Color) {
    Text(
        text = title,
        color = accent,
        fontSize = 12.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 0.5.sp,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun SheetActionRow(
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x18FFFFFF))
            .border(0.8.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = Color.White.copy(alpha = 0.7f), fontSize = 9.5.sp, lineHeight = 13.sp)
    }
}

@Composable
private fun SheetToggleRow(
    title: String,
    description: String?,
    checked: Boolean,
    accent: Color,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFFFFF))
            .clickable { onChecked(!checked) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = if (checked) accent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            if (description != null) {
                Text(description, color = Color.White.copy(alpha = 0.65f), fontSize = 9.sp, lineHeight = 12.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0x33FFFFFF),
            ),
        )
    }
}
