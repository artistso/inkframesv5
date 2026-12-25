package com.inkframe.feature.canvas

import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Test

class LassoTargetTest {
    private fun studio(): StudioState {
        val layer = Layer(name = "Ink", cels = mapOf(18 to Cel(surfaceId = 42)))
        val scene = Scene(name = "Shot", frameCount = 121, layers = listOf(layer, Layer(name = "Other")),
            holds = List(121) { if (it == 18) 2 else 1 })
        return StudioState().apply {
            replaceProject(Project(name = "Test", canvas = CanvasSpec(512, 512, 8), scenes = listOf(scene)))
            setFrame(18)
        }
    }

    @Test fun frameLayerAndReplacementWithReusedIdsInvalidateTarget() {
        val state = studio()
        val target = checkNotNull(LassoTarget.capture(state))
        assertTrue(target.current(state))
        assertEquals(42L, target.surface)
        state.setFrame(19)
        assertFalse(target.current(state))
        assertNull(LassoTarget.capture(state))
        assertFalse(state.hasCelAtCurrentFrame)
        state.setFrame(18)
        state.selectLayer(state.scene.layers.last().id)
        assertFalse(target.current(state))
        state.replaceProject(target.project.copy(name = "Other file"))
        state.setFrame(18)
        assertFalse(target.current(state))
    }

    @Test fun lockAndHideBlockSelectionWithoutChangingUndoOrHold() {
        val state = studio()
        val target = checkNotNull(LassoTarget.capture(state))
        state.toggleLayerLocked(state.activeLayerId)
        assertFalse(target.current(state))
        assertNull(LassoTarget.capture(state))
        state.toggleLayerLocked(state.activeLayerId)
        state.toggleLayerVisible(state.activeLayerId)
        val history = state.editHistory
        val doc = state.project
        assertNull(LassoTarget.capture(state))
        assertSame(doc, state.project)
        assertEquals(history, state.editHistory)
        assertEquals(2, state.currentHold)
    }
}
