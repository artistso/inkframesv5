package com.inkframe.feature.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionsSheetPrefsTest {

    @Test
    fun allSevenActionsTabsHaveUniqueAccentColors() {
        val tabs = ActionsTab.entries
        assertEquals(
            listOf("Add", "Canvas", "Share", "Video", "Prefs", "Help", "Plugins"),
            tabs.map { it.label },
        )
        assertEquals(tabs.size, tabs.map { it.accentHex }.distinct().size)
    }

    @Test
    fun interfacePrefsClampScaleAndToggleLassoFill() {
        val prefs = InterfacePrefs()
        assertEquals(1.0f, prefs.uiScaleFactor, 1e-4f)
        assertTrue(prefs.frostedGlassSliders)
        assertTrue(prefs.coloredBrushPreviews)
        assertTrue(prefs.timeLapseRecording)
        assertFalse(prefs.lassoFillEnabled)
        assertEquals(0.8f, prefs.withScale(0.2f).uiScaleFactor, 1e-4f)
        assertEquals(1.35f, prefs.withScale(3.0f).uiScaleFactor, 1e-4f)
    }
}
