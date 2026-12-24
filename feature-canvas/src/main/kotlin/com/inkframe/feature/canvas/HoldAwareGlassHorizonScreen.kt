package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import com.inkframe.core.model.InkBrushFile
import com.inkframe.core.model.MediaTypes
import com.inkframe.core.model.NamedBrushPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.inkframe.core.model.BrushAdjustments
import com.inkframe.core.model.BrushLabPresets

/**
 * Adds the bounded parity controls currently layered over the native Glass Horizon shell.
 *
 * Hold timing, new-project, and Brush Lab launchers sit in the right command field, outside
 * CanvasView's direct MotionEvent routing. Dialog windows intercept input so S Pen interaction
 * with their controls cannot leak through and paint on the artwork beneath them.
 */
@Composable
fun HoldAwareGlassHorizonScreen(state: StudioState = viewModel()) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val presetPrefs = remember(context) {
        context.getSharedPreferences("glass-horizon-brush-presets", android.content.Context.MODE_PRIVATE)
    }
    var savedPresets by remember(presetPrefs) {
        mutableStateOf(
            com.inkframe.core.model.BrushPresetCodec.decodeList(
                presetPrefs.getString("presets_json", "").orEmpty(),
            ),
        )
    }
    fun persistPresets(next: List<com.inkframe.core.model.NamedBrushPreset>) {
        savedPresets = next
        presetPrefs.edit()
            .putString("presets_json", com.inkframe.core.model.BrushPresetCodec.encodeList(next))
            .apply()
    }
    val brushSession = remember(state) { BrushLabSessionRegistry.forState(state) }
    val scope = rememberCoroutineScope()
    var pendingBrush by rememberSaveable { mutableStateOf<String?>(null) }
    var labNotice by rememberSaveable { mutableStateOf("") }
    fun feedback(message: String) {
        labNotice = message
        state.statusMessage = message
    }
    fun useBrush(entry: NamedBrushPreset) {
        state.chooseBrush(brushSession.record(entry.brush))
    }
    val writeBrush = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val frozen = pendingBrush
        pendingBrush = null
        if (uri == null || frozen == null) {
            feedback("Brush export cancelled")
        } else scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                        it.write(frozen.toByteArray(Charsets.UTF_8))
                    }
                }
            }
            feedback(if (result.isSuccess) "Brush exported" else "Could not write brush. Try a different folder.")
        }
    }
    val readBrush = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            feedback("Brush import cancelled")
        } else scope.launch {
            val active = state.brush
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(context.contentResolver.openInputStream(uri)).buffered().use {
                        InkBrushFile.read(it, active)
                    }
                }
            }
            result.fold(
                onSuccess = { imported ->
                    val entry = imported.preset
                    persistPresets(listOf(entry) + savedPresets)
                    useBrush(entry)
                    feedback(if (imported.legacy) "Imported compatible legacy settings · ${entry.name}"
                        else "Imported and selected · ${entry.name}")
                },
                onFailure = { feedback("Could not load brush. Choose one valid .inkbrush up to 64 KiB.") },
            )
        }
    }
    var showBrushLab by rememberSaveable { mutableStateOf(false) }
    var showProjectCreator by rememberSaveable { mutableStateOf(false) }
    var blankCanvasGeneration by rememberSaveable { mutableLongStateOf(0L) }
    var canvasSignature by rememberSaveable {
        mutableStateOf(ProjectCanvasRecreation.signature(state.project))
    }
    val observedBrush = state.brush
    val observedProject = state.project

    // ClosedBetaGlassHorizonScreen still selects factory brushes directly. Reconcile that
    // brush-id transition with the ViewModel-associated session cache so each brush regains
    // its own live edits after tool switches and Activity configuration changes.
    LaunchedEffect(observedBrush) {
        val restored = brushSession.observe(observedBrush)
        if (restored != observedBrush) state.updateBrush { restored }
    }

    LaunchedEffect(state.showBrushSettings) {
        if (state.showBrushSettings) {
            state.showBrushSettings = false
            state.updateBrush { current ->
                brushSession.record(BrushAdjustments.normalized(current))
            }
            showProjectCreator = false
            showBrushLab = true
        }
    }

    LaunchedEffect(state.showProjectCreator) {
        if (state.showProjectCreator) {
            state.showProjectCreator = false
            showBrushLab = false
            showProjectCreator = true
        }
    }

    // Archive open/recovery restores pixels into the existing engine before replacing the
    // Project model, so those paths must not recreate CanvasView. A blank project whose size
    // changed outside this wrapper (the legacy Gallery NEW action) is safe to recreate.
    LaunchedEffect(observedProject.id) {
        val decision = ProjectCanvasRecreation.observe(canvasSignature, observedProject)
        canvasSignature = decision.nextSignature
        if (decision.recreate) blankCanvasGeneration += 1L
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // CanvasView is constructed with immutable pixel dimensions. This generation advances
        // only for blank template/custom creation, never for archive open or recovery with art.
        key(blankCanvasGeneration) {
            ClosedBetaGlassHorizonScreen(state = state)
        }
    }

    if (showBrushLab) {
        GlassBrushLabDialog(
            brush = state.brush,
            savedPresets = savedPresets,
            notice = labNotice,
            onImportPreset = { readBrush.launch(arrayOf("*/*")) },
            onExportPreset = { entry ->
                pendingBrush = InkBrushFile.encode(entry)
                writeBrush.launch(MediaTypes.sanitizeBaseName(entry.name) + ".inkbrush")
            },
            onChange = { transform ->
                state.updateBrush { current -> brushSession.record(transform(current)) }
            },
            onPreset = { preset ->
                state.updateBrush { current ->
                    brushSession.record(BrushLabPresets.apply(current, preset))
                }
                feedback("Feel · ${preset.displayName}")
            },
            onSavePreset = { name ->
                val normalized = BrushAdjustments.normalized(state.brush)
                val label = name.trim().ifBlank { "${normalized.name} #${savedPresets.size + 1}" }.take(80)
                val entry = com.inkframe.core.model.NamedBrushPreset(
                    id = java.util.UUID.randomUUID().toString(),
                    name = label,
                    brush = normalized,
                )
                persistPresets(listOf(entry) + savedPresets)
                feedback("Saved · $label")
            },
            onApplyNamedPreset = { preset ->
                useBrush(preset)
                feedback("Using · ${preset.name}")
            },
            onDeletePreset = { preset ->
                persistPresets(savedPresets.filterNot { it.id == preset.id })
                feedback("Deleted · ${preset.name}")
            },
            onReset = {
                state.updateBrush { current -> brushSession.reset(current) }
                feedback("Reset · ${state.brush.name}")
            },
            onDismiss = { showBrushLab = false },
        )
    }

    if (showProjectCreator) {
        GlassProjectCreatorDialog(
            onCreate = { project ->
                showProjectCreator = false
                canvasSignature = ProjectCanvasRecreation.signature(project)
                blankCanvasGeneration += 1L
                state.replaceProject(project)
                state.statusMessage = buildString {
                    append("NEW · ")
                    append(project.name.uppercase())
                    append(" · ")
                    append(project.canvas.widthPx)
                    append("×")
                    append(project.canvas.heightPx)
                }
            },
            onDismiss = { showProjectCreator = false },
        )
    }
}

