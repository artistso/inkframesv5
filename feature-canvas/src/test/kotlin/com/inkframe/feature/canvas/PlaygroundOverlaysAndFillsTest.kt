package com.inkframe.feature.canvas

import com.inkframe.core.model.BrushPresetCodec
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.NamedBrushPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaygroundOverlaysAndFillsTest {

    @Test
    fun commandPaletteFuzzyScorerRanksExactPrefixAboveSubstringAndSubsequence() {
        val prefix = CommandPaletteFuzzyScorer.fuzzyScore("lasso", "Lasso Fill")
        val substr = CommandPaletteFuzzyScorer.fuzzyScore("fill", "Lasso Fill")
        val subseq = CommandPaletteFuzzyScorer.fuzzyScore("lsfl", "Lasso Fill")
        val miss = CommandPaletteFuzzyScorer.fuzzyScore("xyz", "Lasso Fill")

        assertTrue(prefix > substr)
        assertTrue(substr > subseq)
        assertTrue(subseq > 0)
        assertEquals(0, miss)

        val items = listOf(
            CommandPaletteItem("1", "Mirror View", "View", execute = {}),
            CommandPaletteItem("2", "Lasso Fill", "Tools", keywords = "polygon", execute = {}),
        )
        val filtered = CommandPaletteFuzzyScorer.filter(items, "poly")
        assertEquals(listOf("2"), filtered.map { it.id })
    }

    @Test
    fun studioThemesIncludeAllPlaygroundPalettesWithFourSwatchBars() {
        val names = BetaTheme.entries.map { it.name }.toSet()
        assertTrue(names.contains("OBSIDIAN_CINEMA"))
        assertTrue(names.contains("WARM_GRAPHITE"))
        assertTrue(names.contains("MIDNIGHT_SLATE"))
        assertTrue(names.contains("NEUTRAL_PRINT_GREY"))
        assertTrue(names.contains("HIGH_CONTRAST_INK"))
        BetaTheme.entries.forEach { theme ->
            assertEquals(4, theme.swatchBar.size)
            val pal = betaPalette(theme)
            assertTrue(pal.accent.alpha > 0f)
        }
    }

    @Test
    fun lassoFillStrokeActivatesFromLassoBrushOrInterfaceToggleAndRoundTripsInCodec() {
        val state = StudioState()
        assertFalse(state.prepareStroke().lassoFillStroke)

        state.brush = DefaultBrushes.lassoFill
        assertTrue(state.prepareStroke().lassoFillStroke)

        state.brush = DefaultBrushes.ink
        state.toggleLassoFill()
        assertTrue(state.prepareStroke().lassoFillStroke)

        val encoded = BrushPresetCodec.encodeList(
            listOf(NamedBrushPreset(id = "p1", name = "Lasso Preset", brush = DefaultBrushes.lassoFill)),
        )
        val decoded = BrushPresetCodec.decodeList(encoded)
        assertEquals(1, decoded.size)
        assertTrue(decoded.first().brush.fillStroke)
    }

    @Test
    fun fillActiveLayerGridPlacesCelOnBlankFrameAndSupportsUndo() {
        val state = StudioState()
        state.insertFrame()
        assertFalse(state.hasCelAtCurrentFrame)

        assertTrue(state.fillActiveLayerGrid())
        assertTrue(state.hasCelAtCurrentFrame)

        assertTrue(state.undoStructuralFallback())
        assertFalse(state.hasCelAtCurrentFrame)
    }
}
