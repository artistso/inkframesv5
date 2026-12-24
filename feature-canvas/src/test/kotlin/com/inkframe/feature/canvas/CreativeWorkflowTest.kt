package com.inkframe.feature.canvas

import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Test

class CreativeWorkflowTest {
    private fun studio() = StudioState().apply {
        val scene = Scene(name = "Shot", frameCount = 121, layers = listOf(Layer(name = "Ink")))
        replaceProject(Project(name = "Film", canvas = CanvasSpec(512, 512, 8), scenes = listOf(scene)))
        setFrame(18)
        setCurrentHold(2)
    }

    @Test fun frameRadialsReachTimingPreviewHoldsAndPlaybackRange() {
        val state = studio()
        var route = emptyList<String>()
        var opened = false
        fun tap(id: String) {
            val root = timingBranch(state) { opened = true }
            val actions = radialPage(listOf(root), route) { route = it }
            checkNotNull(actions.single { it.id == id }.onClick).invoke()
        }
        tap("timing")
        tap("fps")
        tap("fps_24")
        assertEquals(24, state.project.canvas.fps)
        tap("_back")
        tap("hold")
        tap("hold_4")
        assertEquals(4, state.currentHold)
        assertTrue(state.undoDocumentEdit())
        assertEquals(2, state.currentHold)
        tap("_back")
        tap("range")
        tap("range_in")
        assertEquals(18, state.scene.playbackRange.first)
        tap("_back")
        tap("preview")
        assertTrue(opened)
        tap("trail")
        assertTrue(state.ghostTrail.enabled)
        tap("_back")
        assertTrue(route.isEmpty())
    }

    @Test fun pinnedControlsKeepLeafIdentityAcrossSubmenusAndReachBrushLab() {
        val state = studio()
        fun leaves() = listOf(brushBranch(state)).radialLeaves()
        val keys = leaves().mapIndexed { i, it -> it.stableKey(BetaNode.TOOLS, i) }
        assertEquals(keys.size, keys.toSet().size)
        assertFalse(leaves().any { it.navigation })
        fun tap(id: String) = checkNotNull(leaves().single { it.id == id }.onClick).invoke()
        tap("flow_25")
        tap("feel_SMOOTH")
        tap("pressure_alpha")
        tap("lab")
        assertTrue(state.showBrushSettings)
        assertTrue(state.brush.pressureToOpacity)
        assertEquals(.25f, state.brush.flow, 0f)
        assertEquals(BrushLabPresets.tuning(BrushLabPreset.SMOOTH).smoothing, state.brush.smoothing, 0f)
        assertEquals(keys, leaves().mapIndexed { i, it -> it.stableKey(BetaNode.TOOLS, i) })
    }

    @Test fun allCommandNodesHaveDistinctPersistenceKeysAndReachableFanSlots() {
        val names = BetaNode.entries.map { "node_${it.name}" }.toSet()
        assertEquals(11, names.size)
        for ((w, h) in listOf(360f to 760f, 800f to 360f, 1280f to 800f)) {
            for ((right, count) in listOf(true to 6, false to 5)) for (i in 0 until count) {
                val home = WorkspaceLayout.home(w, h, right, i, count)
                val fan = WorkspaceLayout.fan(w, h, home, 8)
                assertEquals(8, fan.distinct().size)
                assertTrue(fan.all { it.x in 0f..w && it.y in 0f..h })
            }
            val x = WorkspaceLayout.Travel(10f, w - 66f)
            assertEquals(.72f, x.fraction(x.restore(.72f)), .0001f)
        }
    }

    @Test fun chosenColorRoundTripsAndPreviousColorIsReusable() {
        val state = studio()
        val original = state.color
        val newColor = checkNotNull(parseRgb("#0198aB"))
        assertEquals("0198AB", rgbHex(newColor))
        assertNull(parseRgb("zzab00"))
        assertNull(parseRgb("123"))
        state.commitColor(RgbaColor.fromArgb(newColor))
        assertEquals(original, state.recentColors.colors.first())
        assertEquals(newColor, state.color.toArgb())
    }

    @Test fun importedLayerIsIndependentUndoableAndFrameBound() {
        val state = studio()
        val original = state.project
        val target = state.reserveImageLayer()
        assertSame(original, state.project)
        state.placeImageLayer(target)
        assertEquals(target, state.activeLayer)
        assertEquals(setOf(18), target.cels.keys)
        assertEquals(original.activeScene!!.layers, state.scene.layers.dropLast(1))
        assertEquals(2, state.currentHold)
        assertTrue(state.undoDocumentEdit())
        assertEquals(original.activeScene, state.scene)
        assertTrue(state.redoDocumentEdit())
        assertEquals(target, state.activeLayer)
        val late = state.reserveImageLayer()
        state.setFrame(19)
        val before = state.project
        assertTrue(runCatching { state.placeImageLayer(late) }.isFailure)
        assertSame(before, state.project)
    }

    @Test fun imageImportContainsLargeSourcesAndCentersSmallOnesWithoutUpscaling() {
        assertEquals(ImageFit(0, 128, 512, 256, 4), fitImage(2048, 1024, 512, 512, false))
        assertEquals(ImageFit(128, 0, 256, 512, 4), fitImage(2048, 1024, 512, 512, true))
        assertEquals(ImageFit(216, 206, 80, 100, 1), fitImage(80, 100, 512, 512, false))
        assertTrue(runCatching { fitImage(-1, 0, 512, 512, false) }.isFailure)
    }

    @Test fun cutRequiresConfirmationAndFlipCannotMutateAHeldOrLockedDrawing() {
        val state = studio()
        val id = state.ensureActiveCel()
        assertNotNull(id)
        assertEquals(id, state.editableDrawing())
        state.setFrame(19)
        assertNull(state.editableDrawing())
        assertFalse(state.executeArtworkEdit(ArtworkEdit.CUT_CEL, confirmed = true))
        state.setFrame(18)
        state.toggleLayerLocked(state.activeLayerId)
        assertNull(state.editableDrawing())
        assertFalse(state.executeArtworkEdit(ArtworkEdit.CUT_CEL, confirmed = true))
        state.toggleLayerLocked(state.activeLayerId)
        assertFalse(state.executeArtworkEdit(ArtworkEdit.CUT_CEL))
        assertTrue(state.executeArtworkEdit(ArtworkEdit.CUT_CEL, confirmed = true))
        assertTrue(state.canPaste)
        assertNull(state.editableDrawing())
        assertTrue(state.undoDocumentEdit())
        assertEquals(id, state.editableDrawing())
    }

    @Test fun stillIsExactlyOneDrawingEvenOutsidePlaybackRange() {
        val state = studio()
        state.setFrame(25)
        state.setInPointToCurrent()
        state.setFrame(18)
        assertFalse(state.currentFrame in state.scene.playbackRange)
        val plan = ExportPlanner.still(state.scene, state.project.canvas, state.currentFrame)
        assertEquals(listOf(18), plan.expandedPngFrameIndices())
        assertEquals(512, plan.widthPx)
        assertEquals(512, plan.heightPx)
        assertEquals("image/png", ExportManager.ExportFormat.PNG_STILL.kind.mimeType)
        assertEquals("Film-19.png", MediaTypes.suggestedFileName("Film-19", ExportManager.ExportFormat.PNG_STILL.kind))
    }
}
