package com.codelinecore.forgesentinel.crewroster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Section 0: Forge Sentinel Design System & Semantic Palette for FS Calendar & CrewRoster.
 */
object CrewRosterTheme {
    val BgObsidian = Color(0xFF0B0D10)
    val CardSurface = Color(0xFF12161C)
    val CardBorder = Color(0xFF1E242E)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)

    val SentinelCyan = Color(0xFF06B6D4)
    val ForgeAmber = Color(0xFFF59E0B)
    val EmeraldPulse = Color(0xFF10B981)
    val CrimsonSignal = Color(0xFFEF4444)
    val SlateMuted = Color(0xFF64748B)

    val MonoBadgeStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        fontFeatureSettings = "tnum"
    )

    val MonoClockStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        fontFeatureSettings = "tnum"
    )
}
