/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.settings

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.theme.ZeroRadius

/**
 * Single source of truth for every design value used across settings screens.
 * Consumers must read values from here instead of hardcoding them.
 */
object SettingsDimensions {
    // Raio usado pelas telas portadas do Yuma.
    val RadiusL: Dp = ZeroRadius.Large

    val SafeImmersiveMinBottom: Dp = 16.dp
    val FloatingBarBottomSpacing: Dp = 8.dp
    val PlayerControlsHorizontalPadding: Dp = 16.dp
    val PlayerControlsVerticalGap: Dp = 16.dp

    // -- Cards -------------------------------------------------------------
    val CardElevation = 0.dp
    val GroupCardCornerRadius = ZeroRadius.Large
    val BannerCardCornerRadius = ZeroRadius.Medium

    // -- Screen layout -----------------------------------------------------
    val ScreenHorizontalPadding = 16.dp
    val ScreenBottomPadding = 24.dp
    val SectionSpacing = 12.dp

    // -- Row icons ---------------------------------------------------------
    val RowIconSize = 32.dp
    val RowIconInnerSize = 20.dp
    val BannerIconSize = 46.dp
    val BannerIconInnerSize = 24.dp
    val ChevronSize = 18.dp

    // -- Section headers ---------------------------------------------------
    val SectionHeaderBottomPadding = 6.dp
    val SectionHeaderHorizontalPadding = 16.dp

    // -- Segmented groups (settings list) ----------------------------------
    val SegmentedGroupHorizontalPadding = 16.dp
    val SegmentedItemGap = 1.5.dp
    val SegmentGap = SegmentedItemGap
    val SegmentedCornerLarge = ZeroRadius.Large
    val SegmentedCornerSmall = ZeroRadius.Small
    val SegmentedItemMinHeight = 64.dp
    val SegmentedItemPaddingHorizontal = 18.dp
    val SegmentedItemPaddingVertical = 12.dp
    val SegmentedIconBoxSize = 46.dp
    val SegmentedIconSize = 24.dp
    val SegmentedIconSpacing = 16.dp
    val SegmentedBadgeSize = 8.dp
    val SegmentedRowSpacing = 2.dp
    val SegmentedBadgeSpacing = 10.dp
    val SegmentedBadgePaddingH = 8.dp
    val SegmentedBadgePaddingV = 4.dp

    // -- Settings row ------------------------------------------------------
    val RowTextSpacing = 1.dp
    val RowIconSpacing = 14.dp
    val RowChevronSpacing = 4.dp
    val RowChevronAlpha = 0.3f
    val BadgeCornerRadius = ZeroRadius.Small
    val BadgePaddingH = 8.dp
    val BadgePaddingV = 4.dp
    val BadgeSpacing = 6.dp
    val BadgeSize = 8.dp

    // -- Banners & profile header ------------------------------------------
    val BannerContentPadding = 16.dp
    val BannerIconSpacing = 14.dp
    val BannerColumnSpacing = 2.dp
    val BannerButtonPaddingH = 16.dp
    val BannerButtonPaddingV = 8.dp
    val BannerCloseIconSize = 18.dp
    val BannerTextSpacing = 12.dp
    val BannerIconBgAlpha = 0.12f
    val BannerIconBgAlphaSoft = 0.10f
    val BannerSubtitleAlpha = 0.7f
    val BannerVersionAlpha = 0.75f
    val BannerCloseAlpha = 0.7f

    // -- Yuma glass preferences --------------------------------------------
    val GlassCornerRadius = ZeroRadius.Large
    val GlassBorderThickness = 0.dp
    val CoverBorderThickness = 1.dp
    const val CoverBorderAlpha = 0.14f
    const val ExpansionThresholdFraction = 0.15f
    const val FullyExpandedThreshold = 0.95f
    const val GlassBorderTopAlpha = 0.20f
    const val GlassBorderBottomAlpha = 0.04f
    const val BlurRadiusMin = 4f
    const val BlurRadiusMax = 40f
    const val BlurRadiusDefault = 24f
    const val HazeNoiseFactor = 0f
    // 0.18x sob blur Gaussiano de 24 dp é visualmente indistinguível de 0.25x, mas corta ~48% dos pixels e FBOs na GPU em telas QHD+.
    const val HazeQualityFraction = 0.18f
    const val HazePureBlackTintAlpha = 0.65f
    const val HazeDefaultTintAlpha = 0.55f

    /** Mini-player e barra inferior: com menos que isto o rótulo some sobre uma capa clara. */
    const val DockTintAlpha = 0.88f
    val HeaderFadeFeather: Dp = 14.dp

    // -- Bottom Sheet ------------------------------------------------------
    val BottomSheetHorizontalPadding = 16.dp
    val BottomSheetBottomPadding = 20.dp
    val BottomSheetCornerRadius = ZeroRadius.Sheet
    val BottomSheetContentPaddingH = 20.dp
    val BottomSheetContentPaddingTop = 16.dp
    val BottomSheetContentPaddingBottom = 24.dp
    val BottomSheetDragHandleWidth = 40.dp
    val BottomSheetDragHandleHeight = 4.dp
    val BottomSheetDragHandleBottomPadding = 12.dp
    val BottomSheetTitleBottomPadding = 16.dp
    val BottomSheetListMaxHeight = 480.dp
    val BottomSheetOptionPaddingH = 20.dp
    val BottomSheetOptionPaddingV = 14.dp
    val BottomSheetOptionIconSize = 20.dp
    val BottomSheetOptionIconSpacing = 12.dp
    val YumaCategorySpacing = 8.dp
    val YumaRowIconAlpha = 0.8f
    val YumaRowSubtitleAlpha = 0.65f
    val YumaRowDisabledAlpha = 0.5f
    val YumaRowArrowAlpha = 0.3f

    // -- Library (YDS) -------------------------------------------------------
    val LibraryCardRadius = ZeroRadius.Medium
    val LibrarySmallRadius = ZeroRadius.Medium
    val LibraryItemGap = 6.dp

    // -- YumaChip (YDS) ----------------------------------------------------
    val YumaChipHeight = 36.dp
    val YumaChipPaddingH = 14.dp
    val YumaChipIconSpacing = 6.dp
}

object SettingsAnimations {
    // User's Yuma press feedback: slight shrink on press.
    val PressScale = 0.96f
    val PressDampingRatio = 0.6f
    val PressStiffness = Spring.StiffnessMedium

    val ResizeDampingRatio = 0.8f
    val ResizeStiffness = Spring.StiffnessMedium

    @Composable
    fun <T> pressSpring(): FiniteAnimationSpec<T> =
        if (LocalAnimationsDisabled.current) {
            snap()
        } else {
            spring(dampingRatio = PressDampingRatio, stiffness = PressStiffness)
        }

    @Composable
    fun <T> resizeSpring(): FiniteAnimationSpec<T> =
        if (LocalAnimationsDisabled.current) {
            snap()
        } else {
            spring(dampingRatio = ResizeDampingRatio, stiffness = ResizeStiffness)
        }
}
