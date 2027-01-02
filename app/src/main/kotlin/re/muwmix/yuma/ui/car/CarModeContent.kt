/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.car

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.car.CarAudioProfile
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.ui.component.PlayPauseMorphIcon
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.component.quality.ZeroQualityBadge
import re.muwmix.yuma.ui.component.quality.audioQualityOf
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.player.player_0.playerCoverSize
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.utils.bounceClick
import re.muwmix.yuma.utils.makeTimeString
import kotlin.math.abs
import re.muwmix.yuma.ui.theme.zeroShape
import androidx.compose.ui.graphics.Shape

private val CardShape: Shape @Composable get() = zeroShape(ZeroRadius.Large)
private const val HINT_VISIBLE_MS = 8_000L
private const val PRESSED_SCALE = 0.92f

/** Tamanhos do modo carro: os alvos são grandes em pé e encolhem só o preciso para caber deitado. */
private class CarSizes(
    val header: Dp,
    val skip: Dp,
    val play: Dp,
    val tile: Dp,
    val tileIcon: Dp,
    val titleSp: Int,
    val titleLines: Int,
) {
    companion object {
        val Portrait = CarSizes(header = 56.dp, skip = 96.dp, play = 116.dp, tile = 88.dp, tileIcon = 30.dp, titleSp = 28, titleLines = 2)
        val Landscape = CarSizes(header = 52.dp, skip = 80.dp, play = 88.dp, tile = 66.dp, tileIcon = 26.dp, titleSp = 24, titleLines = 1)
        val ShortLandscape = CarSizes(header = 48.dp, skip = 64.dp, play = 68.dp, tile = 56.dp, tileIcon = 22.dp, titleSp = 20, titleLines = 1)
    }
}

@Composable
internal fun CarModeScreen(
    playerConnection: PlayerConnection,
    wakeWord: String,
    handsFreeEnabled: Boolean,
    wakeListening: Boolean,
    nightMode: String,
    isNightActive: Boolean,
    activeCarProfile: CarAudioProfile?,
    voiceStatus: String?,
    showPlaylists: Boolean,
    onToggleHandsFree: () -> Unit,
    onCycleNightMode: () -> Unit,
    onCycleCarProfile: () -> Unit,
    onTogglePlaylists: () -> Unit,
    onSelectPlaylist: (playlistId: String, title: String) -> Unit,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    onLongPressCover: () -> Unit,
    onVoice: () -> Unit,
) {
    // A dica some depois de lida: em cima da capa o tempo todo ela só atrapalhava.
    var isHintVisible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(HINT_VISIBLE_MS)
        isHintVisible = false
    }

    Box(modifier = Modifier.fillMaxSize().background(PlayerColors.Base)) {
        if (showPlaylists) {
            val quickPlaylists by remember(playerConnection) {
                playerConnection.database.playlistsByUpdatedDateAsc()
            }.collectAsStateWithLifecycle(initialValue = emptyList())
            BackHandler(onBack = onTogglePlaylists)
            CarQuickPlaylists(
                playlists = quickPlaylists.asReversed().take(8),
                onSelect = onSelectPlaylist,
                onDismiss = onTogglePlaylists,
            )
        } else {
            BoxWithConstraints(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                val isLandscape = maxWidth > maxHeight
                val sizes =
                    when {
                        !isLandscape -> CarSizes.Portrait
                        maxHeight < 316.dp -> CarSizes.ShortLandscape
                        else -> CarSizes.Landscape
                    }
                val cover: @Composable (Modifier) -> Unit = { modifier ->
                    CarCover(playerConnection, isHintVisible, onSwipeNext, onSwipePrevious, onLongPressCover, onVoice, modifier)
                }
                val header: @Composable () -> Unit = {
                    CarHeader(
                        wakeWord = wakeWord,
                        handsFreeEnabled = handsFreeEnabled,
                        wakeListening = wakeListening,
                        nightMode = nightMode,
                        isNightActive = isNightActive,
                        voiceStatus = voiceStatus,
                        size = sizes.header,
                        onToggleHandsFree = onToggleHandsFree,
                        onCycleNightMode = onCycleNightMode,
                    )
                }
                val controls: @Composable () -> Unit = {
                    CarTrackInfo(playerConnection, sizes, onSwipeNext, onSwipePrevious)
                    CarProgress(playerConnection)
                    CarTransport(playerConnection, sizes)
                    CarTiles(playerConnection, activeCarProfile, sizes, onVoice, onTogglePlaylists, onCycleCarProfile)
                }

                if (isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        cover(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true))
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            header()
                            controls()
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        header()
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            cover(Modifier.aspectRatio(1f))
                        }
                        controls()
                    }
                }
            }
        }

        // Modo Noturno OLED: atenua o brilho visual à noite (automático 19h–06h ou manual).
        if (isNightActive) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.36f)),
            )
        }
    }
}

