package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.example.R

/** Nunito: its strokes have round ends, like a pen's. Maths symbols were added in the same style, see tools/fonts.py. */
val Nunito = FontFamily(
    Font(R.font.nunito_medium, FontWeight.Medium),
    Font(R.font.nunito_semibold, FontWeight.SemiBold),
    Font(R.font.nunito_bold, FontWeight.Bold),
    Font(R.font.nunito_extrabold, FontWeight.ExtraBold),
)

val Handwritten = FontFamily(Font(R.font.caveat, FontWeight.Normal))

val JetBrainsMono = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))

private fun style(size: TextUnit, line: TextUnit, weight: FontWeight, spacing: TextUnit = 0.sp) =
    TextStyle(fontFamily = Nunito, fontWeight = weight, fontSize = size, lineHeight = line, letterSpacing = spacing)

val AppTypography = Typography(
    displayLarge = style(56.sp, 62.sp, FontWeight.Bold, (-1).sp),
    // The calculator's result
    displayMedium = style(44.sp, 50.sp, FontWeight.Bold, (-0.8).sp),
    displaySmall = style(34.sp, 40.sp, FontWeight.Bold, (-0.6).sp),
    // Names of screens
    headlineLarge = style(31.sp, 37.sp, FontWeight.ExtraBold, (-0.5).sp),
    headlineMedium = style(25.sp, 31.sp, FontWeight.ExtraBold, (-0.3).sp),
    // Dialogs and panels
    headlineSmall = style(20.sp, 26.sp, FontWeight.ExtraBold, (-0.2).sp),
    titleLarge = style(19.sp, 25.sp, FontWeight.Bold),
    // Rows in lists and settings
    titleMedium = style(16.sp, 21.sp, FontWeight.SemiBold),
    titleSmall = style(15.sp, 20.sp, FontWeight.Bold),
    bodyLarge = style(16.sp, 23.sp, FontWeight.Medium),
    bodyMedium = style(14.sp, 19.sp, FontWeight.Medium),
    bodySmall = style(13.sp, 17.sp, FontWeight.Medium),
    labelLarge = style(15.sp, 20.sp, FontWeight.Bold),
    labelMedium = style(12.5.sp, 16.sp, FontWeight.SemiBold),
    labelSmall = style(12.sp, 15.sp, FontWeight.SemiBold),
)
