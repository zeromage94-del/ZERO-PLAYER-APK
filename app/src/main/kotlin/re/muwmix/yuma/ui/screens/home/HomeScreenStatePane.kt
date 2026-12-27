/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.component.shimmer.GridItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ListItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.component.shimmer.TextPlaceholder
import re.muwmix.yuma.ui.theme.ZeroRadius

@Composable
internal fun HomeStatePane(
    title: String,
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    message: String? = null,
    kind: ZeroStateKind = ZeroStateKind.Empty,
    action: ZeroStateAction? = null,
    secondaryAction: ZeroStateAction? = null,
    header: @Composable () -> Unit = {},
) {
    HomePane(header, modifier) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            ZeroStatePanel(
                title = title,
                iconRes = iconRes,
                message = message,
                kind = kind,
                action = action,
                secondaryAction = secondaryAction,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        }
    }
}

/** O Início enquanto carrega: atalhos, uma fileira de capas e linhas, no lugar onde vão aparecer. */
@Composable
internal fun HomeSkeleton(
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
) {
    HomePane(header, modifier) {
        ShimmerHost(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            repeat(3) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    repeat(2) {
                        Spacer(
                            Modifier
                                .weight(1f)
                                .height(56.dp)
                                .clip(RoundedCornerShape(ZeroRadius.Medium))
                                .background(MaterialTheme.colorScheme.onSurface),
                        )
                    }
                }
            }
            TextPlaceholder(height = 24.dp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
                repeat(2) { GridItemPlaceHolder(modifier = Modifier.weight(1f), fillMaxWidth = true) }
            }
            repeat(3) { ListItemPlaceHolder(Modifier.padding(horizontal = 4.dp)) }
        }
    }
}

@Composable
private fun HomePane(
    header: @Composable () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .fillMaxSize()
                .padding(homeStateInsets()),
    ) {
        header()
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
internal fun homeStateInsets(): PaddingValues = LocalPlayerAwareWindowInsets.current.asPaddingValues()
