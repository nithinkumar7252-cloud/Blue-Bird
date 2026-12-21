package com.bluebird.drone.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object DroneColors {
    val Background = Color(0xFF0B0F14)
    val Surface = Color(0xFF131A22)
    val SurfaceElevated = Color(0xFF1B2430)
    val Border = Color(0xFF283444)
    val TextPrimary = Color(0xFFE6EDF3)
    val TextMuted = Color(0xFF8B9AB0)

    val Accent = Color(0xFF38BDF8)
    val ArmedGreen = Color(0xFF22C55E)
    val DisarmAmber = Color(0xFFF59E0B)
    val KillRed = Color(0xFFEF4444)
    val KillRedDark = Color(0xFF991B1B)
    val FailsafeBg = Color(0xFF3B0D10)
    val WarningBg = Color(0xFF332308)
}

private val BlueBirdColorScheme = darkColorScheme(
    primary = DroneColors.Accent,
    onPrimary = DroneColors.Background,
    secondary = DroneColors.ArmedGreen,
    error = DroneColors.KillRed,
    background = DroneColors.Background,
    surface = DroneColors.Surface,
    surfaceVariant = DroneColors.SurfaceElevated,
    onBackground = DroneColors.TextPrimary,
    onSurface = DroneColors.TextPrimary,
    onSurfaceVariant = DroneColors.TextMuted,
    outline = DroneColors.Border
)

@Composable
fun BlueBirdDroneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BlueBirdColorScheme,
        content = content
    )
}