/** Sair, o aviso de voz (que também liga e desliga a escuta) e o modo noturno. A altura não muda quando um aviso aparece. */
@Composable
private fun CarHeader(
    wakeWord: String,
    handsFreeEnabled: Boolean,
    wakeListening: Boolean,
    nightMode: String,
    isNightActive: Boolean,
    voiceStatus: String?,
    size: Dp,
    onToggleHandsFree: () -> Unit,
    onCycleNightMode: () -> Unit,
) {
    val hasNotice = !voiceStatus.isNullOrBlank()
    val isListening = handsFreeEnabled || wakeListening
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarSquareButton(R.drawable.close, stringResource(R.string.car_mode_close), size, onClick = CarMode::close)
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .bounceClick(pressedScale = 0.97f, onClick = onToggleHandsFree)
                    .height(size)
                    .clip(CardShape)
                    .background(carCardColor(active = hasNotice))
                    .padding(horizontal = 16.dp)
                    .semantics {
                        role = Role.Button
                        liveRegion = LiveRegionMode.Polite
                    },
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.mic),
                contentDescription = null,
                tint = if (isListening) PlayerColors.accent else PlayerColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text =
                    if (!voiceStatus.isNullOrBlank()) {
                        voiceStatus
                    } else {
                        stringResource(if (handsFreeEnabled) R.string.car_voice_chip_on else R.string.car_voice_chip_off, wakeWord)
                    },
                color = if (hasNotice || isListening) PlayerColors.Text else PlayerColors.TextSecondary,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CarSquareButton(
            icon = R.drawable.dark_mode,
            label =
                stringResource(
                    when (nightMode) {
                        NIGHT_MODE_ON -> R.string.car_night_chip_on
                        NIGHT_MODE_OFF -> R.string.car_night_chip_off
                        else -> R.string.car_night_chip_auto
                    },
                ),
            size = size,
            active = isNightActive,
            onClick = onCycleNightMode,
        )
    }
}

/**
 * Capa gigante interativa com handler unificado (zero conflito entre deslizar, tocar e segurar):
 * deslizar esq/dir = próxima/anterior, segurar = curtir, tocar = abrir Google Voz.
 */
