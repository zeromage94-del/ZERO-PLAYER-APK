/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.roundToInt
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.component.quality.ZeroQualityBadge
import re.muwmix.yuma.ui.component.rememberLargeCoverRequest
import re.muwmix.yuma.ui.component.shimmer.ListItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.screens.collection.CollectionActions
import re.muwmix.yuma.ui.screens.collection.CollectionDownload
import re.muwmix.yuma.ui.screens.collection.LARGE_FONT_SCALE
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.utils.resize
import re.muwmix.yuma.utils.joinByBullet

private val MinPhotoHeight = 200.dp
private val MaxPhotoHeight = 420.dp
private val ActionsMaxWidth = 480.dp
private const val PHOTO_WIDTH_PX = 1080

// Altura sobre largura das fotos do YouTube Music (2048 x 853). Pedir menos que isso faz o servidor cortar pelo meio.
private const val PHOTO_MIN_RATIO = 0.42f
private const val PHOTO_BUTTON_ALPHA = 0.55f
private const val SKELETON_ROWS = 6

/** Altura da foto: quase quadrada no telefone em pé e baixa com a tela deitada, para as músicas aparecerem. */
@Composable
internal fun artistPhotoHeight(): Dp {
    val window = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) {
        minOf(window.width.toDp() * 0.92f, window.height.toDp() * 0.46f).coerceIn(MinPhotoHeight, MaxPhotoHeight)
    }
}

/** Círculo atrás dos ícones enquanto eles estão sobre a foto; some quando a barra fica cheia. */
@Composable
internal fun Modifier.photoButton(scrollProgress: () -> Float): Modifier {
    val base = MaterialTheme.colorScheme.surface
    return drawBehind {
        drawCircle(base, radius = 20.dp.toPx(), alpha = PHOTO_BUTTON_ALPHA * (1f - scrollProgress()))
    }
}

/** Foto larga com o nome, uma linha de dados com "Inscrever-se" e as mesmas três ações das outras coleções. */
@Composable
internal fun ArtistHeader(
    uiState: ArtistUiState,
    photoUrl: String?,
    actions: ArtistActions,
    quality: AudioQuality?,
    download: CollectionDownload?,
    onDownload: () -> Unit,
    onShowLibraryChange: (Boolean) -> Unit,
) {
    Column {
        ArtistPhoto(name = uiState.name ?: stringResource(R.string.unknown_artist), photoUrl = photoUrl)
        Column(Modifier.padding(horizontal = 16.dp)) {
            ArtistFacts(
                metadata = artistMetadata(uiState),
                quality = quality,
                isFollowing = uiState.libraryArtist?.artist?.bookmarkedAt != null,
                onFollow = actions.onFollow,
            )
            Column(Modifier.widthIn(max = ActionsMaxWidth).padding(top = 12.dp)) {
                CollectionActions(actions.onPlay, actions.onShuffle, download, onDownload)
            }
            if (uiState.librarySongs.isNotEmpty() && !uiState.isLocal) {
                ArtistSourceChips(uiState.showsLibrary, onShowLibraryChange)
            }
        }
    }
}

/** A foto termina na cor do fundo, com o nome sobre a parte que já está quase sólida. */
@Composable
private fun ArtistPhoto(
    name: String?,
    photoUrl: String?,
) {
    val base = MaterialTheme.colorScheme.surface
    val height = artistPhotoHeight()
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    Box(
        contentAlignment = Alignment.BottomStart,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        if (photoUrl.isNullOrBlank()) {
            Icon(
                painter = painterResource(R.drawable.artist),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).size(72.dp),
            )
        } else {
            AsyncImage(
                model = rememberLargeCoverRequest(
                    photoUrl.resize(PHOTO_WIDTH_PX, (PHOTO_WIDTH_PX * maxOf(height / width, PHOTO_MIN_RATIO)).roundToInt(), smartCrop = false),
                ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                // Com o aparelho deitado sobra altura: o corte guarda a parte de cima, onde ficam os rostos.
                alignment = BiasAlignment(horizontalBias = 0f, verticalBias = -0.6f),
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Atrás da hora e dos ícones do sistema.
        val barHeight = WindowInsets.systemBars.asPaddingValues().calculateTopPadding() + AppBarHeight
        Spacer(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(barHeight)
                .background(Brush.verticalGradient(listOf(base.copy(alpha = 0.7f), base.copy(alpha = 0f)))),
        )
        Text(
            text = name.orEmpty(),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to base.copy(alpha = 0f),
                        0.6f to base.copy(alpha = 0.75f),
                        1f to base,
                    ),
                ).padding(start = 16.dp, end = 16.dp, top = 88.dp, bottom = 4.dp)
                .semantics { heading() },
        )
    }
}

