package com.jyotipriyo.brahmastra

import androidx.compose.ui.graphics.Color

enum class AppThemePreset(
    val title: String,
    val subtitle: String,
    val bg: Color,
    val surface: Color,
    val accent: Color,
    val accentSoft: Color,
    val textPrimary: Color,
    val textSecondary: Color
) {
    OBSIDIAN_GOLD(
        title = "Obsidian Gold",
        subtitle = "Classic Brahmastra signature",
        bg = Color(0xFF0A0E17),
        surface = Color(0xFF131B2B),
        accent = Color(0xFFF59E0B),
        accentSoft = Color(0x26F59E0B),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFF94A3B8)
    ),
    STEALTH_AMOLED(
        title = "Stealth Pure AMOLED",
        subtitle = "True pitch-black battery saver",
        bg = Color(0xFF000000),
        surface = Color(0xFF0F1115),
        accent = Color(0xFF38BDF8),
        accentSoft = Color(0x2638BDF8),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF8E95A2)
    ),
    CYBER_MIDNIGHT(
        title = "Cyber Midnight",
        subtitle = "Deep navy with electric emerald",
        bg = Color(0xFF071318),
        surface = Color(0xFF0E2129),
        accent = Color(0xFF10B981),
        accentSoft = Color(0x2610B981),
        textPrimary = Color(0xFFECFDF5),
        textSecondary = Color(0xFF7FA6B0)
    ),
    CRIMSON_ASTRA(
        title = "Crimson Astra",
        subtitle = "Bold obsidian with ruby glow",
        bg = Color(0xFF12090C),
        surface = Color(0xFF1F1116),
        accent = Color(0xFFF43F5E),
        accentSoft = Color(0x26F43F5E),
        textPrimary = Color(0xFFFFF1F2),
        textSecondary = Color(0xFFB58C95)
    ),
    MINIMAL_SLATE(
        title = "Minimal Slate",
        subtitle = "Clean matte grey & soft silver",
        bg = Color(0xFF121417),
        surface = Color(0xFF1E2228),
        accent = Color(0xFFA78BFA),
        accentSoft = Color(0x26A78BFA),
        textPrimary = Color(0xFFF3F4F6),
        textSecondary = Color(0xFF9CA3AF)
    )
}
