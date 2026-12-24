package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.inkframe.core.model.OnionSkinSettings
import com.inkframe.core.model.RgbaColor
import kotlin.math.roundToInt

private val OnionSheetShape = RoundedCornerShape(26.dp)
private val OnionControlShape = RoundedCornerShape(16.dp)

private data class OnionTintPreset(
    val id: String,
    val label: String,
    val before: RgbaColor,
    val after: RgbaColor,
)

private val OnionTintPresets = listOf(
    OnionTintPreset(
        id = "classic",
        label = "CLASSIC",
        before = RgbaColor(0.95f, 0.25f, 0.25f),
        after = RgbaColor(0.25f, 0.55f, 0.95f),
    ),
    OnionTintPreset(
        id = "studio",
        label = "STUDIO",
        before = RgbaColor(0.20f, 0.85f, 0.45f),
        after = RgbaColor(0.92f, 0.28f, 0.72f),
    ),
    OnionTintPreset(
        id = "warm",
        label = "WARM",
        before = RgbaColor(0.96f, 0.65f, 0.16f),
        after = RgbaColor(0.18f, 0.82f, 0.92f),
    ),
    OnionTintPreset(
        id = "neutral",
        label = "NEUTRAL",
        before = RgbaColor(0.55f, 0.55f, 0.60f),
        after = RgbaColor(0.75f, 0.75f, 0.80f),
    ),
)

/**
 * Translucent frosted-glass Onion Skin Studio matching the Glass Horizon design language.
 * Configures before/after ghost frame counts, near/far opacity falloff, tint strength,
 * and past/future tint presets.
 */