@Composable
private fun CarCover(
    playerConnection: PlayerConnection,
    isHintVisible: Boolean,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    onLongPress: () -> Unit,
    onVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val metadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val currentSong by playerConnection.currentSong.collectAsStateWithLifecycle(initialValue = null)
    val artwork: Any? =
        metadata?.thumbnailUrl
            ?: currentSong?.song?.thumbnailUrl
            ?: playerConnection.player.currentMediaItem?.mediaMetadata?.artworkUri

    val swipeThresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val longPressTimeoutMs = LocalViewConfiguration.current.longPressTimeoutMillis
    val animationsDisabled = LocalAnimationsDisabled.current
    val dragScope = rememberCoroutineScope()
    val dragOffset = remember { Animatable(0f) }

    val latestSwipeNext by rememberUpdatedState(onSwipeNext)
    val latestSwipePrevious by rememberUpdatedState(onSwipePrevious)
    val latestLongPress by rememberUpdatedState(onLongPress)
    val latestVoice by rememberUpdatedState(onVoice)
    val nextLabel = stringResource(R.string.car_voice_feedback_next)
    val previousLabel = stringResource(R.string.car_voice_feedback_previous)
    val likeLabel = stringResource(if (currentSong?.song?.liked == true) R.string.action_remove_like else R.string.action_like)

    Box(
        modifier =
            modifier
                // Os gestos da capa não existem para quem usa o leitor de tela: aqui viram ações com nome.
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick {
                        latestVoice()
                        true
                    }
                    customActions =
                        listOf(
                            CustomAccessibilityAction(nextLabel) { latestSwipeNext(); true },
                            CustomAccessibilityAction(previousLabel) { latestSwipePrevious(); true },
                            CustomAccessibilityAction(likeLabel) { latestLongPress(); true },
                        )
                }
                .graphicsLayer { translationX = dragOffset.value }
                .clip(CardShape)
                .background(PlayerColors.Palette.surface3)
                .pointerInput(swipeThresholdPx, touchSlop, longPressTimeoutMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downTimeMs = System.currentTimeMillis()
                        var totalDx = 0f
                        var totalDy = 0f
                        var isDraggingHorizontally = false
                        var longPressTriggered = false
                        while (true) {
                            val remainingLongPress = (downTimeMs + longPressTimeoutMs) - System.currentTimeMillis()
                            val event =
                                if (!isDraggingHorizontally && !longPressTriggered && remainingLongPress > 0L) {
                                    withTimeoutOrNull(remainingLongPress) { awaitPointerEvent() }
                                } else {
                                    awaitPointerEvent()
                                }
                            if (event == null) {
                                if (abs(totalDx) < touchSlop && abs(totalDy) < touchSlop) {
                                    longPressTriggered = true
                                    latestLongPress()
                                }
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                if (isDraggingHorizontally) {
                                    if (totalDx <= -swipeThresholdPx) {
                                        latestSwipeNext()
                                    } else if (totalDx >= swipeThresholdPx) {
                                        latestSwipePrevious()
                                    }
                                } else if (!longPressTriggered) {
                                    val heldMs = System.currentTimeMillis() - downTimeMs
                                    if (heldMs >= longPressTimeoutMs && abs(totalDx) < touchSlop && abs(totalDy) < touchSlop) {
                                        latestLongPress()
                                    } else if (abs(totalDx) < touchSlop * 2f && abs(totalDy) < touchSlop * 2f) {
                                        latestVoice()
                                    }
                                }
                                dragScope.launch {
                                    if (animationsDisabled) {
                                        dragOffset.snapTo(0f)
                                    } else {
                                        dragOffset.animateTo(
                                            targetValue = 0f,
                                            animationSpec =
                                                spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMediumLow,
                                                ),
                                        )
                                    }
                                }
                                break
                            }
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y
                            if (!isDraggingHorizontally && abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 0.7f) {
                                isDraggingHorizontally = true
                            }
                            if (isDraggingHorizontally) {
                                change.consume()
                                val clamped = (totalDx * 0.45f).coerceIn(-swipeThresholdPx * 1.6f, swipeThresholdPx * 1.6f)
                                dragScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    dragOffset.snapTo(clamped)
                                }
                            }
                        }
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        // Fica por baixo: só aparece enquanto a capa não chega, ou quando a música não tem capa.
        Icon(
            painter = painterResource(R.drawable.music_note),
            contentDescription = null,
            tint = PlayerColors.TextSecondary,
            modifier = Modifier.size(72.dp),
        )
        AsyncImage(
            model =
                remember(artwork, context) {
                    ImageRequest.Builder(context).data(artwork).playerCoverSize(context).build()
                },
            contentDescription = stringResource(R.string.voice_search),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(
            visible = isHintVisible,
            exit = if (animationsDisabled) ExitTransition.None else fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Text(
                text = stringResource(R.string.car_gesture_hint),
                color = PlayerColors.Text,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                        .padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 14.dp),
            )
        }
    }
}

