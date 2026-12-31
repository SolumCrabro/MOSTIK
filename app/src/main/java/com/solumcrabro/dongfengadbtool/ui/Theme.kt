package com.solumcrabro.dongfengadbtool.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0E1420)
val DeepBg = Color(0xFF111A2C)
val NavBg = Color(0xFF141D30)
val CardBg = Color(0xFF19243A)
val BtnBg = Color(0xFF22304C)
val BtnBorder = Color(0xFF3A4A6B)
val TextPrimary = Color(0xFFEEF2FA)
val Muted = Color(0xFF9AA8C2)
val Ok = Color(0xFF5EE0A0)
val Warn = Color(0xFFFFB547)
val Bad = Color(0xFFFF8A80)

enum class AccentPreset(
    val id: String,
    val label: String,
    val accent: Color,
    val container: Color,
) {
    Amber("amber", "Янтарь", Color(0xFFFFB547), Color(0xFF3A3222)),
    Sky("sky", "Небо", Color(0xFF5EB8FF), Color(0xFF1D324A)),
    Mint("mint", "Мята", Color(0xFF5EE0A0), Color(0xFF1B3932)),
    Violet("violet", "Сирень", Color(0xFFB39DFF), Color(0xFF2D274A)),
    Coral("coral", "Коралл", Color(0xFFFF8A80), Color(0xFF3E242B)),
    Silver("silver", "Сталь", Color(0xFFCBD6EA), Color(0xFF2A3548));

    companion object {
        fun fromId(id: String?): AccentPreset = entries.firstOrNull { it.id == id } ?: Amber
    }
}

private fun schemeFor(preset: AccentPreset) = darkColorScheme(
    primary = preset.accent,
    onPrimary = Bg,
    primaryContainer = preset.container,
    onPrimaryContainer = preset.accent,
    secondary = preset.accent,
    onSecondary = Bg,
    secondaryContainer = BtnBg,
    onSecondaryContainer = TextPrimary,
    background = Bg,
    onBackground = TextPrimary,
    surface = Bg,
    onSurface = TextPrimary,
    surfaceVariant = DeepBg,
    onSurfaceVariant = Muted,
    surfaceContainerLowest = DeepBg,
    surfaceContainerLow = NavBg,
    surfaceContainer = CardBg,
    surfaceContainerHigh = CardBg,
    surfaceContainerHighest = BtnBg,
    outline = BtnBorder,
    outlineVariant = BtnBorder,
    error = Bad,
    onError = Bg,
)

@Composable
fun AdbToolTheme(accent: AccentPreset = AccentPreset.Amber, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = schemeFor(accent), content = content)
}