@Composable
private fun ArtistFacts(
    metadata: String,
    quality: AudioQuality?,
    isFollowing: Boolean,
    onFollow: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val texts: @Composable (Modifier) -> Unit = { modifier ->
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            modifier = modifier,
        ) {
            Text(metadata, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (quality != null) {
                ZeroQualityBadge(
                    quality = quality,
                    palette = if (colors.surface.luminance() > 0.5f) ZeroPalette.Light else ZeroPalette.Dark,
                )
            }
        }
    }
    // Com letra grande os dois lado a lado ficariam espremidos.
    if (LocalDensity.current.fontScale > LARGE_FONT_SCALE) {
        texts(Modifier)
        if (onFollow != null) FollowButton(isFollowing, onFollow)
    } else {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            texts(Modifier.weight(1f))
            if (onFollow != null) FollowButton(isFollowing, onFollow)
        }
    }
}

/** Contorno para se inscrever; dourado e com a marca quando já está inscrito. */
@Composable
private fun FollowButton(
    isFollowing: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (isFollowing) colors.primary else colors.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (isFollowing) colors.primary else colors.onSurface),
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) {
        Icon(
            painter = painterResource(if (isFollowing) R.drawable.done else R.drawable.add),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = stringResource(if (isFollowing) R.string.subscribed else R.string.subscribe),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** Página do YouTube Music ou só o que já está na Biblioteca. */
@Composable
private fun ArtistSourceChips(
    showsLibrary: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        listOf(false to R.string.artist_filter_online, true to R.string.filter_library).forEach { (isLibrary, label) ->
            YumaChip(
                label = stringResource(label),
                selected = isLibrary == showsLibrary,
                onClick = { onChange(isLibrary) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .semantics { selected = isLibrary == showsLibrary },
            )
        }
    }
}

/** Ouvintes por mês e inscritos, um por linha, ou o que há na Biblioteca: "24 músicas • 3 álbuns". */
@Composable
private fun artistMetadata(uiState: ArtistUiState): String {
    if (uiState.isBlocked) return stringResource(R.string.artist_blocked)
    val artist = uiState.artistPage?.artist
    if (uiState.showsLibrary || artist == null) {
        val songs = uiState.librarySongs.size
        val albums = uiState.libraryAlbums.size
        return joinByBullet(
            pluralStringResource(R.plurals.n_song, songs, songs),
            pluralStringResource(R.plurals.n_album, albums, albums).takeIf { albums > 0 },
        )
    }
    // Os números já vêm escritos no idioma do app ("13,7 mi"): não são lidos nem convertidos.
    return listOfNotNull(
        artist.monthlyListenerCountText,
        artist.subscriberCountText?.let { stringResource(R.string.artist_subscriber_count, it) },
    ).joinToString("\n")
}

/** A foto que já se conhece e o lugar do resto enquanto a página carrega. */
@Composable
internal fun ArtistSkeleton(
    name: String?,
    photoUrl: String?,
) {
    val block = MaterialTheme.colorScheme.onSurface
    val label = stringResource(R.string.loading)
    Column {
        ArtistPhoto(name = name, photoUrl = photoUrl)
        ShimmerHost(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { contentDescription = label }
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Spacer(Modifier.size(width = 200.dp, height = 16.dp).background(block, RoundedCornerShape(ZeroRadius.Small)))
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.widthIn(max = ActionsMaxWidth)) {
                Spacer(Modifier.weight(1f).height(48.dp).background(block, CircleShape))
                Spacer(Modifier.weight(1.15f).height(48.dp).background(block, CircleShape))
                Spacer(Modifier.size(48.dp).background(block, CircleShape))
            }
            Spacer(Modifier.height(16.dp))
            repeat(SKELETON_ROWS) { ListItemPlaceHolder(Modifier.offset(x = (-8).dp)) }
        }
    }
}
