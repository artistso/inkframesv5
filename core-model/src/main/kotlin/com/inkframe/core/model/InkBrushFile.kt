package com.inkframe.core.model

import com.inkframe.core.common.JsonValue
import com.inkframe.core.common.asArr
import com.inkframe.core.common.asBool
import com.inkframe.core.common.asDouble
import com.inkframe.core.common.asFloat
import com.inkframe.core.common.asObj
import com.inkframe.core.common.asString
import com.inkframe.core.common.get
import com.inkframe.core.common.optional
import com.inkframe.core.common.parseJson
import java.io.InputStream
import java.util.UUID

/** External files are untrusted. Keep the existing, tolerant preferences decoder separate. */
object InkBrushFile {
    const val MAX_BYTES = 65536
    data class Import(val preset: NamedBrushPreset, val legacy: Boolean)

    fun encode(preset: NamedBrushPreset): String = BrushPresetCodec.encodeList(listOf(preset))

    fun read(input: InputStream, current: Brush): Import {
        val bytes = ByteArray(MAX_BYTES + 1)
        var used = 0
        while (used < bytes.size) {
            val n = input.read(bytes, used, bytes.size - used)
            if (n < 0) break
            require(n > 0)
            used += n
        }
        require(used in 1..MAX_BYTES) { "Choose a brush file up to 64 KiB." }
        val text = bytes.decodeToString(0, used, throwOnInvalidSequence = true).removePrefix("\uFEFF")
        // Bound recursion before the shared JSON parser sees nested containers.
        var depth = 0
        var quoted = false
        var escape = false
        for (ch in text) {
            when {
                escape -> escape = false
                quoted && ch == '\\' -> escape = true
                ch == '"' -> quoted = !quoted
                !quoted && (ch == '{' || ch == '[') -> require(++depth <= 8)
                !quoted && (ch == '}' || ch == ']') -> require(--depth >= 0)
            }
        }
        val root = parseJson(text)
        val legacy = root.optional("kind")?.asString() == "inkframe-brush-profile"
        val item = if (legacy) {
            require(root["v"].asDouble() == 1.0)
            root
        } else {
            require(root["format"].asString() == "inkframe-brush-presets" && root["version"].asDouble() == 1.0)
            root["presets"].asArr().items.single()
        }
        val name = item["name"].asString().trim()
        require(name.length in 1..80 && name.none(Char::isISOControl))
        val b = if (legacy) legacyBrush(item, current) else {
            val id = item["brushId"].asString()
            val label = item["brushName"].asString()
            require(id.isNotBlank() && label.isNotBlank() && id.length <= 80 && label.length <= 80)
            require((id + label).none(Char::isISOControl))
            Brush(
                id = id, name = label, kind = BrushKind.valueOf(item["kind"].asString()),
                sizePx = item["sizePx"].asFloat(), minSizePx = item["minSizePx"].asFloat(),
                opacity = item["opacity"].asFloat(), flow = item["flow"].asFloat(),
                hardness = item["hardness"].asFloat(), spacing = item["spacing"].asFloat(),
                pressureToSize = item["pressureToSize"].asBool(),
                pressureToOpacity = item["pressureToOpacity"].asBool(),
                smoothing = item["smoothing"].asFloat(), buildUp = item["buildUp"].asBool(),
            )
        }
        require(BrushAdjustments.normalized(b) == b) { "Brush values are outside the supported range." }
        // Never trust a file ID to replace a local preset.
        return Import(NamedBrushPreset(UUID.randomUUID().toString(), name, b), legacy)
    }

    private fun legacyBrush(item: JsonValue, current: Brush): Brush {
        val profile = item["profile"].asObj()
        require(profile.entries.keys.any { it in setOf("size", "op", "minSize", "stabilize") })
        val base = DefaultBrushes.all.find { it.id == item.optional("brushId")?.asString() } ?: current
        fun number(key: String, range: ClosedFloatingPointRange<Float>) =
            profile.optional(key)?.asFloat()?.also { require(it in range) }
        val size = number("size", BrushAdjustments.SIZE_RANGE) ?: base.sizePx
        return base.copy(
            sizePx = size,
            opacity = number("op", 0f..1f) ?: base.opacity,
            minSizePx = number("minSize", 0f..1f)?.let { (size * it).coerceAtLeast(1f) }
                ?: minOf(size, base.minSizePx),
            smoothing = number("stabilize", 0f..1f)?.coerceAtMost(.95f) ?: base.smoothing,
        )
    }
}
