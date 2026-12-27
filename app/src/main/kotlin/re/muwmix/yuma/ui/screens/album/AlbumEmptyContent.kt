/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.album

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel

@Composable
internal fun AlbumEmptyContent(
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    ZeroStatePanel(
        title = stringResource(R.string.empty_album),
        iconRes = R.drawable.album,
        message = stringResource(R.string.empty_album_desc),
        modifier = modifier.padding(top = topPadding),
    )
}

@Composable
internal fun AlbumErrorContent(
    isNotFound: Boolean,
    topPadding: Dp,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ZeroStatePanel(
        title = stringResource(if (isNotFound) R.string.album_not_found else R.string.state_error_title),
        iconRes = R.drawable.error,
        message = stringResource(if (isNotFound) R.string.album_not_found_desc else R.string.state_error_hint),
        kind = ZeroStateKind.Error,
        action = ZeroStateAction(stringResource(R.string.retry), onClick = onRetry),
        modifier = modifier.padding(top = topPadding),
    )
}