/** Nome da música, artista, formato real do áudio e curtir. Deslizar o texto também troca de música. */
@Composable
private fun CarTrackInfo(
    playerConnection: PlayerConnection,
    sizes: CarSizes,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
) {
    val metadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val currentSong by playerConnection.currentSong.collectAsStateWithLifecycle(initialValue = null)
    val signalPath by playerConnection.audioSignalPath.collectAsStateWithLifecycle()
    val quality: AudioQuality? = remember(signalPath.source) { audioQualityOf(signalPath.source) }
    val playerMetadata = playerConnection.player.currentMediaItem?.mediaMetadata
    val title =
        metadata?.title?.takeIf(String::isNotBlank)
            ?: currentSong?.song?.title?.takeIf(String::isNotBlank)
            ?: playerMetadata?.title?.toString()?.takeIf(String::isNotBlank)
            ?: stringResource(R.string.car_nothing_playing)
    val artist =
        metadata?.artists?.joinToString { it.name }?.takeIf(String::isNotBlank)
            ?: currentSong?.artists?.joinToString { it.name }?.takeIf(String::isNotBlank)
            ?: playerMetadata?.artist?.toString().orEmpty()

    val swipeThresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val latestSwipeNext by rememberUpdatedState(onSwipeNext)
    val latestSwipePrevious by rememberUpdatedState(onSwipePrevious)
    val isLiked = currentSong?.song?.liked == true
    val nextLabel = stringResource(R.string.car_voice_feedback_next)
    val previousLabel = stringResource(R.string.car_voice_feedback_previous)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {
                        customActions =
                            listOf(
                                CustomAccessibilityAction(nextLabel) { latestSwipeNext(); true },
                                CustomAccessibilityAction(previousLabel) { latestSwipePrevious(); true },
                            )
                    }
                    .pointerInput(swipeThresholdPx, touchSlop) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var totalDx = 0f
                            var totalDy = 0f
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (abs(totalDx) >= swipeThresholdPx && abs(totalDx) > abs(totalDy) * 0.7f) {
                                        change.consume()
                                        if (totalDx < 0f) latestSwipeNext() else latestSwipePrevious()
                                    }
                                    break
                                }
                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y
                                if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 0.7f) {
                                    change.consume()
                                }
                            }
                        }
                    },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                color = PlayerColors.Text,
                style =
                    MaterialTheme.typography.headlineMedium.copy(
                        fontSize = sizes.titleSp.sp,
                        lineHeight = (sizes.titleSp * 1.2f).sp,
                    ),
                maxLines = sizes.titleLines,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                quality?.let { ZeroQualityBadge(quality = it, palette = PlayerColors.Palette) }
                Text(
                    text = artist,
                    color = PlayerColors.TextSecondary,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        CarIconButton(
            icon = if (isLiked) R.drawable.favorite else R.drawable.favorite_border,
            label = stringResource(if (isLiked) R.string.action_unlike else R.string.action_like),
            size = 64.dp,
            iconSize = 34.dp,
            tint = if (isLiked) PlayerColors.accent else PlayerColors.TextSecondary,
            onClick = playerConnection::toggleLike,
        )
    }
}

/** Só mostra o andamento: arrastar uma barra fina não é coisa para fazer dirigindo. */
@Composable
private fun CarProgress(playerConnection: PlayerConnection) {
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(playerConnection, isPlaying, mediaMetadata?.id, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val player = playerConnection.player
            durationMs = player.duration.coerceAtLeast(0L)
            positionMs = player.currentPosition.coerceAtLeast(0L)
            if (!isPlaying) return@repeatOnLifecycle
            while (isActive) {
                delay(1_000)
                durationMs = player.duration.coerceAtLeast(0L)
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }
        }
    }
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarTime(positionMs)
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(PlayerColors.Text.copy(alpha = 0.16f)),
        ) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(PlayerColors.accent, CircleShape))
        }
        CarTime(durationMs)
    }
}

@Composable
private fun CarTime(timeMs: Long) {
    Text(
        text = makeTimeString(timeMs),
        color = PlayerColors.TextSecondary,
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        modifier = Modifier.widthIn(min = 34.dp),
    )
}

@Composable
private fun CarTransport(
    playerConnection: PlayerConnection,
    sizes: CarSizes,
) {
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarIconButton(R.drawable.skip_previous, stringResource(R.string.previous_track), sizes.skip, iconSize = sizes.skip * 0.6f) {
            playerConnection.seekToPrevious()
        }
        Box(
            modifier =
                Modifier
                    .bounceClick(pressedScale = PRESSED_SCALE) { playerConnection.player.togglePlayPause() }
                    .size(sizes.play)
                    .clip(CircleShape)
                    .background(PlayerColors.Text)
                    .semantics { role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            PlayPauseMorphIcon(
                isPlaying = isPlaying,
                color = PlayerColors.OnText,
                contentDescription = stringResource(R.string.play_pause),
                modifier = Modifier.size(sizes.play * 0.72f),
            )
        }
        CarIconButton(R.drawable.skip_next, stringResource(R.string.next), sizes.skip, iconSize = sizes.skip * 0.6f) {
            playerConnection.seekToNext()
        }
    }
}

@Composable
private fun CarTiles(
    playerConnection: PlayerConnection,
    activeCarProfile: CarAudioProfile?,
    sizes: CarSizes,
    onVoice: () -> Unit,
    onTogglePlaylists: () -> Unit,
    onCycleCarProfile: () -> Unit,
) {
    val isShuffled by playerConnection.shuffleModeEnabled.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val tile = Modifier.weight(1f)
        CarTile(R.drawable.mic, stringResource(R.string.car_tile_voice), sizes, tile, onClick = onVoice)
        CarTile(R.drawable.queue_music, stringResource(R.string.car_playlists_quick), sizes, tile, onClick = onTogglePlaylists)
        CarTile(R.drawable.shuffle, stringResource(R.string.shuffle), sizes, tile, active = isShuffled) {
            playerConnection.player.shuffleModeEnabled = !isShuffled
        }
        CarTile(
            icon = R.drawable.equalizer,
            label = activeCarProfile?.localizedShortName(LocalResources.current) ?: stringResource(R.string.car_eq_chip_off),
            sizes = sizes,
            modifier = tile,
            active = activeCarProfile != null,
            onClick = onCycleCarProfile,
        )
    }
}

