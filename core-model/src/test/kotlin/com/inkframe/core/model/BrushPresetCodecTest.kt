package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class BrushPresetCodecTest {

    @Test
    fun roundTripsNamedBrushPresets() {
        val custom = DefaultBrushes.ink.copy(
            sizePx = 28f,
            minSizePx = 4f,
            opacity = 0.85f,
            hardness = 0.6f,
            smoothing = 0.5f,
            buildUp = true,
        )
        val presets = listOf(
            NamedBrushPreset(id = "p1", name = "Warm Inker", brush = custom),
        )

        val encoded = BrushPresetCodec.encodeList(presets)
        val decoded = BrushPresetCodec.decodeList(encoded)

        assertEquals(1, decoded.size)
        assertEquals("p1", decoded[0].id)
        assertEquals("Warm Inker", decoded[0].name)
        assertEquals(28f, decoded[0].brush.sizePx, 0.01f)
        assertEquals(4f, decoded[0].brush.minSizePx, 0.01f)
        assertEquals(0.85f, decoded[0].brush.opacity, 0.01f)
        assertEquals(true, decoded[0].brush.buildUp)
    }

    @Test
    fun invalidJsonReturnsEmptyListSafely() {
        assertEquals(emptyList<NamedBrushPreset>(), BrushPresetCodec.decodeList("{not json"))
    }
}
