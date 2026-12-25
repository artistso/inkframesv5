package com.inkframe.feature.canvas

import androidx.compose.ui.graphics.Color

internal enum class BetaTheme(
    val displayName: String,
    val shortDesc: String,
    val swatchBar: List<Long>,
) {
    PLUM(
        displayName = "Crimson Plum",
        shortDesc = "Glass Horizon plum · rose specular",
        swatchBar = listOf(0xFF1A001A, 0xFF880057, 0xFFBB0037, 0xFFF7CAC9),
    ),
    BLUE(
        displayName = "Sapphire Horizon",
        shortDesc = "Deep cobalt · ice blue rim",
        swatchBar = listOf(0xFF071032, 0xFF08235F, 0xFF2D75FF, 0xFFBFD7FF),
    ),
    OBSIDIAN_CINEMA(
        displayName = "Obsidian Cinema",
        shortDesc = "Obsidian chrome · matte studio desk",
        swatchBar = listOf(0xFF000000, 0xFF111319, 0xFF38BDF8, 0xFFEE6C66),
    ),
    WARM_GRAPHITE(
        displayName = "Warm Graphite",
        shortDesc = "Charcoal #141210 · amber-bronze",
        swatchBar = listOf(0xFF141210, 0xFF1E1915, 0xFFF59E0B, 0xFFD97706),
    ),
    MIDNIGHT_SLATE(
        displayName = "Midnight Slate",
        shortDesc = "Cool navy #0B1120 · electric sky",
        swatchBar = listOf(0xFF0B1120, 0xFF0F182D, 0xFF38BDF8, 0xFF818CF8),
    ),
    NEUTRAL_PRINT_GREY(
        displayName = "Neutral Print Grey",
        shortDesc = "Proofing #2A2A2D · color-accurate",
        swatchBar = listOf(0xFF2A2A2D, 0xFF333337, 0xFFCBD5E1, 0xFF94A3B8),
    ),
    HIGH_CONTRAST_INK(
        displayName = "High-Contrast Ink",
        shortDesc = "Sharp crisp borders · cyan/white",
        swatchBar = listOf(0xFF000000, 0xFFFFFFFF, 0xFF22D3EE, 0xFF06080C),
    ),
}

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
    BetaTheme.OBSIDIAN_CINEMA -> BetaPalette(
        accent = Color(0xFF38BDF8),
        accentDeep = Color(0xFF111319),
        rose = Color(0xFFEE6C66),
        blush = Color(0xFFF1F5F9),
        violet = Color(0xFF06070B),
        dim = Color(0xFF94A3B8),
        glassFill = Color(0x2238BDF8),
        glassStrong = Color(0x3B38BDF8),
        stroke = Color(0x47FFFFFF),
        rim = Color(0x9938BDF8),
    )
    BetaTheme.WARM_GRAPHITE -> BetaPalette(
        accent = Color(0xFFF59E0B),
        accentDeep = Color(0xFF1E1915),
        rose = Color(0xFFFCD34D),
        blush = Color(0xFFFAF5EE),
        violet = Color(0xFF141210),
        dim = Color(0xFFB8A896),
        glassFill = Color(0x22F59E0B),
        glassStrong = Color(0x38F59E0B),
        stroke = Color(0x52F5C682),
        rim = Color(0x99FFE8C4),
    )
    BetaTheme.MIDNIGHT_SLATE -> BetaPalette(
        accent = Color(0xFF38BDF8),
        accentDeep = Color(0xFF0F182D),
        rose = Color(0xFF818CF8),
        blush = Color(0xFFF0F7FF),
        violet = Color(0xFF0B1120),
        dim = Color(0xFF94B2D4),
        glassFill = Color(0x2438BDF8),
        glassStrong = Color(0x3D38BDF8),
        stroke = Color(0x5960A5FA),
        rim = Color(0xA8BAE6FD),
    )
    BetaTheme.NEUTRAL_PRINT_GREY -> BetaPalette(
        accent = Color(0xFFCBD5E1),
        accentDeep = Color(0xFF333337),
        rose = Color(0xFFE2E8F0),
        blush = Color(0xFFF8FAFC),
        violet = Color(0xFF2A2A2D),
        dim = Color(0xFFD4D7DE),
        glassFill = Color(0x26CBD5E1),
        glassStrong = Color(0x40CBD5E1),
        stroke = Color(0x66E2E8F0),
        rim = Color(0xB3FFFFFF),
    )
    BetaTheme.HIGH_CONTRAST_INK -> BetaPalette(
        accent = Color(0xFF22D3EE),
        accentDeep = Color(0xFF06080C),
        rose = Color(0xFFFFFFFF),
        blush = Color(0xFFFFFFFF),
        violet = Color(0xFF000000),
        dim = Color(0xFFE2E8F0),
        glassFill = Color(0x2E22D3EE),
        glassStrong = Color(0x4A22D3EE),
        stroke = Color(0xD9FFFFFF),
        rim = Color(0xFFFFFFFF),
    )
}

internal val betaSwatches = listOf(
    0xFFBB0037.toInt(), 0xFF008A78.toInt(), 0xFF2D75FF.toInt(),
    0xFFE85D1A.toInt(), 0xFF7B2CBF.toInt(), 0xFF2F2F34.toInt(),
    0xFFC39A18.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(),
)
