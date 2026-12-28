/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu

import android.content.res.Configuration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.ui.component.YouTubeListItem
import re.muwmix.yuma.ui.menu.youtube.artist.YouTubeArtistMenuActionGrid
import re.muwmix.yuma.ui.menu.youtube.artist.YouTubeArtistMenuOptions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeArtistMenu(
    artist: ArtistItem,
    onDismiss: () -> Unit,
) {
    LocalPlayerConnection.current ?: return
    val database = LocalDatabase.current
    val libraryArtist by database.artist(artist.id).collectAsStateWithLifecycle(initialValue = null)

    YouTubeListItem(
        item = artist,
        modifier = Modifier.alignMenuHeader(),
        trailingContent = {},
    )

    Spacer(modifier = Modifier.height(16.dp))

    val configuration = LocalConfiguration.current
    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    LazyColumn(
        userScrollEnabled = true,
        contentPadding =
            PaddingValues(
                start = 0.dp,
                top = 0.dp,
                end = 0.dp,
                bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding(),
            ),
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
        }

        item {
            YouTubeArtistMenuActionGrid(
                artist = artist,
                onDismiss = onDismiss,
            )
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }

        item {
            YouTubeArtistMenuOptions(
                artist = artist,
                libraryArtist = libraryArtist,
                onDismiss = onDismiss,
            )
        }
    }
}
