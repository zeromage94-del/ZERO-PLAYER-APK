/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.component.shimmer.TextPlaceholder
import re.muwmix.yuma.ui.theme.zeroPillShape

@Composable
internal fun LyricsDisplayView(
    lyrics: String?,
    isSynced: Boolean,
    plainLyrics: PlainLyrics,
    listState: LazyListState,
    selectedLineKeySet: Set<String>,
    textColor: Color,
    normalTextStyle: TextStyle,
    onPlainLineClicked: (String) -> Unit,
    onPlainLinePressed: (String) -> Unit,
    isParsing: Boolean = false,
    yumaDocument: YumaLyricsDocument = YumaLyricsDocument(emptyList()),
    lyricsSessionKey: Any = yumaDocument,
    yumaPositionMsProvider: () -> Long = { 0L },
    yumaStyle: YumaLyricsStyle = YumaLyricsStyle(),
    autoScrollEnabled: Boolean = true,
    onYumaSeek: (Long) -> Unit = {},
    onYumaLineLongPress: ((YumaLyricsLine) -> Unit)? = null,
    bottomOverlayPadding: Dp = 0.dp,
    onRetry: () -> Unit = {},
    onOpenOptions: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier.fillMaxSize().padding(bottom = 12.dp),
    ) {
        when {
            (lyrics == null || isParsing) && lyrics != LYRICS_NOT_FOUND -> {
                ShimmerHost(Modifier.padding(top = 96.dp)) { repeat(6) { TextPlaceholder() } }
            }

            lyrics == LYRICS_NOT_FOUND ||
                (isSynced && yumaDocument.lines.isEmpty()) ||
                (!isSynced && plainLyrics.items.isEmpty()) -> {
                LyricsNotFound(
                    onRetry = onRetry,
                    onOpenOptions = onOpenOptions,
                    modifier = Modifier.padding(bottom = bottomOverlayPadding),
                )
            }

            !isSynced -> {
                PlainLyricsView(
                    lines = plainLyrics,
                    listState = listState,
                    selectedLineKeys = selectedLineKeySet,
                    textColor = textColor,
                    textStyle = normalTextStyle,
                    onLineClicked = onPlainLineClicked,
                    onLinePressed = onPlainLinePressed,
                    // Mesma margem lateral da letra sincronizada, e a lista termina acima dos controles.
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = bottomOverlayPadding),
                )
            }

            else -> {
                YumaKaraokeView(
                    document = yumaDocument,
                    positionMsProvider = yumaPositionMsProvider,
                    sessionKey = lyricsSessionKey,
                    style = yumaStyle,
                    autoScrollEnabled = autoScrollEnabled,
                    resumeAutoscrollLabel = stringResource(R.string.resume_autoscroll),
                    writtenByFormat = stringResource(R.string.written_by),
                    bottomOverlayPadding = bottomOverlayPadding,
                    listState = listState,
                    onSeek = onYumaSeek,
                    onLineLongPress = onYumaLineLongPress,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** Sem letra: diz o que houve e oferece buscar de novo ou trocar a fonte. */
@Composable
private fun LyricsNotFound(
    onRetry: () -> Unit,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(
            painter = painterResource(R.drawable.lyrics),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(bottom = 8.dp)
                .size(72.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                .padding(20.dp),
        )
        Text(
            text = stringResource(R.string.lyrics_not_found),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.lyrics_not_found_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onRetry,
            modifier = Modifier
                .padding(top = 8.dp)
                .heightIn(min = 48.dp),
            shape = zeroPillShape(),
        ) {
            Text(stringResource(R.string.refetch))
        }
        TextButton(onClick = onOpenOptions, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(
                text = stringResource(R.string.lyrics_options),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
