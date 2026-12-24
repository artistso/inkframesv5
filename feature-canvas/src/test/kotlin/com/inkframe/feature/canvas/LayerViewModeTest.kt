package com.inkframe.feature.canvas

import com.inkframe.core.model.Cel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerViewModeTest {

    @Test
    fun soloAndTraceAffectScreenDrawListOnlyNeverExports() {
        val state = StudioState()
        val firstId = state.activeLayerId
        state.addLayer()
        val secondId = state.activeLayerId

        // Give both layers a cel on frame 0 so both appear in draw lists.
        state.updateLayer(firstId) { it.copy(cels = mapOf(0 to Cel(surfaceId = 101L))) }
        state.updateLayer(secondId) { it.copy(cels = mapOf(0 to Cel(surfaceId = 102L))) }

        // Normal mode: both layers at full opacity in both screen and export lists.
        assertEquals(LayerViewMode.NORMAL, state.layerViewMode)
        assertEquals(2, state.buildDrawList().size)
        assertEquals(2, state.buildExportDrawList(0).size)

        // Solo mode: screen shows only active layer; export still contains both!
        state.toggleSoloLayerView()
        assertEquals(LayerViewMode.SOLO, state.layerViewMode)
        val soloScreen = state.buildDrawList()
        assertEquals(1, soloScreen.size)
        assertEquals(102L, soloScreen[0].surfaceId)
        val soloExport = state.buildExportDrawList(0)
        assertEquals(2, soloExport.size)
        assertTrue(soloExport.all { it.opacity == 1f })

        // Trace mode: screen dims non-active layer; export still full opacity!
        state.toggleTraceLayerView()
        assertEquals(LayerViewMode.TRACE, state.layerViewMode)
        val traceScreen = state.buildDrawList()
        assertEquals(2, traceScreen.size)
        assertEquals(StudioState.TRACE_DIM_FACTOR, traceScreen.first { it.surfaceId == 101L }.opacity, 1e-4f)
        assertEquals(1f, traceScreen.first { it.surfaceId == 102L }.opacity, 1e-4f)
        val traceExport = state.buildExportDrawList(0)
        assertEquals(2, traceExport.size)
        assertTrue(traceExport.all { it.opacity == 1f })

        // Toggling Trace again returns to Normal.
        state.toggleTraceLayerView()
        assertEquals(LayerViewMode.NORMAL, state.layerViewMode)
    }
}
