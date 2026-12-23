package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrushDynamicsTest {

    @Test
    fun diameterForDynamicsMatchesPressureWhenVelocityDisabled() {
        val brush = Brush("flat", "Flat", velocityToSize = 0f, sizePx = 20f, minSizePx = 4f)
        assertEquals(brush.diameterForPressure(0.75f), brush.diameterForDynamics(0.75f, 0f), 1e-4f)
        assertEquals(brush.diameterForPressure(0.75f), brush.diameterForDynamics(0.75f, 3.0f), 1e-4f)
    }

    @Test
    fun negativeVelocityTapersFastStrokesAndPositiveBroadens() {
        val taper = Brush("taper", "Taper", velocityToSize = -0.6f, sizePx = 20f, minSizePx = 2f)
        val slowTaper = taper.diameterForDynamics(1f, 0.1f)
        val fastTaper = taper.diameterForDynamics(1f, 2.5f)
        assertTrue("Fast stroke should taper thinner: $fastTaper < $slowTaper", fastTaper < slowTaper)

        val broaden = Brush("broad", "Broad", velocityToSize = 0.6f, sizePx = 20f, minSizePx = 2f)
        val slowBroad = broaden.diameterForDynamics(1f, 0.1f)
        val fastBroad = broaden.diameterForDynamics(1f, 2.5f)
        assertTrue("Fast stroke should broaden: $fastBroad > $slowBroad", fastBroad > slowBroad)
    }

    @Test
    fun normalizedAndMutatorsClampNewDynamicsFields() {
        val raw = Brush("raw", "Raw", velocityToSize = -3.0f, grainAmount = 2.5f, wetEdge = -0.4f)
        val norm = BrushAdjustments.normalized(raw)
        assertEquals(-1f, norm.velocityToSize, 1e-5f)
        assertEquals(1f, norm.grainAmount, 1e-5f)
        assertEquals(0f, norm.wetEdge, 1e-5f)

        val edited = BrushAdjustments.withWetEdge(
            BrushAdjustments.withGrainAmount(
                BrushAdjustments.withVelocityToSize(norm, 5f),
                -1f,
            ),
            4f,
        )
        assertEquals(1f, edited.velocityToSize, 1e-5f)
        assertEquals(0f, edited.grainAmount, 1e-5f)
        assertEquals(1f, edited.wetEdge, 1e-5f)
    }

    @Test
    fun brushPresetCodecRoundTripsDynamicsAndDefaultsLegacyPresets() {
        val custom = Brush(
            id = "wc",
            name = "Watercolor",
            kind = BrushKind.MARKER,
            sizePx = 42f,
            velocityToSize = -0.35f,
            grainAmount = 0.55f,
            wetEdge = 0.72f,
        )
        val encoded = BrushPresetCodec.encodeList(listOf(NamedBrushPreset("p1", "WC Wash", custom)))
        val decoded = BrushPresetCodec.decodeList(encoded)
        assertEquals(1, decoded.size)
        assertEquals(-0.35f, decoded[0].brush.velocityToSize, 1e-4f)
        assertEquals(0.55f, decoded[0].brush.grainAmount, 1e-4f)
        assertEquals(0.72f, decoded[0].brush.wetEdge, 1e-4f)

        // Legacy JSON missing the new fields must still decode cleanly with 0f defaults.
        val legacyJson = """
            {
              "format": "inkframe-brush-presets",
              "version": 1,
              "presets": [
                {
                  "id": "legacy1",
                  "name": "Old Ink",
                  "brushId": "ink",
                  "brushName": "Ink Pen",
                  "kind": "INK",
                  "sizePx": 16.0,
                  "minSizePx": 2.0,
                  "opacity": 1.0,
                  "flow": 1.0,
                  "hardness": 0.9,
                  "spacing": 0.05,
                  "pressureToSize": true,
                  "pressureToOpacity": false,
                  "smoothing": 0.35,
                  "buildUp": false
                }
              ]
            }
        """.trimIndent()
        val legacyDecoded = BrushPresetCodec.decodeList(legacyJson)
        assertEquals(1, legacyDecoded.size)
        assertEquals(0f, legacyDecoded[0].brush.velocityToSize, 1e-5f)
        assertEquals(0f, legacyDecoded[0].brush.grainAmount, 1e-5f)
        assertEquals(0f, legacyDecoded[0].brush.wetEdge, 1e-5f)
    }
}
