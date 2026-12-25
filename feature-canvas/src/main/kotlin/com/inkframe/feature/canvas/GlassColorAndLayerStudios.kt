package com.inkframe.feature.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.Hsv
import com.inkframe.core.model.Layer
import com.inkframe.core.model.RgbaColor
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val StudioSheetShape = RoundedCornerShape(26.dp)
private val StudioRowShape = RoundedCornerShape(16.dp)

/**
 * Translucent frosted-glass HSV Color Studio: interactive Hue wheel + Saturation/Value field,
 * alpha slider, recent swatches, curated studio pigments, and 1-tap Eyedropper launcher.
 */
@Composable
internal fun GlassColorStudioDialog(
    palette: BetaPalette,
    currentColor: RgbaColor,
    recentColors: List<RgbaColor>,
    onColorChange: (RgbaColor) -> Unit,
    onActivateEyedropper: () -> Unit,
    onDismiss: () -> Unit,
) {
    val initialColor = remember { currentColor }
    var hsv by remember { mutableStateOf(Hsv.fromRgba(currentColor)) }
    val liveColor = hsv.toRgba()
    val hex = "#%06X".format(liveColor.toArgb() and 0xFFFFFF)

    Dialog(
        onDismissRequest = {
            onColorChange(hsv.toRgba())
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x80080008))
                .clickable {
                    onColorChange(hsv.toRgba())
                    onDismiss()
                }
                .padding(22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .widthIn(min = 340.dp, max = 720.dp)
                    .clip(StudioSheetShape)
                    .background(UiBrush.verticalGradient(listOf(palette.violet.copy(alpha = 0.90f), Color(0xEB120410))))
                    .border(1.dp, palette.stroke, StudioSheetShape)
                    .clickable(enabled = false) {}
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Split comparison swatch: colour as panel opened (left, tap to revert) beside current colour (right)
                        Row(
                            modifier = Modifier
                                .size(width = 62.dp, height = 38.dp)
                                .clip(RoundedCornerShape(19.dp))
                                .border(1.5.dp, Color.White, RoundedCornerShape(19.dp)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .background(Color(initialColor.toArgb()))
                                    .clickable {
                                        hsv = Hsv.fromRgba(initialColor)
                                        onColorChange(initialColor)
                                    },
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .background(Color(liveColor.toArgb())),
                            )
                        }
                        Column {
                            Text(
                                text = "COLOR SPECTRUM",
                                color = Color.White,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                letterSpacing = 2.sp,
                            )
                            Text(
                                text = "$hex · H${hsv.h.roundToInt()}° S${(hsv.s * 100).roundToInt()}% V${(hsv.v * 100).roundToInt()}%",
                                color = palette.dim,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetChip("PICK", palette, selected = false) {
                            onColorChange(hsv.toRgba())
                            onDismiss()
                            onActivateEyedropper()
                        }
                        SheetChip("DONE", palette, selected = true) {
                            onColorChange(hsv.toRgba())
                            onDismiss()
                        }
                    }
                }

                // Interactive Hue Wheel + Saturation/Value Square
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HueRingSelector(
                        hue = hsv.h,
                        onHueChange = { nextH ->
                            hsv = hsv.withHue(nextH)
                            onColorChange(hsv.toRgba())
                        },
                    )
                    SaturationValuePad(
                        hsv = hsv,
                        onSvChange = { nextS, nextV ->
                            hsv = hsv.withSaturation(nextS).withValue(nextV)
                            onColorChange(hsv.toRgba())
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(176.dp),
                    )
                }

                // Precision sliders with 1-unit end-tap steppers (- / +)
                SteppedColorSliderRow(
                    label = "HUE",
                    valueText = "${hsv.h.roundToInt()}°",
                    value = hsv.h,
                    range = 0f..360f,
                    palette = palette,
                    onStep = { delta ->
                        val nextH = ((hsv.h + delta) % 360f + 360f) % 360f
                        hsv = hsv.withHue(nextH)
                        onColorChange(hsv.toRgba())
                    },
                    onValueChange = { h ->
                        hsv = hsv.withHue(h)
                        onColorChange(hsv.toRgba())
                    },
                )
                SteppedColorSliderRow(
                    label = "SATURATION",
                    valueText = "${(hsv.s * 100f).roundToInt()}%",
                    value = hsv.s,
                    range = 0f..1f,
                    palette = palette,
                    onStep = { delta ->
                        val nextS = (hsv.s + delta * 0.01f).coerceIn(0f, 1f)
                        hsv = hsv.withSaturation(nextS)
                        onColorChange(hsv.toRgba())
                    },
                    onValueChange = { s ->
                        hsv = hsv.withSaturation(s)
                        onColorChange(hsv.toRgba())
                    },
                )
                SteppedColorSliderRow(
                    label = "BRIGHTNESS",
                    valueText = "${(hsv.v * 100f).roundToInt()}%",
                    value = hsv.v,
                    range = 0f..1f,
                    palette = palette,
                    onStep = { delta ->
                        val nextV = (hsv.v + delta * 0.01f).coerceIn(0f, 1f)
                        hsv = hsv.withValue(nextV)
                        onColorChange(hsv.toRgba())
                    },
                    onValueChange = { v ->
                        hsv = hsv.withValue(v)
                        onColorChange(hsv.toRgba())
                    },
                )
                SteppedColorSliderRow(
                    label = "PIGMENT ALPHA",
                    valueText = "${(hsv.a * 100f).roundToInt()}%",
                    value = hsv.a,
                    range = 0.05f..1f,
                    palette = palette,
                    onStep = { delta ->
                        val nextA = (hsv.a + delta * 0.01f).coerceIn(0.05f, 1f)
                        hsv = hsv.withAlpha(nextA)
                        onColorChange(hsv.toRgba())
                    },
                    onValueChange = { a ->
                        hsv = hsv.withAlpha(a)
                        onColorChange(hsv.toRgba())
                    },
                )

                // Recent + Studio Palette Swatches
                val combinedSwatches = remember(recentColors) {
                    val recents = recentColors.map { it.toArgb() }
                    (recents + betaSwatches).distinct().take(14)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    combinedSwatches.forEach { argb ->
                        val selected = (liveColor.toArgb() and 0xFFFFFF) == (argb and 0xFFFFFF)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .concaveFrostedPuck(
                                    palette = palette,
                                    active = selected,
                                    accentColor = Color(argb),
                                )
                                .clip(CircleShape)
                                .clickable {
                                    val picked = RgbaColor.fromArgb(argb).withAlpha(hsv.a)
                                    hsv = Hsv.fromRgba(picked)
                                    onColorChange(picked)
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SteppedColorSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    palette: BetaPalette,
    onStep: (Int) -> Unit,
    onValueChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRowShape)
            .background(Color(0x16FFF0F3))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = palette.rose, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Text(valueText, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0x28FFFFFF))
                    .border(0.8.dp, palette.stroke.copy(alpha = 0.55f), CircleShape)
                    .clickable { onStep(-1) },
                contentAlignment = Alignment.Center,
            ) {
                Text("−", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = range,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0x28FFFFFF))
                    .border(0.8.dp, palette.stroke.copy(alpha = 0.55f), CircleShape)
                    .clickable { onStep(1) },
                contentAlignment = Alignment.Center,
            ) {
                Text("+", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun HueRingSelector(
    hue: Float,
    onHueChange: (Float) -> Unit,
) {
    val hueStops = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000),
        )
    }
    Canvas(
        modifier = Modifier
            .size(176.dp)
            .pointerInput(Unit) {
                fun updateFrom(pos: Offset) {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val deg = Math.toDegrees(atan2((pos.y - cy).toDouble(), (pos.x - cx).toDouble())).toFloat()
                    onHueChange(Hsv.wrapHue(deg))
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    updateFrom(down.position)
                    drag(down.id) { change ->
                        updateFrom(change.position)
                        change.consume()
                    }
                }
            },
    ) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val ringThickness = 24.dp.toPx()
        val radius = minOf(size.width, size.height) * 0.5f - ringThickness * 0.5f
        drawCircle(
            brush = UiBrush.sweepGradient(hueStops, center = center),
            radius = radius,
            center = center,
            style = Stroke(width = ringThickness),
        )
        val rad = Math.toRadians(hue.toDouble())
        val thumb = Offset(
            center.x + cos(rad).toFloat() * radius,
            center.y + sin(rad).toFloat() * radius,
        )
        drawCircle(Color.Black.copy(alpha = 0.55f), radius = 11.dp.toPx(), center = thumb)
        drawCircle(Color.White, radius = 9.dp.toPx(), center = thumb, style = Stroke(width = 2.4.dp.toPx()))
    }
}

