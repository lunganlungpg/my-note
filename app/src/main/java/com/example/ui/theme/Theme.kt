package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.model.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FD),
    onPrimaryContainer = Color(0xFF12307A),
    secondary = Color(0xFF475569),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6E9F0),
    onSecondaryContainer = Color(0xFF1F2937),
    tertiary = Color(0xFF1B7F4B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD6F2E1),
    onTertiaryContainer = Color(0xFF0B3D23),
    background = Color(0xFFF5F4F0),
    onBackground = Color(0xFF1B1D22),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1D22),
    surfaceVariant = Color(0xFFEFEEEA),
    onSurfaceVariant = Color(0xFF555B66),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAF9F6),
    surfaceContainer = Color(0xFFF5F4F0),
    surfaceContainerHigh = Color(0xFFF0EFEB),
    surfaceContainerHighest = Color(0xFFEAE9E4),
    outline = Color(0xFF8A909B),
    outlineVariant = Color(0xFFDDDDD7),
    error = Color(0xFFC62828),
    onError = Color.White,
    errorContainer = Color(0xFFFCE1DF),
    onErrorContainer = Color(0xFF7A1512),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    onPrimary = Color(0xFF0B2559),
    primaryContainer = Color(0xFF233E75),
    onPrimaryContainer = Color(0xFFDCE6FD),
    secondary = Color(0xFFB4BCC9),
    onSecondary = Color(0xFF1F2530),
    secondaryContainer = Color(0xFF333A46),
    onSecondaryContainer = Color(0xFFE1E5EC),
    tertiary = Color(0xFF81C995),
    onTertiary = Color(0xFF0B3D23),
    tertiaryContainer = Color(0xFF1D4A31),
    onTertiaryContainer = Color(0xFFD6F2E1),
    background = Color(0xFF101216),
    onBackground = Color(0xFFE6E8EC),
    surface = Color(0xFF1B1E24),
    onSurface = Color(0xFFE6E8EC),
    surfaceVariant = Color(0xFF282C34),
    onSurfaceVariant = Color(0xFFABB3C0),
    surfaceContainerLowest = Color(0xFF0C0E11),
    surfaceContainerLow = Color(0xFF16191E),
    surfaceContainer = Color(0xFF1B1E24),
    surfaceContainerHigh = Color(0xFF242830),
    surfaceContainerHighest = Color(0xFF2E333C),
    outline = Color(0xFF7C8593),
    outlineVariant = Color(0xFF343A44),
    error = Color(0xFFF28B82),
    onError = Color(0xFF5C1512),
    errorContainer = Color(0xFF5B211E),
    onErrorContainer = Color(0xFFFCE1DF),
)

/** True while the app is drawn in its dark colours. */
val LocalIsDark = staticCompositionLocalOf { false }

@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun LiveMathsNoteTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = isDarkTheme(themeMode)
    CompositionLocalProvider(LocalIsDark provides dark) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = Typography, content = content)
    }
}
