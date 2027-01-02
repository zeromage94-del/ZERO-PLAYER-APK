/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.ui.motion.ZeroLoader
import re.muwmix.yuma.ui.motion.drawLoader
import re.muwmix.yuma.ui.theme.LocalZeroSkin

private val LoaderSize = 26.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressivePullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    val indicatorPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            val skin = LocalZeroSkin.current
            val color = MaterialTheme.colorScheme.primary
            PullToRefreshDefaults.IndicatorBox(
                isRefreshing = isRefreshing,
                state = state,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(indicatorPadding),
            ) {
                if (isRefreshing) {
                    ZeroLoader(Modifier.size(LoaderSize), color)
                } else {
                    // A marca se desenha junto com o dedo e está inteira quando soltar já atualiza.
                    Spacer(
                        Modifier.size(LoaderSize).drawBehind {
                            val pull = state.distanceFraction.coerceIn(0f, 1f)
                            drawLoader(skin, lap = pull, reveal = pull, color = color)
                        },
                    )
                }
            }
        },
        content = content,
    )
}
