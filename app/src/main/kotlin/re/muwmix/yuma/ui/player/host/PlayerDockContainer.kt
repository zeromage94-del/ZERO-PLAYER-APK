package re.muwmix.yuma.ui.player.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.constants.FloatingToolbarHorizontalPadding
import re.muwmix.yuma.constants.MiniPlayerBottomSpacing
import re.muwmix.yuma.constants.MiniPlayerHeight
import re.muwmix.yuma.constants.NavigationBarCornerRadius
import re.muwmix.yuma.constants.NavigationBarHeight
import re.muwmix.yuma.constants.NavigationBarMaxWidth
import re.muwmix.yuma.ui.theme.TestThemeWrapper
import re.muwmix.yuma.ui.theme.ThemePreviews
import re.muwmix.yuma.ui.theme.ZeroRadius

@Composable
fun PlayerDockContainer(
    modifier: Modifier = Modifier,
    barHeight: Dp = NavigationBarHeight,
    scrollVisibilityFactor: Float = 1f,
    miniPlayerSlot: @Composable () -> Unit = {},
    barSlot: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier
            .widthIn(max = NavigationBarMaxWidth)
            .fillMaxWidth()
            .padding(horizontal = FloatingToolbarHorizontalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MiniPlayerBottomSpacing),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = barHeight.toPx() * (1f - scrollVisibilityFactor)
                },
        ) {
            miniPlayerSlot()
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight),
        ) {
            barSlot()
        }
    }
}

@ThemePreviews
@Composable
private fun PlayerDockContainerPreview() {
    TestThemeWrapper {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            PlayerDockContainer(
                miniPlayerSlot = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(MiniPlayerHeight)
                            .clip(RoundedCornerShape(ZeroRadius.Large))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "MiniPlayer Pill Slot")
                    }
                },
                barSlot = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(NavigationBarHeight)
                            .clip(RoundedCornerShape(NavigationBarCornerRadius))
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "Navigation Bar Slot")
                    }
                },
            )
        }
    }
}
