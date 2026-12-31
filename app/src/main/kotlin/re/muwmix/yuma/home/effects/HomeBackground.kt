package re.muwmix.yuma.home.effects

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import re.muwmix.yuma.constants.HomeBackgroundStyle
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.skin.ScrollPause
import re.muwmix.yuma.ui.skin.SkinBackdrop
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.utils.LocalAppContentObscured

data class HomeBackgroundSettings(
    val style: HomeBackgroundStyle = HomeBackgroundStyle.OFF,
    val parallaxEnabled: Boolean = true,
    val parallaxSensitivity: Float = 0.6f,
    val brightness: Float = 1f,
)

val LocalHomeBackgroundStyle = compositionLocalOf { HomeBackgroundSettings() }

@Composable
fun ScreenBackground(
    modifier: Modifier = Modifier,
    isVisible: Boolean = true,
    isHome: Boolean = false,
    isSplash: Boolean = false,
    scrollPause: ScrollPause = remember { ScrollPause() },
) {
    val homeBackground = LocalHomeBackgroundStyle.current
    val isObscured by LocalAppContentObscured.current

    if (!isVisible) return

    // Os outros temas trazem o próprio fundo. No Zero, quem escolheu um fundo do Início fica com ele.
    val skin = LocalZeroSkin.current
    if (skin != null && (skin != ZeroSkin.ZERO || homeBackground.style == HomeBackgroundStyle.OFF)) {
        val isPlaying = LocalPlayerConnection.current?.isPlaying?.collectAsStateWithLifecycle()?.value == true
        SkinBackdrop(
            skin = skin,
            isPlaying = isPlaying,
            isHome = isHome && !isSplash,
            isSplash = isSplash,
            isObscured = isObscured,
            scrollPause = scrollPause,
            modifier = modifier,
        )
        return
    }

    if (homeBackground.style == HomeBackgroundStyle.OFF || isSplash) return

    Box(
        modifier = modifier
            .clipToBounds()
            .drawWithContent {
                    drawContent()
            }
    ) {
        when (homeBackground.style) {
            HomeBackgroundStyle.MESH -> {
                MeshBackground(
                    parallaxEnabled = homeBackground.parallaxEnabled,
                    parallaxSensitivity = homeBackground.parallaxSensitivity,
                    brightness = homeBackground.brightness,
                    isVisible = !isObscured,
                )
            }
            else -> {
                HomePremiumBackground(
                    blobColor = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(430.dp)
                        .align(Alignment.TopCenter),
                )
            }
        }
    }
}