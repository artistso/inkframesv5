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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

private val InfoPanelShape = RoundedCornerShape(28.dp)
private val InfoCardShape = RoundedCornerShape(16.dp)

@Composable
internal fun GlassAboutDialog(
    palette: BetaPalette,
    projectSummary: String,
    onCopyReport: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassModalShell(
        title = "INKFRAME STUDIO",
        subtitle = "THE GLASS HORIZON · NATIVE ANDROID",
        palette = palette,
        onDismiss = onDismiss,
    ) {
        InfoBlock(
            heading = "OFFLINE-FIRST STUDIO",
            body = "Native Kotlin, Jetpack Compose, and OpenGL ES drawing and frame-by-frame animation studio. No ads, no subscriptions, no accounts, no analytics, and no internet permission.",
            palette = palette,
        )
        InfoBlock(
            heading = "CURRENT WORKSPACE",
            body = projectSummary,
            palette = palette,
        )
        InfoBlock(
            heading = "OPEN SOURCE · MIT LICENSE",
            body = "Created for artists who want a calm, luminous, distraction-free animation desk on Android tablets and phones.",
            palette = palette,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill("COPY STUDIO REPORT", palette, selected = true, onClick = onCopyReport)
            ModalPill("CLOSE", palette, selected = false, onClick = onDismiss)
        }
    }
}

@Composable
internal fun GlassQuickHelpDialog(
    palette: BetaPalette,
    onOpenGallery: () -> Unit,
    onSaveArchive: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassModalShell(
        title = "QUICK HELP",
        subtitle = "STYLUS, SPIRALS, TRANSFORMS & ANIMATION",
        palette = palette,
        onDismiss = onDismiss,
    ) {
        InfoBlock(
            heading = "DRAWING & S PEN",
            body = "Draw with finger or S Pen. Pressure controls width/flow and tilt broadens strokes. Hardware eraser erases immediately. Long-press any brush puck or tap BRUSH LAB in TOOLS to customize and save presets.",
            palette = palette,
        )
        InfoBlock(
            heading = "SPIRALS, DRAG-DROP & COLORDROP",
            body = "Tap any concave glass puck to unfurl its golden-ratio seashell spiral. Drag any feature puck off its spiral to pin it anywhere on screen, or drag it back near its parent to re-attach. Drag any color swatch onto the canvas for instant ColorDrop flood-fill.",
            palette = palette,
        )
        InfoBlock(
            heading = "SCALE, ROTATION & TRANSFORMS",
            body = "Two-finger pinch, pan, and twist scales and rotates the canvas 360°. Two-finger tap undoes; three-finger tap redoes. Use ACTIONS → TRANSFORM to move, scale, rotate, and flip artwork on the active cel.",
            palette = palette,
        )
        InfoBlock(
            heading = "FRAMES, LAYERS & TIMELINE",
            body = "Tap or drag perimeter frame slots to seek, reorder, or drop onto '+' to duplicate. Open FRAMES → TIMELINE for a freely floating rail with loop brackets and hold controls, or LAYERS → STACK to reorder, lock, blend, and merge layers.",
            palette = palette,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill("OPEN GALLERY", palette, selected = true, onClick = onOpenGallery)
            ModalPill("SAVE .INKFRAME", palette, selected = false, onClick = onSaveArchive)
            ModalPill("CLOSE", palette, selected = false, onClick = onDismiss)
        }
    }
}

@Composable
internal fun GlassReportDialog(
    palette: BetaPalette,
    drawingSummary: String,
    projectSummary: String,
    copied: Boolean,
    onCopyReport: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassModalShell(
        title = "STUDIO REPORT",
        subtitle = "LIVE DRAWING, TOUCH & OPENGL VERIFICATION",
        palette = palette,
        onDismiss = onDismiss,
    ) {
        InfoBlock(
            heading = "DRAWING & ENGINE TELEMETRY",
            body = drawingSummary,
            palette = palette,
        )
        InfoBlock(
            heading = "WORKSPACE STATE",
            body = projectSummary,
            palette = palette,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill(if (copied) "COPIED" else "COPY REPORT", palette, selected = true, onClick = onCopyReport)
            ModalPill("CLOSE", palette, selected = false, onClick = onDismiss)
        }
    }
}

@Composable
internal fun GlassArtworkConfirmDialog(
    palette: BetaPalette,
    description: String,
    actionLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassModalShell(
        title = "CONFIRM EDIT",
        subtitle = "ARTWORK SAFETY",
        palette = palette,
        onDismiss = onDismiss,
    ) {
        InfoBlock(
            heading = "THIS CHANGES ARTWORK",
            body = description,
            palette = palette,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalPill(actionLabel, palette, selected = true, onClick = onConfirm)
            ModalPill("CANCEL", palette, selected = false, onClick = onDismiss)
        }
    }
}

@Composable
private fun GlassModalShell(
    title: String,
    subtitle: String,
    palette: BetaPalette,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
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
                .background(Color(0x99080008))
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .widthIn(min = 340.dp, max = 760.dp)
                    .clip(InfoPanelShape)
                    .background(UiBrush.verticalGradient(listOf(palette.violet.copy(alpha = 0.97f), Color(0xFA140712))))
                    .border(1.dp, palette.stroke, InfoPanelShape)
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = title,
                            color = Color.White,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            letterSpacing = 2.4.sp,
                        )
                        Text(
                            text = subtitle,
                            color = palette.dim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp,
                        )
                    }
                    ModalPill("×", palette, selected = false, onClick = onDismiss)
                }
                content()
            }
        }
    }
}

@Composable
private fun InfoBlock(heading: String, body: String, palette: BetaPalette) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(InfoCardShape)
            .background(Color(0x22FFF0F3))
            .border(1.dp, palette.stroke.copy(alpha = 0.5f), InfoCardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = heading,
            color = palette.rose,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.2.sp,
        )
        Text(
            text = body,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun ModalPill(
    label: String,
    palette: BetaPalette,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(
                if (selected) UiBrush.linearGradient(listOf(palette.accent, palette.accentDeep))
                else UiBrush.linearGradient(listOf(Color(0x6614000E), palette.glassStrong)),
            )
            .border(1.dp, if (selected) palette.rim else palette.stroke, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.9.sp,
        )
    }
}

/** A short, touch-transparent notice for failed actions. Routine status stays silent. */
@Composable
internal fun GlassProblemNotice(message: String, palette: BetaPalette, onTimeout: () -> Unit) {
    LaunchedEffect(message) {
        delay(PROBLEM_NOTICE_MS)
        onTimeout()
    }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            text = message,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(shape)
                .background(palette.violet.copy(alpha = 0.92f))
                .border(1.dp, palette.accent, shape)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

private const val PROBLEM_NOTICE_MS = 4_000L
