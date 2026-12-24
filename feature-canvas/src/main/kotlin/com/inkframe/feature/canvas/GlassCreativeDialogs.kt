package com.inkframe.feature.canvas

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkframe.core.model.GhostTrail
import com.inkframe.core.model.OnionSkinSettings
import com.inkframe.core.model.RgbaColor
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private fun SharedPreferences.swatches(key: String) =
    getString(key, "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }.distinct().take(12)

private data class ViewChoices(
    val color: Int, val recent: List<Int>, val checker: Boolean,
    val trail: GhostTrail, val skin: OnionSkinSettings,
)

/** Device choices belong to the editor, never to project history or archive metadata. */
@Composable
internal fun RememberCreativeChoices(state: StudioState, prefs: SharedPreferences) {
    LaunchedEffect(state, prefs) {
        fun fraction(key: String, default: Float, minimum: Float = 0f) =
            prefs.getFloat(key, default).takeIf { it in minimum..1f } ?: default
        if (prefs.contains("ink")) {
            state.restoreColors(RgbaColor.fromArgb(prefs.getInt("ink", state.color.toArgb())),
                prefs.swatches("recent").map { RgbaColor.fromArgb(it) })
        }
        state.showChecker = prefs.getBoolean("checker", state.showChecker)
        state.updateGhostTrail {
            it.copy(enabled = prefs.getBoolean("trail", it.enabled),
                depth = prefs.getInt("trail_count", it.depth).coerceIn(1, 8),
                strength = fraction("trail_fade", it.strength, .05f),
                duringPlayback = prefs.getBoolean("trail_play", it.duringPlayback))
        }
        state.updateOnionSkin {
            it.copy(enabled = prefs.getBoolean("onion", it.enabled),
                allVisibleLayers = prefs.getBoolean("onion_layers", it.allVisibleLayers),
                framesBefore = prefs.getInt("past", it.framesBefore).coerceIn(0, OnionSkinSettings.MAX_RANGE),
                framesAfter = prefs.getInt("future", it.framesAfter).coerceIn(0, OnionSkinSettings.MAX_RANGE),
                nearOpacity = fraction("near", it.nearOpacity),
                farOpacity = fraction("far", it.farOpacity),
                tintStrength = fraction("tint", it.tintStrength))
        }
        snapshotFlow {
            ViewChoices(state.color.toArgb(), state.recentColors.colors.map { it.toArgb() },
                state.showChecker, state.ghostTrail, state.onionSkin)
        }.collect { (ink, recent, checker, trail, skin) ->
            prefs.edit().putInt("ink", ink).putString("recent", recent.joinToString(","))
                .putBoolean("checker", checker).putBoolean("trail", trail.enabled)
                .putInt("trail_count", trail.depth).putFloat("trail_fade", trail.strength)
                .putBoolean("trail_play", trail.duringPlayback)
                .putBoolean("onion", skin.enabled).putBoolean("onion_layers", skin.allVisibleLayers)
                .putInt("past", skin.framesBefore).putInt("future", skin.framesAfter)
                .putFloat("near", skin.nearOpacity).putFloat("far", skin.farOpacity)
                .putFloat("tint", skin.tintStrength).apply()
        }
    }
}

@Composable
private fun CreativeField(label: String, text: String, palette: BetaPalette, onEdit: (String) -> Unit) {
    OutlinedTextField(value = text, onValueChange = onEdit, singleLine = true, modifier = Modifier.fillMaxWidth(),
        label = { Text(label, color = Color.White) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedBorderColor = palette.accent, unfocusedBorderColor = palette.stroke,
            cursorColor = Color.White,
        ))
}

@Composable
internal fun RenameProject(state: StudioState, palette: BetaPalette, dismiss: () -> Unit) {
    var name by rememberSaveable(state.project.id) { mutableStateOf(state.project.name) }
    GlassModalShell("Rename project", "DOCUMENT TITLE", palette, dismiss) {
        CreativeField("Name", name, palette) { name = it.filterNot(Char::isISOControl).take(80) }
        ModalPill("RENAME", palette, true, enabled = name.isNotBlank()) {
            state.renameProject(name)
            dismiss()
        }
    }
}

internal fun rgbHex(argb: Int): String = (argb and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
internal fun parseRgb(input: String): Int? = input.trim().removePrefix("#")
    .takeIf { it.length == 6 && it.all { c -> c in "0123456789abcdefABCDEF" } }
    ?.toIntOrNull(16)?.or(0xFF000000.toInt())

@Composable
private fun SwatchRow(title: String, colors: List<Int>, choose: (Int) -> Unit) {
    if (colors.isEmpty()) return
    Text(title, color = Color.White, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.forEach { argb ->
            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(argb))
                .border(1.dp, Color.White, CircleShape)
                .clickable(onClickLabel = "Mix #${rgbHex(argb)}") { choose(argb) })
        }
    }
}

@Composable
internal fun ColorMixer(state: StudioState, palette: BetaPalette, prefs: SharedPreferences) {
    val dismiss = { state.showColorPicker = false }
    var value by rememberSaveable { mutableStateOf(state.color.toArgb() or 0xFF000000.toInt()) }
    var text by rememberSaveable { mutableStateOf(rgbHex(value)) }
    var favorites by remember { mutableStateOf(prefs.swatches("saved_colors")) }
    fun select(argb: Int) {
        value = argb or 0xFF000000.toInt()
        text = rgbHex(value)
    }
    GlassModalShell("Color mixer", "RGB · SIX DIGITS", palette, dismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).background(Color(value), CircleShape).border(1.dp, Color.White, CircleShape))
            Spacer(Modifier.width(12.dp))
            CreativeField("Hex", text, palette) { next ->
                text = next.trim().removePrefix("#").take(6)
                parseRgb(text)?.let { value = it }
            }
        }
        val valid = parseRgb(text) != null
        if (!valid) Text("Enter six digits from 0–9 and A–F.", color = Color.White)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill("USE COLOR", palette, true, valid) {
                state.eyedropperActive = false
                state.commitColor(RgbaColor.fromArgb(value))
                dismiss()
            }
            val pinned = value in favorites
            ModalPill(if (pinned) "UNPIN" else "PIN", palette, pinned, valid && (pinned || favorites.size < 12)) {
                favorites = if (pinned) favorites - value else listOf(value) + favorites
                prefs.edit().putString("saved_colors", favorites.joinToString(",")).apply()
            }
            ModalPill("RESET", palette, false) { select(state.color.toArgb()) }
        }
        listOf("Red", "Green", "Blue").forEachIndexed { index, label ->
            val shift = 16 - 8 * index
            val channel = (value shr shift) and 255
            AnimationSlider("$label · $channel", channel.toFloat(), 0f..255f, palette) {
                select((value and (255 shl shift).inv()) or (it.roundToInt() shl shift))
            }
        }
        SwatchRow("Pinned · ${favorites.size}/12", favorites, ::select)
        SwatchRow("Recent", state.recentColors.colors.map { it.toArgb() }, ::select)
    }
}

@Composable
internal fun StudioFeedback(state: StudioState, palette: BetaPalette, modifier: Modifier) {
    val message = state.statusMessage ?: return
    val busy = state.isBusy
    LaunchedEffect(message, busy) {
        if (!busy) {
            delay(3200)
            if (state.statusMessage == message && !state.isBusy) state.statusMessage = null
        }
    }
    Text(message, color = Color.White, fontSize = 12.sp, maxLines = 2, modifier = modifier
        .widthIn(max = 380.dp).background(Color(0xEF160E20), RoundedCornerShape(16.dp))
        .border(1.dp, palette.stroke, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 7.dp))
}