@Composable
private fun CarTile(
    @DrawableRes icon: Int,
    label: String,
    sizes: CarSizes,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            modifier
                .bounceClick(pressedScale = PRESSED_SCALE, onClick = onClick)
                .heightIn(min = sizes.tile)
                .clip(CardShape)
                .background(carCardColor(active))
                .padding(horizontal = 4.dp, vertical = 6.dp)
                .semantics {
                    role = Role.Button
                    selected = active
                },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = if (active) PlayerColors.accent else PlayerColors.Text,
            modifier = Modifier.size(sizes.tileIcon),
        )
        Text(
            text = label,
            color = if (active) PlayerColors.accent else PlayerColors.Text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Botão em cartão do cabeçalho. */
@Composable
private fun CarSquareButton(
    @DrawableRes icon: Int,
    label: String,
    size: Dp,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .bounceClick(pressedScale = PRESSED_SCALE, onClick = onClick)
                .size(size)
                .clip(CardShape)
                .background(carCardColor(active))
                .semantics { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = if (active) PlayerColors.accent else PlayerColors.Text,
            modifier = Modifier.size(26.dp),
        )
    }
}

/** Botão sem fundo, como os do player. */
@Composable
private fun CarIconButton(
    @DrawableRes icon: Int,
    label: String,
    size: Dp,
    iconSize: Dp,
    tint: Color = PlayerColors.Text,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .bounceClick(pressedScale = PRESSED_SCALE, onClick = onClick)
                .size(size)
                .clip(CircleShape)
                .semantics { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun carCardColor(active: Boolean): Color =
    if (active) PlayerColors.accent.copy(alpha = 0.16f) else PlayerColors.Palette.surface2

@Composable
private fun CarQuickPlaylists(
    playlists: List<Playlist>,
    onSelect: (playlistId: String, title: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val downloadsTitle = stringResource(R.string.car_playlists_downloads_flac)
    val bottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .padding(start = 20.dp, end = 20.dp, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.car_playlists_quick),
                color = PlayerColors.Text,
                style = MaterialTheme.typography.headlineLarge,
            )
            CarSquareButton(R.drawable.close, stringResource(R.string.close), size = 56.dp, onClick = onDismiss)
        }
        // Em pé cabe uma coluna; deitado, duas.
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 300.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = bottomInset + 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = QUICK_DOWNLOADS_FLAC_ID) {
                CarPlaylistCard(
                    title = downloadsTitle,
                    subtitle = stringResource(R.string.car_playlists_downloads_desc),
                    coverUrl = null,
                    icon = R.drawable.download,
                    highlighted = true,
                    onClick = { onSelect(QUICK_DOWNLOADS_FLAC_ID, downloadsTitle) },
                )
            }
            items(playlists, key = { it.id }) { playlist ->
                CarPlaylistCard(
                    title = playlist.title,
                    subtitle = pluralStringResource(R.plurals.n_song, playlist.songCount, playlist.songCount),
                    coverUrl = playlist.thumbnails.firstOrNull(),
                    icon = R.drawable.queue_music,
                    highlighted = false,
                    onClick = { onSelect(playlist.id, playlist.title) },
                )
            }
            if (playlists.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.car_playlists_empty),
                        color = PlayerColors.TextSecondary,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CarPlaylistCard(
    title: String,
    subtitle: String,
    coverUrl: String?,
    @DrawableRes icon: Int,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (highlighted) PlayerColors.accent else PlayerColors.Text
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .bounceClick(pressedScale = 0.97f, onClick = onClick)
                .clip(CardShape)
                .background(carCardColor(highlighted))
                .padding(12.dp)
                .semantics { role = Role.Button },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(64.dp)
                    .clip(zeroShape(ZeroRadius.Medium))
                    .background(PlayerColors.Palette.surface4),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
            if (coverUrl != null) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = PlayerColors.Text,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = PlayerColors.TextSecondary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(painterResource(R.drawable.play), contentDescription = null, tint = tint, modifier = Modifier.size(32.dp))
    }
}
