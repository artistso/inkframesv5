package com.inkframe.feature.canvas

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkframe.core.model.BrushAdjustments
import com.inkframe.core.model.BrushLabPresets
import com.inkframe.core.model.BrushPresetCodec
import com.inkframe.core.model.NamedBrushPreset
import java.util.UUID

/**
 * Coordinates Brush Lab session persistence and blank-document creation around
 * [ClosedBetaGlassHorizonScreen] without pinning any side rails or chrome overlays.
 */
@Composable
fun HoldAwareGlassHorizonScreen(state: StudioState = viewModel()) {
    val context = LocalContext.current
    val presetPrefs = remember(context) {
        context.getSharedPreferences("glass-horizon-brush-presets", android.content.Context.MODE_PRIVATE)
    }
    var savedPresets by remember(presetPrefs) {
        mutableStateOf(
            BrushPresetCodec.decodeList(
                presetPrefs.getString("presets_json", "").orEmpty(),
            ),
        )
    }
    fun persistPresets(next: List<NamedBrushPreset>) {
        savedPresets = next
        presetPrefs.edit()
            .putString("presets_json", BrushPresetCodec.encodeList(next))
            .apply()
    }
    val brushSession = remember(state) { BrushLabSessionRegistry.forState(state) }
    var showBrushLab by rememberSaveable { mutableStateOf(false) }
    var showProjectCreator by rememberSaveable { mutableStateOf(false) }
    var blankCanvasGeneration by rememberSaveable { mutableLongStateOf(0L) }
    var canvasSignature by rememberSaveable {
        mutableStateOf(ProjectCanvasRecreation.signature(state.project))
    }
    val observedBrush = state.brush
    val observedProject = state.project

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

    LaunchedEffect(observedProject.id) {
        val decision = ProjectCanvasRecreation.observe(canvasSignature, observedProject)
        canvasSignature = decision.nextSignature
        if (decision.recreate) blankCanvasGeneration += 1L
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        key(blankCanvasGeneration) {
            ClosedBetaGlassHorizonScreen(state = state)
        }
    }

    if (showBrushLab) {
        GlassBrushLabDialog(
            brush = state.brush,
            savedPresets = savedPresets,
            onChange = { transform ->
                state.updateBrush { current -> brushSession.record(transform(current)) }
            },
            onPreset = { preset ->
                state.updateBrush { current ->
                    brushSession.record(BrushLabPresets.apply(current, preset))
                }
            },
            onSavePreset = {
                val normalized = BrushAdjustments.normalized(state.brush)
                val label = "${normalized.name} #${savedPresets.size + 1}"
                val entry = NamedBrushPreset(
                    id = UUID.randomUUID().toString(),
                    name = label,
                    brush = normalized,
                )
                persistPresets(listOf(entry) + savedPresets)
            },
            onApplyNamedPreset = { preset ->
                state.updateBrush { brushSession.record(preset.brush) }
            },
            onDeletePreset = { preset ->
                persistPresets(savedPresets.filterNot { it.id == preset.id })
            },
            onReset = {
                state.updateBrush { current -> brushSession.reset(current) }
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
            },
            onDismiss = { showProjectCreator = false },
        )
    }
}
