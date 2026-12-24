package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * White paper on a pale desk, blue-black ink, pencil grey and one blue pen. The interface has no other colours,
 * so the only colourful things on the screen are the ones the user wrote.
 */
internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF2356D8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4EBFB),
    onPrimaryContainer = Color(0xFF173C9A),
    secondary = Color(0xFF20242F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF1F2F5),
    onSecondaryContainer = Color(0xFF20242F),
    tertiary = Color(0xFF2E7D54),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0F1E8),
    onTertiaryContainer = Color(0xFF14432B),
    background = Color(0xFFF0F1F4),
    onBackground = Color(0xFF20242F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF20242F),
    surfaceVariant = Color(0xFFF1F2F5),
    onSurfaceVariant = Color(0xFF616776),
    surfaceTint = Color(0xFFFFFFFF),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE6E8EC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFECEEF2),
    outline = Color(0xFF9AA0AC),
    outlineVariant = Color(0xFFE3E6EB),
    inverseSurface = Color(0xFF2A2E39),
    inverseOnSurface = Color(0xFFF7F8FA),
    inversePrimary = Color(0xFFA9C2FF),
    error = Color(0xFFBF2F37),
    onError = Color.White,
    errorContainer = Color(0xFFFBE9E9),
    onErrorContainer = Color(0xFF7E1B21),
)

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF8FB0FF),
    onPrimary = Color(0xFF101A33),
    primaryContainer = Color(0xFF2C3A5C),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFFECEDEF),
    onSecondary = Color(0xFF1B1D22),
    secondaryContainer = Color(0xFF2F3239),
    onSecondaryContainer = Color(0xFFECEDEF),
    tertiary = Color(0xFF7CCBA1),
    onTertiary = Color(0xFF0D2E1D),
    tertiaryContainer = Color(0xFF214334),
    onTertiaryContainer = Color(0xFFD5F2E3),
    background = Color(0xFF111215),
    onBackground = Color(0xFFECEDEF),
    surface = Color(0xFF232529),
    onSurface = Color(0xFFECEDEF),
    surfaceVariant = Color(0xFF2F3239),
    onSurfaceVariant = Color(0xFFA3A9B5),
    surfaceTint = Color(0xFF232529),
    surfaceBright = Color(0xFF33363D),
    surfaceDim = Color(0xFF111215),
    surfaceContainerLowest = Color(0xFF0D0E10),
    surfaceContainerLow = Color(0xFF1B1D21),
    surfaceContainer = Color(0xFF292B30),
    surfaceContainerHigh = Color(0xFF292B30),
    surfaceContainerHighest = Color(0xFF393C44),
    outline = Color(0xFF757B87),
    outlineVariant = Color(0xFF363941),
    inverseSurface = Color(0xFFECEDEF),
    inverseOnSurface = Color(0xFF20242F),
    inversePrimary = Color(0xFF2356D8),
    error = Color(0xFFFF9C9C),
    onError = Color(0xFF4A1015),
    errorContainer = Color(0xFF4B292C),
    onErrorContainer = Color(0xFFFFDADA),
)

/** Ink colours offered with the pen. Stored with each stroke, so they never change with the theme. */
val PenColorSwatches: List<Int> = listOf(
    0xFF20242F, 0xFF2356D8, 0xFFC8323A, 0xFF23805A, 0xFF6B4BB8, 0xFFC4691F,
).map { it.toInt() }

val HighlighterColorSwatches: List<Int> = listOf(
    0x66FDE047, 0x6686EFAC, 0x6693C5FD, 0x66F9A8D4, 0x66FDBA74, 0x66C4B5FD,
)
