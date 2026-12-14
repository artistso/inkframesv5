package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val GalleryPanelShape = RoundedCornerShape(28.dp)
private val GalleryCardShape = RoundedCornerShape(18.dp)

@Composable
internal fun GlassProjectGalleryDialog(
    palette: BetaPalette,
    currentProjectName: String,
    entries: List<GalleryProjectEntry>,
    onSaveCurrent: () -> Unit,
    onNewProject: () -> Unit,
    onImportArchive: () -> Unit,
    onOpenEntry: (GalleryProjectEntry) -> Unit,
    onDuplicateEntry: (GalleryProjectEntry) -> Unit,
    onDeleteEntry: (GalleryProjectEntry) -> Unit,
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
                .background(Color(0x99080008))
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .fillMaxHeight(0.88f)
                    .widthIn(min = 360.dp, max = 920.dp)
                    .heightIn(min = 380.dp)
                    .clip(GalleryPanelShape)
                    .background(UiBrush.verticalGradient(listOf(palette.violet.copy(alpha = 0.97f), Color(0xFA140712))))
                    .border(1.dp, palette.stroke, GalleryPanelShape)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "PROJECT GALLERY",
                            color = Color.White,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            letterSpacing = 2.4.sp,
                        )
                        Text(
                            text = "ACTIVE · ${currentProjectName.uppercase()} · ${entries.size} SAVED ON DEVICE",
                            color = palette.dim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        )
                    }
                    GalleryActionChip("CLOSE", palette, selected = false, onClick = onDismiss)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GalleryActionChip("SAVE CURRENT", palette, selected = true, onClick = onSaveCurrent)
                    GalleryActionChip("NEW PROJECT", palette, selected = false, onClick = onNewProject)
                    GalleryActionChip("IMPORT .INKFRAME", palette, selected = false, onClick = onImportArchive)
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (entries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(GalleryCardShape)
                                .background(Color(0x28FFF0F3))
                                .border(1.dp, palette.stroke.copy(alpha = 0.5f), GalleryCardShape)
                                .padding(20.dp),
                        ) {
                            Text(
                                text = "No local gallery projects saved yet. Tap SAVE CURRENT to snapshot your active artwork into the offline gallery, or IMPORT .INKFRAME to open an archive.",
                                color = palette.dim,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        }
                    } else {
                        entries.forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(GalleryCardShape)
                                    .background(Color(0x24FFF0F3))
                                    .border(1.dp, palette.stroke.copy(alpha = 0.6f), GalleryCardShape)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = entry.name,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    val kb = (entry.sizeBytes / 1024L).coerceAtLeast(1L)
                                    Text(
                                        text = "${entry.widthPx}×${entry.heightPx} · ${entry.fps} FPS · ${entry.frameCount} FRAMES · ${kb} KB",
                                        color = palette.dim,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    GalleryActionChip("OPEN", palette, selected = true) { onOpenEntry(entry) }
                                    GalleryActionChip("DUP", palette, selected = false) { onDuplicateEntry(entry) }
                                    GalleryActionChip("DEL", palette, selected = false) { onDeleteEntry(entry) }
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
private fun GalleryActionChip(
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
