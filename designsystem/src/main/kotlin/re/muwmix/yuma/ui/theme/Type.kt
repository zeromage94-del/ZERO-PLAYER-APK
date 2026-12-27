/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.designsystem.R

private fun style(
    fontFamily: FontFamily,
    weight: FontWeight,
    size: Int,
    lineHeight: Int,
) = TextStyle(
    fontFamily = fontFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = 0.sp,
)

/** Escala de `docs/redesign/design-system.md`, seção b.2. 12 sp é o menor texto do app. */
private fun buildTypography(fontFamily: FontFamily) =
    Typography(
        displayLarge = style(fontFamily, FontWeight.Bold, size = 57, lineHeight = 64),
        displayMedium = style(fontFamily, FontWeight.Bold, size = 45, lineHeight = 52),
        displaySmall = style(fontFamily, FontWeight.Bold, size = 36, lineHeight = 44),
        headlineLarge = style(fontFamily, FontWeight.Bold, size = 32, lineHeight = 40),
        headlineMedium = style(fontFamily, FontWeight.Bold, size = 26, lineHeight = 32),
        headlineSmall = style(fontFamily, FontWeight.Bold, size = 24, lineHeight = 30),
        titleLarge = style(fontFamily, FontWeight.Bold, size = 20, lineHeight = 26),
        titleMedium = style(fontFamily, FontWeight.Bold, size = 16, lineHeight = 22),
        titleSmall = style(fontFamily, FontWeight.Bold, size = 14, lineHeight = 20),
        bodyLarge = style(fontFamily, FontWeight.Normal, size = 16, lineHeight = 24),
        bodyMedium = style(fontFamily, FontWeight.Normal, size = 14, lineHeight = 20),
        bodySmall = style(fontFamily, FontWeight.Normal, size = 12, lineHeight = 16),
        labelLarge = style(fontFamily, FontWeight.Bold, size = 14, lineHeight = 20),
        labelMedium = style(fontFamily, FontWeight.Bold, size = 12, lineHeight = 16),
        labelSmall = style(fontFamily, FontWeight.Normal, size = 12, lineHeight = 16),
    )

val AppFontFamily =
    FontFamily(
        Font(R.font.google_sans_regular, FontWeight.Normal),
        Font(R.font.google_sans_bold, FontWeight.Bold),
    )

/** As letras são sempre em negrito, qualquer que seja o peso pedido. */
val LyricsFontFamily = FontFamily(Font(R.font.google_sans_bold))
val AppTypography = buildTypography(AppFontFamily)
val SystemTypography = buildTypography(FontFamily.Default)

fun typographyFor(fontFamily: FontFamily) = buildTypography(fontFamily)