@Composable
internal fun GlassOnionSkinDialog(
    palette: BetaPalette,
    settings: OnionSkinSettings,
    onChange: (OnionSkinSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x88080008))
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .widthIn(min = 340.dp, max = 660.dp)
                    .clip(OnionSheetShape)
                    .background(
                        UiBrush.verticalGradient(
                            listOf(Color(0xF02A001A), Color(0xF0140712)),
                        ),
                    )
                    .border(1.dp, palette.stroke, OnionSheetShape)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "ONION SKIN STUDIO",
                            color = palette.blush,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            letterSpacing = 1.2.sp,
                        )
                        Text(
                            text = "Ghost frame range, opacity falloff, and tint presets",
                            color = palette.rose.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                        )
                    }
                    OnionActionButton(label = "CLOSE", onClick = onDismiss, palette = palette)
                }

                // Enable / Disable switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OnionControlShape)
                        .background(Color(0x10FFF0F3))
                        .semantics(mergeDescendants = true) { contentDescription = "Onion skin enabled" }
                        .toggleable(
                            value = settings.enabled,
                            role = Role.Switch,
                            onValueChange = { onChange(settings.copy(enabled = it)) },
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .sizeIn(minHeight = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Onion skinning",
                        color = palette.blush,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = null,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }

                // Loop-around switch: ghosts wrap past the timeline ends.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OnionControlShape)
                        .background(Color(0x10FFF0F3))
                        .semantics(mergeDescendants = true) { contentDescription = "Onion skin loop around" }
                        .toggleable(
                            value = settings.loopAround,
                            role = Role.Switch,
                            onValueChange = { onChange(settings.copy(loopAround = it)) },
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .sizeIn(minHeight = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Loop around ends",
                        color = palette.blush,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.loopAround,
                        onCheckedChange = null,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }

                // Before / After steppers + sliders
                OnionStepperSliderRow(
                    label = "Frames before (past)",
                    value = settings.framesBefore,
                    maxRange = OnionSkinSettings.MAX_RANGE,
                    palette = palette,
                    onValue = { count ->
                        onChange(settings.copy(framesBefore = count.coerceIn(0, OnionSkinSettings.MAX_RANGE)))
                    },
                )
                OnionStepperSliderRow(
                    label = "Frames after (future)",
                    value = settings.framesAfter,
                    maxRange = OnionSkinSettings.MAX_RANGE,
                    palette = palette,
                    onValue = { count ->
                        onChange(settings.copy(framesAfter = count.coerceIn(0, OnionSkinSettings.MAX_RANGE)))
                    },
                )

                // Opacity & tint strength sliders
                OnionFloatSliderRow(
                    label = "Near opacity",
                    value = settings.nearOpacity,
                    range = 0.05f..0.90f,
                    valueText = "${(settings.nearOpacity * 100f).roundToInt()}%",
                    palette = palette,
                    onValue = { v ->
                        val near = v.coerceIn(0.05f, 0.90f)
                        onChange(settings.copy(nearOpacity = near, farOpacity = settings.farOpacity.coerceAtMost(near)))
                    },
                )
                OnionFloatSliderRow(
                    label = "Far opacity",
                    value = settings.farOpacity,
                    range = 0.02f..0.60f,
                    valueText = "${(settings.farOpacity * 100f).roundToInt()}%",
                    palette = palette,
                    onValue = { v ->
                        val far = v.coerceIn(0.02f, 0.60f).coerceAtMost(settings.nearOpacity)
                        onChange(settings.copy(farOpacity = far))
                    },
                )
                OnionFloatSliderRow(
                    label = "Tint strength",
                    value = settings.tintStrength,
                    range = 0f..1f,
                    valueText = "${(settings.tintStrength * 100f).roundToInt()}%",
                    palette = palette,
                    onValue = { v -> onChange(settings.copy(tintStrength = v.coerceIn(0f, 1f))) },
                )

                // Tint preset chips
                Text(
                    text = "TINT PRESETS",
                    color = palette.rose,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 1.1.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OnionTintPresets.forEach { preset ->
                        val selected = settings.beforeTint.toArgb() == preset.before.toArgb() &&
                            settings.afterTint.toArgb() == preset.after.toArgb()
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(OnionControlShape)
                                .background(if (selected) palette.accent.copy(alpha = 0.42f) else Color(0x14FFF0F3))
                                .border(
                                    width = 1.dp,
                                    color = if (selected) palette.blush.copy(alpha = 0.85f) else palette.stroke.copy(alpha = 0.45f),
                                    shape = OnionControlShape,
                                )
                                .clickable {
                                    onChange(settings.copy(beforeTint = preset.before, afterTint = preset.after))
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.before.toArgb())),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.after.toArgb())),
                                )
                            }
                            Text(
                                text = preset.label,
                                color = palette.blush,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 0.6.sp,
                            )
                        }
                    }
                }

                // Footer actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OnionActionButton(
                        label = "RESET",
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { onChange(OnionSkinSettings()) },
                    )
                    OnionActionButton(
                        label = "DONE",
                        palette = palette,
                        selected = true,
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun OnionStepperSliderRow(
    label: String,
    value: Int,
    maxRange: Int,
    palette: BetaPalette,
    onValue: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OnionControlShape)
            .background(Color(0x10FFF0F3))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(label, color = palette.blush, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            OnionStepChip("−", palette) { onValue(value - 1) }
            Text(
                text = "$value",
                color = palette.rose,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            OnionStepChip("+", palette) { onValue(value + 1) }
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValue(it.roundToInt()) },
            valueRange = 0f..maxRange.toFloat(),
            steps = (maxRange - 1).coerceAtLeast(0),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun OnionStepChip(symbol: String, palette: BetaPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color(0x22FFF0F3))
            .border(1.dp, palette.stroke.copy(alpha = 0.6f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            color = palette.blush,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
        )
    }
}

@Composable
private fun OnionFloatSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    palette: BetaPalette,
    onValue: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OnionControlShape)
            .background(Color(0x10FFF0F3))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = palette.blush, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(valueText, color = palette.rose, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValue,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 44.dp),
        )
    }
}

@Composable
private fun OnionActionButton(
    label: String,
    palette: BetaPalette,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val fill = if (selected) {
        UiBrush.horizontalGradient(listOf(palette.accent.copy(alpha = 0.85f), Color(0xCC69004E)))
    } else {
        UiBrush.horizontalGradient(listOf(Color(0x18FFF0F3), Color(0x0CFFF0F3)))
    }
    Box(
        modifier = modifier
            .sizeIn(minHeight = 46.dp)
            .clip(OnionControlShape)
            .background(fill)
            .border(1.dp, if (selected) Color(0xAAFFD0DC) else palette.stroke.copy(alpha = 0.45f), OnionControlShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = palette.blush,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.8.sp,
        )
    }
}
