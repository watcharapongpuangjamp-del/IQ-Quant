package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val TerminalDarkColorScheme = darkColorScheme(
    primary = AiCyan,
    onPrimary = ObsidianCanvas,
    primaryContainer = AiCyanDim,
    onPrimaryContainer = AiCyan,
    secondary = CallEmerald,
    onSecondary = ObsidianCanvas,
    secondaryContainer = CallEmeraldDim,
    onSecondaryContainer = CallEmerald,
    tertiary = AmberPractice,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = AmberPracticeDim,
    onTertiaryContainer = AmberPractice,
    error = PutCrimson,
    onError = TextPrimary,
    errorContainer = PutCrimsonDim,
    onErrorContainer = PutCrimson,
    background = ObsidianCanvas,
    onBackground = TextPrimary,
    surface = TerminalSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedCard,
    onSurfaceVariant = TextSecondary,
    outline = SubtleBorder,
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = TerminalDarkColorScheme,
        typography = Typography,
        content = content,
    )
}
