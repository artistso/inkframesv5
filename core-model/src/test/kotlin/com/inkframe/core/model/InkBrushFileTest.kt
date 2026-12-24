package com.inkframe.core.model

import org.junit.Assert.*
import org.junit.Test

class InkBrushFileTest {
    private val brush = DefaultBrushes.pencil.copy(
        sizePx = 31f, minSizePx = 4f, opacity = .44f, flow = .61f, smoothing = .12f,
        spacing = .2f, hardness = .88f, pressureToOpacity = true, pressureToSize = false, buildUp = true,
    )
    private val saved = NamedBrushPreset("old", "Star {liner}", brush)
    private fun load(text: String) = InkBrushFile.read(text.byteInputStream(), DefaultBrushes.ink)

    @Test fun nativeFileRoundTripsEverySettingAndNeverReusesImportedId() {
        val loaded = load(InkBrushFile.encode(saved))
        assertEquals(brush, loaded.preset.brush)
        assertEquals(saved.name, loaded.preset.name)
        assertNotEquals(saved.id, loaded.preset.id)
        assertFalse(loaded.legacy)
    }

    @Test fun rejectsWrongFormatVersionMissingValuesAndUnsafeInput() {
        val json = InkBrushFile.encode(saved)
        for (text in listOf("{}", json.replace("inkframe-brush-presets", "wrong"),
            json.replace("version", "invalid"), json.replace("smoothing", "absent"),
            json.replace("PENCIL", "UNKNOWN"), json.replace("31.0", "9999.0").replace(": 31,", ": 9999,"),
            BrushPresetCodec.encodeList(listOf(saved, saved)), "[".repeat(5000), " ".repeat(65537))) {
            assertTrue("Accepted malformed file", runCatching { load(text) }.isFailure)
        }
    }

    @Test fun legacyUsesOnlyCompatibleFieldsAndMarksConversion() {
        val result = load("""{"v":1,"kind":"inkframe-brush-profile","name":"Legacy","brushId":"pencil",
            "profile":{"size":20,"minSize":0.2,"op":0.6,"stabilize":0.7,"texture":0.4}}""")
        assertTrue(result.legacy)
        assertEquals(DefaultBrushes.pencil.copy(sizePx=20f,minSizePx=4f,opacity=.6f,smoothing=.7f), result.preset.brush)
    }
}
