/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.lyrics_0

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.MarqueeText
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.player.player_0.PlayerOverlayTitle
import re.muwmix.yuma.ui.player.player_0.PlayerOverlayTopBar
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerToolbarButton
import re.muwmix.yuma.ui.player.player_0.buttons.ToolbarButtonSize
import re.muwmix.yuma.ui.player.player_0.isWidePlayer
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.ZeroRadius

private val CoverSize = 40.dp

/** Barra de cima das letras: fechar, a música que toca e as opções da letra. */
@Composable
internal fun LyricsHeader(
    state: PlayerUiState,
    animateProgressProvider: () -> Float,
    onCloseClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    isVisible: Boolean = true
) {
    PlayerOverlayTopBar(
        progressProvider = animateProgressProvider,
        onCloseClick = onCloseClick,
        modifier = modifier,
    ) {
        if (isWidePlayer()) PlayerOverlayTitle(stringResource(R.string.lyrics)) else Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ToolbarButtonSize + 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val coverModifier = Modifier
                .size(CoverSize)
                .clip(RoundedCornerShape(ZeroRadius.Small))
            if (state.coverUrl.isNotEmpty()) {
                AsyncImage(
                    model = state.coverUrl,
                    contentDescription = null,
                    modifier = coverModifier,
                    contentScale = ContentScale.Crop
                )
            } else {
                Image(
                    painter = painterResource(id = state.placeholderResId),
                    contentDescription = null,
                    modifier = coverModifier,
                    contentScale = ContentScale.Crop
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                MarqueeText(
                    text = state.title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        color = PlayerColors.Text,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                    modifier = Modifier,
                    isVisible = isVisible
                )
                MarqueeText(
                    text = state.artist,
                    style = MaterialTheme.typography.bodySmall.copy(color = PlayerColors.TextSecondary),
                    maxLines = 1,
                    modifier = Modifier,
                    isVisible = isVisible
                )
            }
        }

        PlayerToolbarButton(
            iconRes = R.drawable.ic_more,
            contentDescription = stringResource(R.string.lyrics_options),
            enabled = true,
            onClick = onMoreClick,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}
