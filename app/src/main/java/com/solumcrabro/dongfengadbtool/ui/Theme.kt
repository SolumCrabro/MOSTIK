package com.solumcrabro.dongfengadbtool.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ok = Color(0xFF69F0AE)
val Warn = Color(0xFFFFD54F)
val Bad = Color(0xFFFF6E6E)
val Muted = Color(0xFF8A96A3)

private val colors = darkColorScheme(
    primary = Color(0xFF64B5F6),
    onPrimary = Color(0xFF00213A),
    primaryContainer = Color(0xFF0D47A1),
    onPrimaryContainer = Color(0xFFD6E8FF),
    secondary = Color(0xFF64FFDA),
    onSecondary = Color(0xFF00382C),
    secondaryContainer = Color(0xFF1E3A36),
    onSecondaryContainer = Color(0xFFB9F6E8),
    background = Color(0xFF101418),
    onBackground = Color(0xFFE2E6EA),
    surface = Color(0xFF101418),
    onSurface = Color(0xFFE2E6EA),
    surfaceVariant = Color(0xFF1C2229),
    onSurfaceVariant = Color(0xFFB8C2CC),
    surfaceContainer = Color(0xFF181D23),
    surfaceContainerHigh = Color(0xFF1F252C),
    error = Bad,
)

@Composable
fun AdbToolTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