@Composable
private fun SaturationValuePad(
    hsv: Hsv,
    onSvChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pureHue = Color(Hsv(hsv.h, 1f, 1f, 1f).toRgba().toArgb())
    Canvas(
        modifier = modifier
            .clip(StudioRowShape)
            .border(1.dp, Color(0x55FFF0F3), StudioRowShape)
            .pointerInput(Unit) {
                fun updateFrom(pos: Offset) {
                    val s = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val v = (1f - (pos.y / size.height.coerceAtLeast(1))).coerceIn(0f, 1f)
                    onSvChange(s, v)
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    updateFrom(down.position)
                    drag(down.id) { change ->
                        updateFrom(change.position)
                        change.consume()
                    }
                }
            },
    ) {
        drawRect(UiBrush.horizontalGradient(listOf(Color.White, pureHue)))
        drawRect(UiBrush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val tx = hsv.s * size.width
        val ty = (1f - hsv.v) * size.height
        drawCircle(Color.Black.copy(alpha = 0.5f), radius = 10.dp.toPx(), center = Offset(tx, ty))
        drawCircle(Color.White, radius = 8.dp.toPx(), center = Offset(tx, ty), style = Stroke(width = 2.2.dp.toPx()))
    }
}

/**
 * Translucent frosted-glass Layer Stack Studio with drag-and-drop layer reordering,
 * visibility/lock toggles, opacity slider, blend-mode selector, duplicate, and merge-down.
 */
@Composable
internal fun GlassLayerStudioDialog(
    palette: BetaPalette,
    layers: List<Layer>,
    activeLayerId: String,
    currentFrame: Int,
    onSelectLayer: (String) -> Unit,
    onAddLayer: () -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onMergeDown: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onToggleVisible: (String) -> Unit,
    onToggleLocked: (String) -> Unit,
    onMoveLayerTo: (id: String, toIndex: Int) -> Unit,
    onOpacityChange: (String, Float) -> Unit,
    onOpacityChangeFinished: () -> Unit = {},
    onBlendModeChange: (String, BlendMode) -> Unit,
    onClearCel: () -> Unit,
    onFillGrid: () -> Unit = {},
    onFillPaper: () -> Unit = {},
    onExtractLines: () -> Unit = {},
    onApplyOutline: () -> Unit = {},
    onApplyFlatSteps: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val active = layers.firstOrNull { it.id == activeLayerId } ?: layers.last()
    // Display top-most layer first (studio convention), mapping back to 0=bottom scene index.
    val displayLayers = remember(layers) { layers.asReversed() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    val rowStridePx = with(density) { 58.dp.toPx() }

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
                .background(Color(0x80080008))
                .clickable(onClick = onDismiss)
                .padding(22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .fillMaxHeight(0.86f)
                    .widthIn(min = 360.dp, max = 760.dp)
                    .heightIn(min = 360.dp)
                    .clip(StudioSheetShape)
                    .background(UiBrush.verticalGradient(listOf(palette.violet.copy(alpha = 0.90f), Color(0xEB120410))))
                    .border(1.dp, palette.stroke, StudioSheetShape)
                    .clickable(enabled = false) {}
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "LAYERS",
                            color = Color.White,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            letterSpacing = 2.2.sp,
                        )
                        Text(
                            text = "${layers.size} STACKED · DRAG GRIP TO REORDER",
                            color = palette.dim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SheetChip("+ ADD", palette, selected = true, onClick = onAddLayer)
                        SheetChip("DUP", palette, selected = false) { onDuplicateLayer(active.id) }
                        if (layers.indexOfFirst { it.id == active.id } > 0) {
                            SheetChip("MERGE ↓", palette, selected = false) { onMergeDown(active.id) }
                        }
                        SheetChip("CLEAR CEL", palette, selected = false, onClick = onClearCel)
                        SheetChip("DONE", palette, selected = false, onClick = onDismiss)
                    }
                }

                // Active layer opacity & blend mode controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRowShape)
                        .background(Color(0x18FFF0F3))
                        .border(1.dp, palette.stroke.copy(alpha = 0.45f), StudioRowShape)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "${active.name.uppercase()} · OPACITY ${(active.opacity * 100f).roundToInt()}%",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                        )
                        Text(
                            text = active.blendMode.displayName.uppercase(),
                            color = palette.rose,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = active.opacity,
                        onValueChange = { op -> onOpacityChange(active.id, op) },
                        onValueChangeFinished = onOpacityChangeFinished,
                        valueRange = 0.05f..1f,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BlendMode.entries.forEach { mode ->
                            SheetChip(
                                label = mode.displayName.take(4).uppercase(),
                                palette = palette,
                                selected = active.blendMode == mode,
                                modifier = Modifier.weight(1f),
                            ) {
                                onBlendModeChange(active.id, mode)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "FILLS & FX",
                            color = palette.dim,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                        )
                        SheetChip("GRID", palette, selected = false, modifier = Modifier.weight(1f), onClick = onFillGrid)
                        SheetChip("PAPER", palette, selected = false, modifier = Modifier.weight(1f), onClick = onFillPaper)
                        SheetChip("LINES", palette, selected = false, modifier = Modifier.weight(1f), onClick = onExtractLines)
                        SheetChip("OUTLINE", palette, selected = false, modifier = Modifier.weight(1f), onClick = onApplyOutline)
                        SheetChip("FLAT", palette, selected = false, modifier = Modifier.weight(1f), onClick = onApplyFlatSteps)
                    }
                }

                // Drag-and-drop layer list
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    displayLayers.forEachIndexed { displayIdx, layer ->
                        val isSelected = layer.id == active.id
                        val isDragged = draggingId == layer.id
                        val hasCel = layer.cels.containsKey(currentFrame)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isDragged) {
                                        Modifier.offset { IntOffset(0, dragDeltaY.roundToInt()) }
                                    } else {
                                        Modifier
                                    },
                                )
                                .clip(StudioRowShape)
                                .background(
                                    if (isSelected) {
                                        UiBrush.horizontalGradient(listOf(palette.accent.copy(alpha = 0.55f), Color(0x4414000E)))
                                    } else {
                                        UiBrush.horizontalGradient(listOf(Color(0x22FFF0F3), Color(0x14FFF0F3)))
                                    },
                                )
                                .border(
                                    width = if (isSelected || isDragged) 1.5.dp else 1.dp,
                                    color = if (isDragged) Color(0xFF4DF3FF) else if (isSelected) palette.rim else palette.stroke.copy(alpha = 0.45f),
                                    shape = StudioRowShape,
                                )
                                .clickable { onSelectLayer(layer.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Drag handle for reordering layers
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x28FFF0F3))
                                    .pointerInput(layer.id, displayIdx, layers.size) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingId = layer.id
                                                dragDeltaY = 0f
                                            },
                                            onDragEnd = {
                                                val steps = (dragDeltaY / rowStridePx).roundToInt()
                                                val targetDisplayIdx = (displayIdx + steps).coerceIn(0, displayLayers.lastIndex)
                                                val targetSceneIdx = (layers.lastIndex - targetDisplayIdx).coerceIn(0, layers.lastIndex)
                                                draggingId = null
                                                dragDeltaY = 0f
                                                onMoveLayerTo(layer.id, targetSceneIdx)
                                            },
                                            onDragCancel = {
                                                draggingId = null
                                                dragDeltaY = 0f
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragDeltaY += amount.y
                                            },
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("⋮⋮", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                            }

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = layer.name,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                )
                                Text(
                                    text = "${(layer.opacity * 100).roundToInt()}% · ${layer.blendMode.displayName.uppercase()} · ${if (hasCel) "INKED" else "EMPTY"}",
                                    color = palette.dim,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .concaveFrostedPuck(palette = palette, active = layer.visible)
                                    .clip(CircleShape)
                                    .clickable { onToggleVisible(layer.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                GlassActionVectorIcon(
                                    kind = if (layer.visible) ActionIconKind.EYE_OPEN else ActionIconKind.EYE_CLOSED,
                                    size = 16.dp,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .concaveFrostedPuck(palette = palette, active = layer.locked)
                                    .clip(CircleShape)
                                    .clickable { onToggleLocked(layer.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                GlassActionVectorIcon(
                                    kind = if (layer.locked) ActionIconKind.LOCK_CLOSED else ActionIconKind.LOCK_OPEN,
                                    size = 16.dp,
                                )
                            }

                            if (layers.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .concaveFrostedPuck(palette = palette, active = false)
                                        .clip(CircleShape)
                                        .clickable { onDeleteLayer(layer.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    GlassActionVectorIcon(kind = ActionIconKind.DELETE, size = 15.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetChip(
    label: String,
    palette: BetaPalette,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) UiBrush.linearGradient(listOf(palette.accent, palette.accentDeep))
                else UiBrush.linearGradient(listOf(Color(0x4414000E), palette.glassStrong)),
            )
            .border(1.dp, if (selected) palette.rim else palette.stroke, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.8.sp,
            maxLines = 1,
        )
    }
}
