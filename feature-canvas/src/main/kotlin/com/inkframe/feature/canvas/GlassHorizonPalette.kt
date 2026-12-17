package com.inkframe.feature.canvas

import androidx.compose.ui.graphics.Color

internal enum class BetaTheme { PLUM, BLUE, GRAPHITE }

internal data class BetaPalette(
    val accent: Color,
    val accentDeep: Color,
    val rose: Color,
    val blush: Color,
    val violet: Color,
    val dim: Color,
    val glassFill: Color,
    val glassStrong: Color,
    val stroke: Color,
    val rim: Color,
)

internal fun betaPalette(theme: BetaTheme): BetaPalette = when (theme) {
    BetaTheme.GRAPHITE -> BetaPalette(
        accent = Color(0xFF36786F), accentDeep = Color(0xFF203E3C),
        rose = Color(0xFFC2DDD8), blush = Color(0xFFF0FFFD),
        violet = Color(0xFF1A1C21), dim = Color(0xFFCED2D8),
        glassFill = Color(0x19374049), glassStrong = Color(0x55374049),
        stroke = Color(0x556B797D), rim = Color(0xAAABC3C2),
    )
    BetaTheme.PLUM -> BetaPalette(
        accent = Color(0xFFBB0037),
        accentDeep = Color(0xFF880057),
        rose = Color(0xFFF7CAC9),
        blush = Color(0xFFFFF0F3),
        violet = Color(0xFF1A001A),
        dim = Color(0xFFE8B9C6),
        glassFill = Color(0x1FF7CAC9),
        glassStrong = Color(0x33F7CAC9),
        stroke = Color(0x66F7CAC9),
        rim = Color(0x99FFF0F3),
    )
    BetaTheme.BLUE -> BetaPalette(
        accent = Color(0xFF2D75FF),
        accentDeep = Color(0xFF08235F),
        rose = Color(0xFFBFD7FF),
        blush = Color(0xFFFFF0F3),
        violet = Color(0xFF071032),
        dim = Color(0xFFC8D7F7),
        glassFill = Color(0x1FBFD7FF),
        glassStrong = Color(0x38BFD7FF),
        stroke = Color(0x66BFD7FF),
        rim = Color(0xB9E8F0FF),
    )
}

internal val betaSwatches = listOf(
    0xFFBB0037.toInt(), 0xFF008A78.toInt(), 0xFF2D75FF.toInt(),
    0xFFE85D1A.toInt(), 0xFF7B2CBF.toInt(), 0xFF2F2F34.toInt(),
    0xFFC39A18.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(),
)
