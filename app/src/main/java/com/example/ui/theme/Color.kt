package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/** Named colours used across the app. Each one follows the light or dark theme. */
val StudioPaper: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.background
val StudioSurface: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surface
val StudioSurfaceVariant: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceVariant
val StudioGridLine: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant
val StudioBorder: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant

val SlateInk: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
val SlateInkSecondary: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
val SlateInkMuted: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant

val CobaltPrimary: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val CobaltDark: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val CobaltContainer: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primaryContainer
val CobaltOnContainer: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimaryContainer

val TargetRed: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.error
val ErrorContainerLight: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.errorContainer
val ErrorOnContainer: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onErrorContainer

val EmeraldSuccess: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.tertiary
val EmeraldContainer: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.tertiaryContainer

/** Ink colours offered in the pen menu. Stored with each stroke, so they never change with the theme. */
val PenColorSwatches: List<Int> = listOf(
    0xFF1E293B, 0xFF1D4ED8, 0xFFDC2626, 0xFF047857, 0xFF7C3AED, 0xFFC2410C, 0xFF0E7490, 0xFFBE185D,
).map { it.toInt() }

val HighlighterColorSwatches: List<Int> = listOf(
    0x66FDE047, 0x6693C5FD, 0x6686EFAC, 0x66F9A8D4, 0x66FDBA74, 0x66C4B5FD,
)
