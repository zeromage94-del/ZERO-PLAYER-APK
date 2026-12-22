package re.muwmix.yuma.ui.menu

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewMenuItem
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.utils.makeTimeString
import re.muwmix.yuma.viewmodels.SpotifyVersionTarget
import re.muwmix.yuma.viewmodels.YoutubeVersionViewModel

/** A faixa do Spotify que está tocando agora, ou null se a música atual não veio do Spotify. */
@Composable
internal fun rememberSpotifyVersionTarget(): SpotifyVersionTarget? {
    val database = LocalDatabase.current
    val media = LocalPlayerConnection.current?.mediaMetadata?.collectAsStateWithLifecycle()?.value ?: return null
    val ownId = remember(media.id, media.spotifyTrackId) { LikeSourceResolver.extractCleanSpotifyId(media.spotifyTrackId ?: media.id.takeIf(SpotifyPlaceholders::isPlaceholder)) }
    val storedId by remember(media.id, ownId) {
        if (ownId != null) flowOf(ownId) else database.spotifyMatchByYouTubeId(media.id).map { it?.spotifyId }
    }.collectAsStateWithLifecycle(initialValue = ownId)
    val spotifyId = storedId ?: return null
    return remember(spotifyId, media) { SpotifyVersionTarget(spotifyId, media.title, media.artists.joinToString { it.name }) }
}

/**
 * "A música do YouTube não é a certa": lista as versões que o YouTube Music tem e aceita um link colado.
 * [onChosen] recebe a versão escolhida (null quando a escolha volta para o app) e o id que tocava antes.
 */
@Composable
internal fun YoutubeVersionMenuContent(
    target: SpotifyVersionTarget,
    onChosen: (song: SongItem?, previousId: String?) -> Unit,
    viewModel: YoutubeVersionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(target.spotifyId) { viewModel.open(target) }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text(
            text = stringResource(R.string.youtube_version_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
        )
        Text(
            text = stringResource(R.string.youtube_version_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
        )
        OutlinedTextField(
            value = state.searchText,
            onValueChange = viewModel::onSearchTextChange,
            singleLine = true,
            isError = state.badLink,
            label = { Text(stringResource(R.string.youtube_version_search)) },
            supportingText = if (state.badLink) ({ Text(stringResource(R.string.youtube_version_bad_link)) }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { viewModel.search() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))

        MenuSurfaceSection {
            val rows = state.songs.size + 1
            NewMenuItem(
                headlineContent = { Text(stringResource(R.string.qobuz_version_automatic)) },
                supportingContent = { Text(stringResource(R.string.youtube_version_automatic_desc)) },
                leadingContent = { Icon(painterResource(R.drawable.auto_awesome), contentDescription = null) },
                trailingContent = if (!state.manual) ({ ChosenIcon() }) else null,
                onClick = { viewModel.choose(null) { onChosen(null, it) } },
                index = 0,
                count = rows,
            )
            state.songs.forEachIndexed { index, song ->
                NewMenuItem(
                    headlineContent = { Text(song.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(song.versionSummary(stringResource(R.string.youtube_version_video))) },
                    leadingContent = {
                        AsyncImage(
                            model = song.thumbnail,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp).clip(RoundedCornerShape(4.dp)),
                        )
                    },
                    trailingContent = if (state.manual && song.id == state.currentId) ({ ChosenIcon() }) else null,
                    onClick = { viewModel.choose(song) { onChosen(song, it) } },
                    index = index + 1,
                    count = rows,
                )
            }
        }

        if (state.loading) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
        } else if (state.songs.isEmpty() && !state.badLink) {
            Text(
                text = stringResource(if (state.failed) R.string.youtube_version_failed else R.string.qobuz_version_none),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(24.dp),
            )
        }
    }
}

@Composable
private fun ChosenIcon() {
    Icon(
        painter = painterResource(R.drawable.done),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
    )
}

/** "Phoenix · Bankrupt! · 4:05", com "Vídeo" quando não é a gravação do álbum. */
internal fun SongItem.versionSummary(videoLabel: String): String =
    listOfNotNull(
        artists.joinToString { it.name }.takeIf { it.isNotBlank() },
        album?.name?.takeIf { it.isNotBlank() } ?: videoLabel,
        duration?.takeIf { it > 0 }?.let { makeTimeString(it * 1000L) },
    ).joinToString(" · ")
