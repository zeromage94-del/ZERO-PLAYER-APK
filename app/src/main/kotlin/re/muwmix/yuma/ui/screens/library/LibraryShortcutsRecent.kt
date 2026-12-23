/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.settings.SettingsDimensions

fun LazyListScope.shortcutsSection(
    likedSongsCount: Int,
    onOpenLiked: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenCache: () -> Unit,
    onOpenLocal: () -> Unit,
) {
    item(key = "shortcuts_grid") {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
                modifier = Modifier.fillMaxWidth(),
            ) {
                ShortcutCard(
                    title = stringResource(R.string.liked_songs),
                    countText = pluralStringResource(R.plurals.n_track, likedSongsCount, likedSongsCount),
                    iconRes = R.drawable.favorite,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    iconColor = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                    transformKey = "playlist-liked",
                    onClick = onOpenLiked,
                )

                ShortcutCard(
                    title = stringResource(R.string.offline_shortcut),
                    countText = stringResource(R.string.downloaded_desc),
                    iconRes = R.drawable.offline,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenDownloads,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
                modifier = Modifier.fillMaxWidth(),
            ) {
                ShortcutCard(
                    title = stringResource(R.string.cached),
                    countText = stringResource(R.string.instant_playback),
                    iconRes = R.drawable.cached,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    iconColor = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f),
                    transformKey = "playlist-cached",
                    onClick = onOpenCache,
                )

                ShortcutCard(
                    title = stringResource(R.string.local_files),
                    countText = stringResource(R.string.on_device),
                    iconRes = R.drawable.snippet_folder,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    iconColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenLocal,
                )
            }
        }
    }
}
