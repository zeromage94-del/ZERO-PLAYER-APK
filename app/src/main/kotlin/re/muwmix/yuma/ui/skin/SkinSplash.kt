package re.muwmix.yuma.ui.skin

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroSkin

@Immutable
internal class SplashColors(
    val stars: Color,
    val glow: Color,
)

/** Cores do Z em estrelas na abertura. A animação e a duração são as mesmas em todos os temas. */
internal fun ZeroSkin.splashColors(palette: ZeroPalette): SplashColors =
    when (this) {
        ZeroSkin.ZERO, ZeroSkin.ECLIPSE -> SplashColors(stars = palette.text, glow = palette.gold)
        ZeroSkin.CONSTELLATION -> SplashColors(stars = Color.White, glow = WarmStar)
        ZeroSkin.OVERCLOCK -> SplashColors(stars = palette.gold, glow = palette.gold)
        ZeroSkin.RECEIVER -> SplashColors(stars = palette.goldStrong, glow = palette.gold)
    }
