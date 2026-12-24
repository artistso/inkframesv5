package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.inkframe.core.model.RadialSymmetrySettings
import com.inkframe.core.model.RgbaColor

/**
 * Panel Options & Pen Buttons preferences dialog implementing the requested floating/snapping
 * panel controls, S Pen side-button binding, Canvas Surround colour, and Radial Symmetry segments.
 */
@Composable
internal fun GlassPanelPrefsDialog(
    palette: BetaPalette,
    prefs: PanelBehaviorPrefs,
    onChange: (PanelBehaviorPrefs) -> Unit,
    surroundColor: RgbaColor,
    onSurroundColorChange: (RgbaColor) -> Unit,
    radialSymmetry: RadialSymmetrySettings,
    onRadialSymmetryChange: (RadialSymmetrySettings) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(22.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 320.dp, max = 440.dp)
                .clip(shape)
                .background(Color(0xEE140618))
                .border(1.dp, palette.stroke.copy(alpha = 0.7f), shape)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "PREFS · PANELS & PEN",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.1.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "DONE",
                    color = Color(0xFF4DF3FF),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            // Pen buttons selector (Prefs > Pen buttons)
            Text(
                text = "PEN BUTTON",
                color = palette.dim,
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.9.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PenButtonAction.entries.forEach { action ->
                    val selected = prefs.penButtonAction == action
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) Color(0x444DF3FF) else Color(0x1FFFFFFF))
                            .border(
                                1.dp,
                                if (selected) Color(0xFF4DF3FF) else palette.stroke.copy(alpha = 0.35f),
                                RoundedCornerShape(8.dp),
                            )
                            .clickable { onChange(prefs.copy(penButtonAction = action)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = action.label.replace("Pop-up palette", "Palette"),
                            color = if (selected) Color.White else palette.dim,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }

            PrefToggleRow("Movable panels", prefs.movablePanels, palette) {
                onChange(prefs.copy(movablePanels = it))
            }
            PrefToggleRow("Layers panel can float", prefs.layersCanFloat, palette) {
                onChange(prefs.copy(layersCanFloat = it))
            }
            PrefToggleRow("Brush library can float", prefs.brushLibraryCanFloat, palette) {
                onChange(prefs.copy(brushLibraryCanFloat = it))
            }
            PrefToggleRow("Snap to edges and panels", prefs.snapToEdgesAndPanels, palette) {
                onChange(prefs.copy(snapToEdgesAndPanels = it))
            }

            // Snap distance slider (default 16 pt)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Snap distance", color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    Text(
                        "${prefs.snapDistancePt.roundToInt()} pt",
                        color = Color(0xFF4DF3FF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Slider(
                    value = prefs.snapDistancePt,
                    onValueChange = { onChange(prefs.copy(snapDistancePt = it)) },
                    valueRange = 0f..40f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color(0xFF4DF3FF),
                        inactiveTrackColor = Color(0x33FFFFFF),
                    ),
                )
            }

            PrefToggleRow("Panels fold to a tab", prefs.panelsFoldToTab, palette) {
                onChange(prefs.copy(panelsFoldToTab = it))
            }
            PrefToggleRow("Docked panels make room", prefs.dockedPanelsMakeRoom, palette) {
                onChange(prefs.copy(dockedPanelsMakeRoom = it))
            }
            PrefToggleRow("All panels float", prefs.allPanelsFloat, palette) {
                onChange(prefs.copy(allPanelsFloat = it))
            }

            // Canvas surround colour presets (including pure black)
            Text(
                text = "CANVAS SURROUND",
                color = palette.dim,
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.9.sp,
            )
            val surroundPresets = listOf(
                "Plum" to RgbaColor(0.09f, 0.01f, 0.07f, 1f),
                "Black" to RgbaColor(0f, 0f, 0f, 1f),
                "Charcoal" to RgbaColor(0.11f, 0.11f, 0.13f, 1f),
                "Grey" to RgbaColor(0.28f, 0.28f, 0.30f, 1f),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                surroundPresets.forEach { (label, swatch) ->
                    val selected = (surroundColor.toArgb() and 0xFFFFFF) == (swatch.toArgb() and 0xFFFFFF)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x18FFFFFF))
                            .border(
                                1.dp,
                                if (selected) Color(0xFF4DF3FF) else palette.stroke.copy(alpha = 0.3f),
                                RoundedCornerShape(8.dp),
                            )
                            .clickable { onSurroundColorChange(swatch) }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(swatch.toArgb()))
                                .border(0.8.dp, Color.White.copy(alpha = 0.6f), CircleShape),
                        )
                        Text(label, color = if (selected) Color.White else palette.dim, fontSize = 8.5.sp, maxLines = 1)
                    }
                }
            }

            // Radial symmetry toggle & configurable segment count (2..32)
            PrefToggleRow("Radial symmetry", radialSymmetry.enabled, palette) {
                onRadialSymmetryChange(radialSymmetry.copy(enabled = it))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Symmetry segments", color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    Text(
                        "${radialSymmetry.clampedSegments}",
                        color = Color(0xFF4DF3FF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Slider(
                    value = radialSymmetry.clampedSegments.toFloat(),
                    onValueChange = { onRadialSymmetryChange(radialSymmetry.withSegments(it.roundToInt())) },
                    valueRange = RadialSymmetrySettings.MIN_SEGMENTS.toFloat()..RadialSymmetrySettings.MAX_SEGMENTS.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color(0xFF4DF3FF),
                        inactiveTrackColor = Color(0x33FFFFFF),
                    ),
                )
            }
        }
    }
}

@Composable
private fun PrefToggleRow(
    label: String,
    checked: Boolean,
    palette: BetaPalette,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChecked(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF2D75FF),
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = palette.stroke.copy(alpha = 0.25f),
            ),
        )
    }
}
