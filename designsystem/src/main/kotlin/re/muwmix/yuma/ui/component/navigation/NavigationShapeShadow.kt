package re.muwmix.yuma.ui.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import re.muwmix.yuma.constants.NavigationBarShadowAlpha
import re.muwmix.yuma.constants.NavigationBarShadowBlur
import re.muwmix.yuma.constants.NavigationBarShadowLayerAlpha

/**
 * Hardware-accelerated RenderNode shadow for the floating navigation bar.
 * Replaces native Paint.setShadowLayer + drawPath (which allocated offscreen BlurMaskFilter masks
 * and caused Slow Issue Draw Commands on 120 Hz scroll frames).
 */
internal fun Modifier.navigationShapeShadow(shape: Shape): Modifier =
    shadow(
        elevation = NavigationBarShadowBlur,
        shape = shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = NavigationBarShadowAlpha),
        spotColor = Color.Black.copy(alpha = NavigationBarShadowLayerAlpha),
    )
