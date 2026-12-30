package com.noxproject.noxvault.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object NoxColors {
    val Black = Color(0xFF000000)
    val Card = Color(0xFF0A0A0A)
    val Elevated = Color(0xFF121212)
    val Line = Color(0xFF1E1E1E)
    val Text = Color(0xFFE6E6E6)
    val MutedBlue = Color(0xFF6B8EAE)
    val Sage = Color(0xFF7A9E7E)
    val Slate = Color(0xFF8A8D91)
    val Amber = Color(0xFFB5946B)
    val Danger = Color(0xFFC27A7A)
    val Warn = Color(0xFFB5946B)
}

val NoxAccents = listOf(NoxColors.MutedBlue, NoxColors.Sage, NoxColors.Slate, NoxColors.Amber)
val NoxAccentNames = listOf("Muted blue", "Sage", "Slate", "Amber")

@Composable
fun NoxTheme(accentIndex: Int = 0, content: @Composable () -> Unit) {
    val accent = NoxAccents[accentIndex.coerceIn(0, NoxAccents.lastIndex)]
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = NoxColors.Black,
        secondary = NoxColors.Slate,
        onSecondary = NoxColors.Black,
        background = NoxColors.Black,
        onBackground = NoxColors.Text,
        surface = NoxColors.Black,
        onSurface = NoxColors.Text,
        surfaceVariant = NoxColors.Elevated,
        onSurfaceVariant = NoxColors.Slate,
        surfaceContainerLowest = NoxColors.Black,
        surfaceContainerLow = NoxColors.Card,
        surfaceContainer = NoxColors.Card,
        surfaceContainerHigh = NoxColors.Elevated,
        surfaceContainerHighest = NoxColors.Elevated,
        outline = NoxColors.Line,
        outlineVariant = NoxColors.Line,
        error = NoxColors.Danger,
        onError = NoxColors.Black
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
