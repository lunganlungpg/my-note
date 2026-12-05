package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val StudioLightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = CobaltOnContainer,
    secondary = SlateInkSecondary,
    onSecondary = Color.White,
    secondaryContainer = StudioSurfaceVariant,
    onSecondaryContainer = SlateInk,
    tertiary = EmeraldSuccess,
    onTertiary = Color.White,
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = SlateInk,
    background = StudioPaper,
    onBackground = SlateInk,
    surface = StudioSurface,
    onSurface = SlateInk,
    surfaceVariant = StudioSurfaceVariant,
    onSurfaceVariant = SlateInkSecondary,
    outline = StudioBorder,
    outlineVariant = StudioGridLine,
    error = TargetRed,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = ErrorOnContainer,
)

@Composable
fun LiveMathsNoteTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = StudioLightColorScheme,
        typography = Typography,
        content = content,
    )
}
