package com.inkframe.feature.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

internal enum class BeaconChipTone(
    val borderColor: Color,
    val fillColor: Color,
    val textColor: Color,
) {
    AMBER(Color(0xB3FBBF24), Color(0x38F59E0B), Color(0xFFFEF3C7)),
    SKY(Color(0xB338BDF8), Color(0x380EA5E9), Color(0xFFE0F2FE)),
    ROSE(Color(0xB3FB7185), Color(0x38F43F5E), Color(0xFFFFE4E6)),
    EMERALD(Color(0xB334D399), Color(0x3810B981), Color(0xFFD1FAE5)),
    VIOLET(Color(0xB3A78BFA), Color(0x388B5CF6), Color(0xFFEDE9FE)),
    CYAN(Color(0xB322D3EE), Color(0x3806B6D4), Color(0xFFCFFAFE)),
}

internal data class StatusBeaconChip(
    val id: String,
    val label: String,
    val tone: BeaconChipTone,
    val onDismiss: () -> Unit,
)

/**
 * Unobtrusive translucent status beacon strip docked top-left inside the rounded cinema stage.
 * Ported natively from Playground `StageStatusBeacon.tsx`: shows crisp micro-chips ONLY when an
 * exceptional mode is active, and tapping any chip immediately toggles that mode off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlassStageStatusBeacon(
    chips: List<StatusBeaconChip>,
    modifier: Modifier = Modifier,
) {
    if (chips.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        chips.forEach { chip ->
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(chip.tone.fillColor)
                    .border(1.dp, chip.tone.borderColor, CircleShape)
                    .clickable(onClick = chip.onDismiss)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = chip.label.uppercase(),
                    color = chip.tone.textColor,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                )
                Text(
                    text = "×",
                    color = chip.tone.textColor.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

internal data class CommandPaletteItem(
    val id: String,
    val label: String,
    val category: String,
    val keywords: String = "",
    val shortcut: String? = null,
    val accentHex: Long = 0xFF38BDF8,
    val execute: () -> Unit,
)

/**
 * Pure JVM-testable fuzzy scorer ported directly from Playground `CommandPaletteModal.tsx`.
 */
internal object CommandPaletteFuzzyScorer {
    fun fuzzyScore(query: String, text: String): Int {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 1
        val t = text.lowercase()
        val exactIdx = t.indexOf(q)
        if (exactIdx == 0) return 100
        if (exactIdx > 0) return 70 - minOf(30, exactIdx)
        var qi = 0
        var score = 0
        var streak = 0
        var ti = 0
        while (ti < t.length && qi < q.length) {
            if (t[ti] == q[qi]) {
                qi += 1
                streak += 1
                score += 2 + streak
            } else {
                streak = 0
            }
            ti += 1
        }
        return if (qi == q.length) score else 0
    }

    fun filter(items: List<CommandPaletteItem>, query: String, limit: Int = 60): List<CommandPaletteItem> {
        val q = query.trim()
        if (q.isEmpty()) return items.take(limit)
        return items
            .mapNotNull { item ->
                val hay = "${item.label} ${item.category} ${item.keywords}"
                val s = fuzzyScore(q, hay)
                if (s > 0) item to s else null
            }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }
}

/**
 * Native Jetpack Compose port of Playground `CommandPaletteModal.tsx` (`Ctrl+K` / `Cmd+K`).
 */
@Composable
internal fun GlassCommandPaletteDialog(
    palette: BetaPalette,
    items: List<CommandPaletteItem>,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var activeIdx by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    val filtered = remember(items, query) {
        CommandPaletteFuzzyScorer.filter(items, query)
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    LaunchedEffect(query) {
        activeIdx = 0
    }
    LaunchedEffect(activeIdx, filtered.size) {
        if (activeIdx in filtered.indices) {
            listState.animateScrollToItem(activeIdx)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 340.dp, max = 540.dp)
                .heightIn(max = 520.dp)
                .clip(shape)
                .background(
                    UiBrush.verticalGradient(
                        listOf(palette.violet.copy(alpha = 0.95f), Color(0xF20A0D14)),
                    ),
                )
                .border(1.2.dp, palette.stroke, shape)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Escape -> {
                            onDismiss()
                            true
                        }
                        Key.DirectionDown -> {
                            if (filtered.isNotEmpty()) {
                                activeIdx = (activeIdx + 1).coerceAtMost(filtered.lastIndex)
                            }
                            true
                        }
                        Key.DirectionUp -> {
                            if (filtered.isNotEmpty()) {
                                activeIdx = (activeIdx - 1).coerceAtLeast(0)
                            }
                            true
                        }
                        Key.Enter, Key.NumPadEnter -> {
                            val chosen = filtered.getOrNull(activeIdx)
                            if (chosen != null) {
                                onDismiss()
                                chosen.execute()
                            }
                            true
                        }
                        else -> false
                    }
                },
        ) {
            // Search input header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "⌘",
                    color = palette.accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search tools, brushes, fills, effects, themes, timeline…",
                            color = palette.dim.copy(alpha = 0.7f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        cursorBrush = SolidColor(palette.accent),
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x1FFFFFFF))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text("ESC", color = palette.dim, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.10f)),
            )

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No matching commands for “$query”",
                        color = palette.dim,
                        fontSize = 12.sp,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    itemsIndexed(filtered, key = { _, item -> item.id }) { idx, item ->
                        val selected = idx == activeIdx
                        val rowShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(
                                    if (selected) palette.accent.copy(alpha = 0.24f) else Color.Transparent,
                                )
                                .clickable {
                                    onDismiss()
                                    item.execute()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(item.accentHex)),
                                )
                                Text(
                                    text = item.label,
                                    color = if (selected) Color.White else Color(0xFFE2E8F0),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = item.category,
                                        color = palette.dim,
                                        fontSize = 9.5.sp,
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (item.shortcut != null) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0x88000000))
                                            .border(0.8.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = item.shortcut,
                                            color = palette.blush,
                                            fontSize = 9.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                }
                                if (selected) {
                                    Text("↵", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x55000000))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "↑↓ Navigate · Enter Run · Esc Close",
                    color = palette.dim,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "${filtered.size} commands",
                    color = palette.dim,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
