package com.jyotipriyo.brahmastra.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0B0F19)
val SurfaceCard = Color(0xFF131B2E)
val AgniGold = Color(0xFFF59E0B)
val AgniGoldLight = Color(0xFFFBBF24)
val CyberCyan = Color(0xFF38BDF8)
val ShieldEmerald = Color(0xFF10B981)
val AlertRed = Color(0xFFEF4444)
val TextPrimary = Color(0xFFF8FAFC)
val TextMuted = Color(0xFF94A3B8)

private val BrahmastraColorScheme = darkColorScheme(
    primary = AgniGold,
    onPrimary = ObsidianBg,
    secondary = CyberCyan,
    onSecondary = ObsidianBg,
    tertiary = ShieldEmerald,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    error = AlertRed
)

@Composable
fun BrahmastraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BrahmastraColorScheme,
        content = content
    )
}
