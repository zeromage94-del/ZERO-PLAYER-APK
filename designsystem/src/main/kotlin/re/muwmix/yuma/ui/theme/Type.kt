/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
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

/**
 * Título de seção, como "Músicas mais ouvidas". Precisa se separar do nome da música logo abaixo sem depender de cor:
 * a cor de destaque é de quem está tocando.
 */
val Typography.sectionTitle: TextStyle
    get() = titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp)

/** Título de grupo em Configurações e em folhas, onde os itens ficam mais juntos. */
val Typography.groupTitle: TextStyle
    get() = titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp)

/** Nome de música, álbum, artista ou playlist: peso normal, e negrito só no que está tocando. */
fun TextStyle.boldIf(isActive: Boolean): TextStyle = if (isActive) copy(fontWeight = FontWeight.Bold) else this

val AppFontFamily =
    FontFamily(
        Font(R.font.google_sans_regular, FontWeight.Normal),
        Font(R.font.google_sans_bold, FontWeight.Bold),
    )

/** As letras são sempre em negrito, qualquer que seja o peso pedido. */
val LyricsFontFamily = FontFamily(Font(R.font.google_sans_bold))

/**
 * Chakra Petch: títulos, botões, chips, abas e selos de todos os temas. Só existe em negrito e só tem escrita
 * latina, vietnamita e tailandesa; o resto cai na fonte do sistema. Os algarismos têm larguras diferentes, então
 * número que muda usa [tabular].
 */
val TitleFontFamily = FontFamily(Font(R.font.chakra_petch_bold, FontWeight.Bold))
val AppTypography = buildTypography(AppFontFamily).withTitleFamily(TitleFontFamily)
val SystemTypography = buildTypography(FontFamily.Default)

fun typographyFor(fontFamily: FontFamily) = buildTypography(fontFamily)

/** Número que muda na tela, como tempo e porcentagem: fonte do app, com algarismos da mesma largura. */
@Composable
@ReadOnlyComposable
fun TextStyle.tabular(): TextStyle = copy(fontFamily = LocalArchiveTuneFontFamily.current, fontFeatureSettings = "tnum")

/** Troca a fonte dos títulos e dos rótulos curtos. Nome de música, listas e textos continuam na fonte do app. */
private fun Typography.withTitleFamily(fontFamily: FontFamily) =
    copy(
        displayLarge = displayLarge.copy(fontFamily = fontFamily),
        displayMedium = displayMedium.copy(fontFamily = fontFamily),
        displaySmall = displaySmall.copy(fontFamily = fontFamily),
        headlineLarge = headlineLarge.copy(fontFamily = fontFamily),
        headlineMedium = headlineMedium.copy(fontFamily = fontFamily),
        headlineSmall = headlineSmall.copy(fontFamily = fontFamily),
        titleLarge = titleLarge.copy(fontFamily = fontFamily),
        labelLarge = labelLarge.copy(fontFamily = fontFamily),
        labelMedium = labelMedium.copy(fontFamily = fontFamily),
    )
