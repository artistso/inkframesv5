package com.inkframe.feature.canvas

import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Test

class GhostTrailTest {
    private fun studio(): StudioState {
        val layer = Layer(name = "Ink", cels = mapOf(0 to Cel(surfaceId = 10), 1 to Cel(surfaceId = 20), 2 to Cel(surfaceId = 20), 3 to Cel(surfaceId = 30)))
        val scene = Scene(name = "Shot", frameCount = 4, layers = listOf(layer))
        return StudioState().apply {
            replaceProject(Project(name = "P", canvas = CanvasSpec(512, 512, 8), scenes = listOf(scene)))
            setFrame(3)
        }
    }

    @Test fun trailFadesAndDeduplicatesHeldArtworkWithoutTouchingDocumentOrExport() {
        val s = studio()
        val before = s.project
        val history = s.editHistory
        val export = s.buildExportDrawList(3)
        s.updateGhostTrail { it.copy(enabled = true) }
        val shown = s.drawSpecsSnapshot
        assertEquals(listOf(10L, 20L, 30L), shown.map { it.surfaceId })
        assertTrue(shown[0].opacity < shown[1].opacity)
        assertEquals(export, s.buildExportDrawList(3))
        assertSame(before, s.project)
        assertEquals(history, s.editHistory)
    }

    @Test fun playbackRespectsRangeWrapAndToggle() {
        val s = studio()
        s.setFrame(1)
        s.setInPointToCurrent()
        s.updateGhostTrail { it.copy(enabled = true) }
        s.togglePlay()
        assertTrue(s.isPlaying)
        assertEquals(listOf(30L, 20L), s.drawSpecsSnapshot.map { it.surfaceId })
        s.updateGhostTrail { it.copy(duringPlayback = false) }
        assertEquals(s.buildExportDrawList(1), s.drawSpecsSnapshot)
        s.stop()
        assertTrue(s.drawSpecsSnapshot.size > 1)
    }

    @Test fun renameCanBeUndoneAndSwitchingToBrushDisarmsFill() {
        val s = studio()
        val original = s.project.name
        s.renameProject(" New title ")
        assertEquals("New title", s.project.name)
        assertTrue(s.undoDocumentEdit())
        assertEquals(original, s.project.name)
        s.fillActive = true
        s.chooseBrush(DefaultBrushes.ink)
        assertFalse(s.fillActive)
    }
}
