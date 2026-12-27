/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.news

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel

@Composable
internal fun ViewNewsLoadingState(modifier: Modifier = Modifier) {
    ZeroStatePanel(
        title = stringResource(R.string.news_loading),
        iconRes = R.drawable.newspaper,
        kind = ZeroStateKind.Loading,
        modifier = modifier,
    )
}

@Composable
internal fun ViewNewsErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ZeroStatePanel(
        title = stringResource(R.string.news_error_title),
        iconRes = R.drawable.error,
        message = stringResource(R.string.news_error_desc),
        detail = message,
        kind = ZeroStateKind.Error,
        action = ZeroStateAction(stringResource(R.string.news_retry), onClick = onRetry),
        modifier = modifier,
    )
}
