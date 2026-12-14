package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class BetaNode(val label: String, val glyph: String) {
    TOOLS("TOOLS", "⌁"),
    LINE("LINE", "⌁"),
    COLOR("COLOR", "◌"),
    FX("FX", "★"),
    THEMES("THEMES", "◐"),
    STUDIO("STUDIO · STEVEN", "◎"),
    GALLERY("GALLERY", "▣"),
    FRAMES("FRAMES", "▦"),
    LAYERS("LAYERS", "▱"),
    SELECT("SELECT", "□"),
    REPORT("REPORT", "▣"),
}

internal enum class Fan { RIGHT, LEFT, UP, UP_LEFT, UP_RIGHT, LEFT_UP, LEFT_DOWN, RIGHT_DOWN }

internal data class BetaAction(
    val label: String,
    val glyph: String = label.take(1),
    val selected: Boolean = false,
    val color: Color? = null,
    val onClick: () -> Unit,
)

internal fun BetaNode?.toggle(node: BetaNode): BetaNode? = if (this == node) null else node

@Composable
internal fun ClosedBetaTitle(palette: BetaPalette, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(top = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "INKFRAME",
            style = TextStyle(
                brush = UiBrush.verticalGradient(listOf(Color.White, palette.rose, palette.accent)),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
                letterSpacing = 4.4.sp,
                shadow = Shadow(Color(0xF02A001A), Offset(0f, 2.5f), blurRadius = 14f),
            ),
        )
        Text(
            text = "THE GLASS HORIZON",
            color = palette.dim,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 2.8.sp,
            style = TextStyle(shadow = Shadow(Color(0xF02A001A), Offset(0f, 1.5f), blurRadius = 9f)),
        )
    }
}

@Composable
internal fun ClosedBetaTopCluster(
    palette: BetaPalette,
    state: StudioState,
    showAllRings: Boolean,
    scrubEnabled: Boolean,
    timingOpen: Boolean,
    onFit: () -> Unit,
    onTogglePlayback: () -> Unit,
    onToggleAllRings: () -> Unit,
    onToggleScrub: () -> Unit,
    onToggleTiming: () -> Unit,
    onAdjustHold: (Int) -> Unit,
    onApplyTwos: () -> Unit,
    onReverse: () -> Unit,
    onPingPong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ClosedBetaPill("Engine · V2", palette, selected = true) { state.statusMessage = "ENGINE · V2" }
            ClosedBetaPill("Brush Lab", palette, selected = true) { state.showBrushSettings = true }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            ClosedBetaPill(if (state.isPlaying) "PAUSE" else "PLAY", palette, selected = state.isPlaying, onClick = onTogglePlayback)
            ClosedBetaPill("CENTER", palette) { onFit() }
            ClosedBetaPill(if (showAllRings) "ALL RINGS" else "THIS RING", palette, selected = showAllRings, onClick = onToggleAllRings)
            ClosedBetaPill("SCRUB", palette, selected = scrubEnabled, onClick = onToggleScrub)
            ClosedBetaPill("TIMING", palette, selected = timingOpen, onClick = onToggleTiming)
        }
        if (timingOpen) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                ClosedBetaPill("HOLD −", palette) { onAdjustHold(-1) }
                ClosedBetaPill("HOLD ${state.currentHold}", palette, selected = true) {
                    state.statusMessage = "HOLD · ${state.currentHold}"
                }
                ClosedBetaPill("HOLD +", palette) { onAdjustHold(1) }
                ClosedBetaPill("TWOS", palette, onClick = onApplyTwos)
                ClosedBetaPill("REVERSE", palette, onClick = onReverse)
                ClosedBetaPill("PING-PONG", palette, onClick = onPingPong)
            }
        }
    }
}

@Composable
internal fun ClosedBetaPill(
    text: String,
    palette: BetaPalette,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(if (selected) 42.dp else 34.dp)
            .width(if (selected) 92.dp else 78.dp)
            .shadow(16.dp, RoundedCornerShape(18.dp), clip = false)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (selected) UiBrush.linearGradient(listOf(palette.accent, palette.accentDeep))
                else UiBrush.linearGradient(listOf(Color(0x6614000E), palette.glassStrong)),
            )
            .border(1.dp, palette.rim, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun ClosedBetaNode(
    node: BetaNode,
    palette: BetaPalette,
    open: Boolean,
    onToggle: () -> Unit,
    actions: List<BetaAction>,
    fan: Fan,
    modifier: Modifier = Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (open) {
            actions.forEachIndexed { index, action ->
                val offset = betaFanOffset(index, fan)
                ClosedBetaKid(action, palette, Modifier.offset(x = offset.first, y = offset.second))
            }
        }
        val shape = CircleShape
        Box(
            modifier = Modifier
                .size(58.dp)
                .shadow(if (open) 24.dp else 14.dp, shape, clip = false)
                .clip(shape)
                .background(UiBrush.radialGradient(listOf(palette.glassStrong, palette.glassFill, Color(0x4614000E))))
                .border(1.dp, if (open) palette.rim else palette.stroke, shape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = node.glyph,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(shadow = Shadow(Color(0xCC000000), Offset(0f, 1f), blurRadius = 8f)),
            )
            Text(
                text = node.label,
                color = palette.dim,
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.1.sp,
                modifier = Modifier.align(Alignment.BottomCenter).offset(y = 22.dp),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun ClosedBetaKid(action: BetaAction, palette: BetaPalette, modifier: Modifier = Modifier) {
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(48.dp)
            .shadow(16.dp, shape, clip = false)
            .clip(shape)
            .background(
                when {
                    action.color != null -> UiBrush.radialGradient(listOf(action.color, Color(0xAA14000E)))
                    action.selected -> UiBrush.linearGradient(listOf(palette.accent, palette.accentDeep))
                    else -> UiBrush.radialGradient(listOf(palette.glassStrong, palette.glassFill, Color(0x5514000E)))
                },
            )
            .border(if (action.selected) 2.dp else 1.dp, if (action.selected) palette.rim else palette.stroke, shape)
            .clickable(onClick = action.onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (action.color != null) "" else action.glyph.uppercase(),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
        )
        Text(
            text = action.label,
            color = palette.dim,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = .8.sp,
            modifier = Modifier.align(Alignment.BottomCenter).offset(y = 20.dp),
            maxLines = 1,
        )
    }
}

internal fun betaFanOffset(index: Int, fan: Fan): Pair<Dp, Dp> {
    val step = 48f
    val radius = 72f + index * step
    val angle = when (fan) {
        Fan.RIGHT -> -22f + index * 14f
        Fan.LEFT -> 202f - index * 14f
        Fan.UP -> -90f + (index - 2) * 16f
        Fan.UP_LEFT -> -120f - index * 9f
        Fan.UP_RIGHT -> -60f + index * 9f
        Fan.LEFT_UP -> 180f + index * 13f
        Fan.LEFT_DOWN -> 160f - index * 13f
        Fan.RIGHT_DOWN -> 20f + index * 12f
    } / 180f * PI.toFloat()
    return (cos(angle) * radius).dp to (sin(angle) * radius).dp
}

@Composable
internal fun ClosedBetaHint(text: String, palette: BetaPalette, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xB314000E))
            .border(1.dp, palette.stroke, RoundedCornerShape(999.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}
