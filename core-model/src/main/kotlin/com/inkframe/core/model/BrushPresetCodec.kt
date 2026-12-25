package com.inkframe.core.model

import com.inkframe.core.common.JsonValue
import com.inkframe.core.common.asArr
import com.inkframe.core.common.asBool
import com.inkframe.core.common.asFloat
import com.inkframe.core.common.asString
import com.inkframe.core.common.optional
import com.inkframe.core.common.parseJson

/** Named user brush preset persisted in app preferences or exported as `.inkbrush` JSON. */
data class NamedBrushPreset(
    val id: String,
    val name: String,
    val brush: Brush,
)

/** Pure JSON codec for user-saved Brush Lab presets (`.inkbrush` format). */
object BrushPresetCodec {
    private const val FORMAT_VERSION = 1

    fun encodeList(presets: List<NamedBrushPreset>): String {
        val root = JsonValue.obj(
            "format" to JsonValue.of("inkframe-brush-presets"),
            "version" to JsonValue.of(FORMAT_VERSION),
            "presets" to JsonValue.arr(presets.map(::encodePreset)),
        )
        return root.toJsonString(pretty = true)
    }

    fun decodeList(json: String): List<NamedBrushPreset> {
        val root = runCatching { parseJson(json) }.getOrNull() ?: return emptyList()
        val list = runCatching { root.optional("presets")?.asArr()?.items }.getOrNull() ?: return emptyList()
        return list.mapNotNull(::decodePreset)
    }

    private fun encodePreset(preset: NamedBrushPreset): JsonValue {
        val b = BrushAdjustments.normalized(preset.brush)
        return JsonValue.obj(
            "id" to JsonValue.of(preset.id),
            "name" to JsonValue.of(preset.name),
            "brushId" to JsonValue.of(b.id),
            "brushName" to JsonValue.of(b.name),
            "kind" to JsonValue.of(b.kind.name),
            "sizePx" to JsonValue.of(b.sizePx),
            "minSizePx" to JsonValue.of(b.minSizePx),
            "opacity" to JsonValue.of(b.opacity),
            "flow" to JsonValue.of(b.flow),
            "hardness" to JsonValue.of(b.hardness),
            "spacing" to JsonValue.of(b.spacing),
            "pressureToSize" to JsonValue.of(b.pressureToSize),
            "pressureToOpacity" to JsonValue.of(b.pressureToOpacity),
            "smoothing" to JsonValue.of(b.smoothing),
            "buildUp" to JsonValue.of(b.buildUp),
            "velocityToSize" to JsonValue.of(b.velocityToSize),
            "grainAmount" to JsonValue.of(b.grainAmount),
            "wetEdge" to JsonValue.of(b.wetEdge),
            "fillStroke" to JsonValue.of(b.fillStroke),
        )
    }

    private fun decodePreset(node: JsonValue): NamedBrushPreset? = runCatching {
        val id = node.optional("id")?.asString()?.takeIf { it.isNotBlank() } ?: return null
        val name = node.optional("name")?.asString()?.takeIf { it.isNotBlank() } ?: return null
        val kindName = node.optional("kind")?.asString()
        val kind = BrushKind.entries.firstOrNull { it.name == kindName } ?: BrushKind.INK
        val brush = BrushAdjustments.normalized(
            Brush(
                id = node.optional("brushId")?.asString()?.ifBlank { id } ?: id,
                name = node.optional("brushName")?.asString()?.ifBlank { name } ?: name,
                kind = kind,
                sizePx = node.optional("sizePx")?.asFloat() ?: 14f,
                minSizePx = node.optional("minSizePx")?.asFloat() ?: 2f,
                opacity = node.optional("opacity")?.asFloat() ?: 1f,
                flow = node.optional("flow")?.asFloat() ?: 1f,
                hardness = node.optional("hardness")?.asFloat() ?: 0.85f,
                spacing = node.optional("spacing")?.asFloat() ?: 0.05f,
                pressureToSize = node.optional("pressureToSize")?.asBool() ?: true,
                pressureToOpacity = node.optional("pressureToOpacity")?.asBool() ?: false,
                smoothing = node.optional("smoothing")?.asFloat() ?: 0.35f,
                buildUp = node.optional("buildUp")?.asBool() ?: false,
                velocityToSize = node.optional("velocityToSize")?.asFloat() ?: 0f,
                grainAmount = node.optional("grainAmount")?.asFloat() ?: 0f,
                wetEdge = node.optional("wetEdge")?.asFloat() ?: 0f,
                fillStroke = node.optional("fillStroke")?.asBool() ?: false,
            ),
        )
        NamedBrushPreset(id = id, name = name, brush = brush)
    }.getOrNull()
}