@Composable
private fun HoldControl(
    hold: Int,
    onIncrease: () -> Unit,
    onDecrease: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(CommandPillShape)
            .background(Color(0xB31A001A))
            .border(1.dp, Color(0x99F7CAC9), CommandPillShape)
            .padding(horizontal = 5.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HoldGlassButton(
            label = "+",
            actionLabel = "Increase frame hold",
            enabled = hold < 8,
            onClick = onIncrease,
        )
        HoldLabel(hold = hold, stacked = true)
        HoldGlassButton(
            label = "−",
            actionLabel = "Decrease frame hold",
            enabled = hold > 1,
            onClick = onDecrease,
        )
    }
}

/** Compact-height reflow that stays clear of the lower-right Glass Horizon command node. */
@Composable
private fun CompactHoldControl(
    hold: Int,
    onIncrease: () -> Unit,
    onDecrease: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CommandButtonShape)
            .background(Color(0xB31A001A))
            .border(1.dp, Color(0x99F7CAC9), CommandButtonShape)
            .padding(horizontal = 5.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HoldGlassButton(
            label = "−",
            actionLabel = "Decrease frame hold",
            enabled = hold > 1,
            onClick = onDecrease,
        )
        HoldLabel(hold = hold, stacked = false)
        HoldGlassButton(
            label = "+",
            actionLabel = "Increase frame hold",
            enabled = hold < 8,
            onClick = onIncrease,
        )
    }
}

@Composable
private fun HoldLabel(hold: Int, stacked: Boolean) {
    BasicText(
        text = if (stacked) "HOLD\n$hold" else "H$hold",
        modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
        style = TextStyle(
            color = Color(0xFFFFF0F3),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            letterSpacing = 0.5.sp,
            textAlign = TextAlign.Center,
        ),
    )
}

private val CommandPillShape = RoundedCornerShape(percent = 50)
private val CommandButtonShape = RoundedCornerShape(18.dp)

@Composable
private fun HoldGlassButton(
    label: String,
    actionLabel: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val foreground = if (enabled) Color(0xFFFFF0F3) else Color(0x66FFF0F3)
    val fill = if (enabled) Color(0x33F7CAC9) else Color(0x14F7CAC9)
    val stroke = if (enabled) Color(0x99F7CAC9) else Color(0x44F7CAC9)

    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CommandPillShape)
            .background(fill)
            .border(1.dp, stroke, CommandPillShape)
            .clickable(
                enabled = enabled,
                onClickLabel = actionLabel,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = TextStyle(
                color = foreground,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            ),
        )
    }
}

@Composable
private fun GlassCommandButton(
    label: String,
    actionLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 56.dp, minHeight = 48.dp)
            .clip(CommandButtonShape)
            .background(if (selected) Color(0xCCBB0037) else Color(0xB31A001A))
            .border(
                width = 1.dp,
                color = if (selected) Color(0xCCFFD0DC) else Color(0x99F7CAC9),
                shape = CommandButtonShape,
            )
            .clickable(
                role = Role.Button,
                onClickLabel = actionLabel,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = TextStyle(
                color = Color(0xFFFFF0F3),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.8.sp,
                textAlign = TextAlign.Center,
            ),
        )
    }
}
