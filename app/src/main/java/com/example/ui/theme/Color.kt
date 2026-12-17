package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Light Palette (Default — Editorial Black & White)
val WordlyLightBg = Color(0xFFFFFFFF)
val WordlyLightSurface = Color(0xFFFAFAFA)
val WordlyLightSurfaceVariant = Color(0xFFF4F4F5)
val WordlyLightOutline = Color(0xFFE4E4E7)
val WordlyLightTextPrimary = Color(0xFF09090B)
val WordlyLightTextSecondary = Color(0xFF52525B)

// Dark Palette (Optional via Settings)
val WordlyDarkBg = Color(0xFF09090B)
val WordlyDarkSurface = Color(0xFF111114)
val WordlyDarkSurfaceVariant = Color(0xFF18181B)
val WordlyDarkOutline = Color(0xFF27272A)
val WordlyDarkTextPrimary = Color(0xFFFAFAFA)
val WordlyDarkTextSecondary = Color(0xFFA1A1AA)

// Brand Signature & Semantic Accents
val WordlyBlack = Color(0xFF09090B)
val WordlyWhite = Color(0xFFFFFFFF)
val WordlyPurple = Color(0xFF8B5CF6)
val WordlyViolet = Color(0xFF7C3AED)
val WordlyPink = Color(0xFFEC4899)
val WordlyCyan = Color(0xFF22D3EE)
val WordlyEmerald = Color(0xFF10B981)
val WordlyAmber = Color(0xFFF59E0B)
val WordlyError = Color(0xFFEF4444)

enum class VoiceGradientPreset(
    val id: String,
    val label: String,
    val colors: List<Color>,
) {
    PURPLE_PINK(
        id = "purple_pink",
        label = "Purple Pink",
        colors = listOf(Color(0xFF7C3AED), Color(0xFFA855F7), Color(0xFFEC4899)),
    ),
    AURORA(
        id = "aurora",
        label = "Aurora",
        colors = listOf(Color(0xFF22D3EE), Color(0xFF8B5CF6), Color(0xFFEC4899)),
    ),
    SOLAR_FLARE(
        id = "solar_flare",
        label = "Solar Flare",
        colors = listOf(Color(0xFFF59E0B), Color(0xFFF43F5E), Color(0xFFD946EF)),
    ),
    EMERALD_PULSE(
        id = "emerald_pulse",
        label = "Emerald Pulse",
        colors = listOf(Color(0xFF34D399), Color(0xFF14B8A6), Color(0xFF38BDF8)),
    ),
    MONOCHROME_MIST(
        id = "monochrome_mist",
        label = "Monochrome",
        colors = listOf(Color(0xFF18181B), Color(0xFF52525B), Color(0xFFA1A1AA)),
    );

    companion object {
        fun fromId(id: String?): VoiceGradientPreset =
            entries.firstOrNull { it.id == id } ?: PURPLE_PINK
    }
}
