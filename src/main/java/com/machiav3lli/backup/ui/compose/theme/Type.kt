package com.machiav3lli.backup.ui.compose.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.machiav3lli.backup.R

/**
 * Solina type system.
 *
 * One family for both scripts: Vazirmatn (SIL OFL 1.1) covers Persian/Arabic
 * and Latin, so a Persian label and a Latin file name share the same vertical
 * rhythm instead of switching between two typefaces mid-sentence.
 *
 * Line heights are deliberately more generous than the Material 3 defaults:
 * Persian ascenders/descenders and stacked marks clip on Roboto's tight
 * metrics, and a 14sp/20sp body felt cramped in the Persian build.
 *
 * Letter spacing is 0 everywhere: Arabic-script text must not be tracked, and
 * tracking Latin glyphs inside a Persian sentence looks broken.
 */
val SolinaFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private fun solinaStyle(
    fontSize: Int,
    lineHeight: Int,
    weight: FontWeight,
): TextStyle = TextStyle(
    fontFamily = SolinaFontFamily,
    fontWeight = weight,
    fontSize = fontSize.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = 0.sp,
)

val SolinaTypography = Typography(
    displayLarge = solinaStyle(57, 68, FontWeight.Normal),
    displayMedium = solinaStyle(45, 56, FontWeight.Normal),
    displaySmall = solinaStyle(36, 46, FontWeight.Normal),

    headlineLarge = solinaStyle(32, 42, FontWeight.SemiBold),
    headlineMedium = solinaStyle(28, 38, FontWeight.SemiBold),
    headlineSmall = solinaStyle(24, 34, FontWeight.SemiBold),

    titleLarge = solinaStyle(22, 32, FontWeight.SemiBold),
    titleMedium = solinaStyle(16, 26, FontWeight.Medium),
    titleSmall = solinaStyle(14, 22, FontWeight.Medium),

    bodyLarge = solinaStyle(16, 28, FontWeight.Normal),
    bodyMedium = solinaStyle(14, 24, FontWeight.Normal),
    bodySmall = solinaStyle(12, 20, FontWeight.Normal),

    labelLarge = solinaStyle(14, 22, FontWeight.Medium),
    labelMedium = solinaStyle(12, 18, FontWeight.Medium),
    labelSmall = solinaStyle(11, 16, FontWeight.Medium),
)
