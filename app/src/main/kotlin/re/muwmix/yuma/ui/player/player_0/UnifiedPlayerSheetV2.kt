/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import re.muwmix.yuma.constants.EnableHapticFeedbackKey
import re.muwmix.yuma.playback.audio.AudioSignalPathState
import re.muwmix.yuma.ui.component.HighFrameRateWhile
import re.muwmix.yuma.ui.component.LikeBurstOverlay
import re.muwmix.yuma.ui.component.LikeBurstState
import re.muwmix.yuma.ui.player.host.MiniPlayerDropState
import re.muwmix.yuma.ui.player.host.PlayerDockGeometry
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.player.player_0.sett.PlayerMenuScreen
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.PlayerSheetState
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.state.QueueUiState
import re.muwmix.yuma.ui.state.UpdateState
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.utils.rememberPreference

@OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)
@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun UnifiedPlayerSheetV2(
    state: PlayerUiState,
    queueState: QueueUiState = QueueUiState(),
    updateState: UpdateState = UpdateState.NoUpdate,
    onAction: (PlayerAction) -> Unit,
    onCloseLyricsClick: () -> Unit,
    onSearchLyricsClick: () -> Unit,
    onSeek: (Float) -> Unit,
    onBackgroundStyleChanged: (Boolean) -> Unit,
    onImmersiveChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    onSeekStarted: () -> Unit,
    playbackProgress: StateFlow<Long>,
    bottomBarHeight: Dp = 0.dp,
    useRail: Boolean = false,
    hazeState: HazeState? = null,
    pureBlack: Boolean = false,
    blurRadius: Float = SettingsDimensions.BlurRadiusDefault,
    onExpansionFractionChanged: (Float) -> Unit = {},
    onLyricsClick: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onCloseQueueClick: () -> Unit = {},
    dropState: MiniPlayerDropState = MiniPlayerDropState.Default,
    audioSignalPath: StateFlow<AudioSignalPathState>,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val (hapticFeedbackEnabled) = rememberPreference(EnableHapticFeedbackKey, true)

    var isLyricsMenuVisible by remember { mutableStateOf(false) }
    var isSaveQueueVisible by remember { mutableStateOf(false) }
    var showSettingsMenu by remember { mutableStateOf(false) }
    var showSignalPathOverlay by remember { mutableStateOf(false) }
    var menuInitialScreen by remember { mutableStateOf(PlayerMenuScreen.SETTINGS) }
    val likeBurstState = remember { LikeBurstState() }
    val carousel = rememberSongCarousel(
        queueState = queueState,
        playerUiState = state,
        onAction = onAction,
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            // O trilho de abas já fica depois do recorte da câmera: a folga não pode contar duas vezes.
            .then(
                if (useRail) {
                    Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                } else {
                    Modifier
                }
            )
    ) {
        val collapsedHorizontalInset = remember(maxWidth, useRail) {
            PlayerDockGeometry.collapsedHorizontalInset(
                availableWidth = maxWidth,
                useRail = useRail,
            )
        }

        val motionScope = rememberPlayerSheetMotionScope(
            state = state,
            maxHeight = maxHeight,
            maxWidth = maxWidth,
            bottomBarHeight = bottomBarHeight,
            useRail = useRail,
            collapsedHorizontalInset = collapsedHorizontalInset,
            density = density,
            onExpansionFractionChanged = onExpansionFractionChanged,
            onCloseLyricsClick = onCloseLyricsClick,
            onOpenQueue = onOpenQueue,
            onCloseQueueClick = onCloseQueueClick,
        )

        LaunchedEffect(motionScope.currentSheetState) {
            if (motionScope.currentSheetState == PlayerSheetState.COLLAPSED) {
                showSignalPathOverlay = false
            }
        }

        val gestures = PlayerSheetGestures(
            motionScope = motionScope,
            state = state,
            onAction = onAction,
            onCloseLyricsClick = onCloseLyricsClick,
            view = view,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
        )

        val pillShape = rememberPlayerSheetPillShape(
            density = density,
            expansionFraction = motionScope.expansionFraction,
            skin = LocalZeroSkin.current,
        )
        val miniHazeStyle = rememberMiniHazeStyle(blurRadius = blurRadius)
        val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
        // Deitado, a capa que cobre a tela toda ficaria atrás dos controles: vale a capa ao lado.
        val isWide = isWidePlayer()
        val layerState = remember(state, isWide) { if (isWide) state.copy(isImmersiveEnabled = false) else state }
        val coverMorphState = rememberCoverMorphState(
            isImmersive = { layerState.isImmersiveEnabled },
            expansionFraction = { motionScope.expansionFraction.value },
            collapsedYProvider = remember(motionScope, dropState, density) {
                { motionScope.collapsedY + with(density) { dropState.slideOffset.toPx() } }
            },
            collapsedHorizontalInsetPx = with(density) { collapsedHorizontalInset.toPx() },
            screenWidthPx = motionScope.screenWidthPx,
            screenHeightPx = motionScope.screenHeightPx,
            statusBarTopPx = statusBarTopPx,
        )

        HighFrameRateWhile(
            inMotion = { motionScope.isInMotion },
            modifier = Modifier.fillMaxSize(),
        ) {
            PlayerSheetScaffold(
                sheetVisualState = motionScope.sheetVisualState,
                currentSheetState = motionScope.currentSheetState,
                expansionFraction = motionScope.expansionFraction,
                offsetAnimatable = motionScope.offsetAnimatable,
                visualOvershootScaleY = motionScope.visualOvershootScaleY,
                miniDismissGestureHandler = gestures.miniDismissGestureHandler,
                dragHandler = gestures.dragHandler,
                screenHeightPx = motionScope.screenHeightPx,
                screenWidthPx = motionScope.screenWidthPx,
                density = density,
                pillShape = pillShape,
                backdropModifier = Modifier
                    .playerSheetBackdrop(
                        hazeState = hazeState,
                        hazeStyle = miniHazeStyle,
                        playerColor = if (pureBlack || LocalZeroSkin.current == ZeroSkin.ECLIPSE) Color.Black else Color(state.gradientColor),
                        expansionFractionProvider = { motionScope.expansionFraction.value },
                        inMotionProvider = { motionScope.isInMotion },
                    )
                    .playerSheetGlassBorder(
                        expansionFractionProvider = { motionScope.expansionFraction.value },
                        density = density,
                        skin = LocalZeroSkin.current,
                        outline = MaterialTheme.colorScheme.outlineVariant,
                    ),
                dropState = dropState,
                content = {
                    // Sem hazeSource adicional no player raiz: evita realocar RenderNode offscreen (~18 MB GPU)
                    // e evita crash de detach/reattach do Haze durante a animação de saída do AudioSignalPathOverlay.
                    Box {
                        CompositionLocalProvider(
                            LocalSongCarousel provides carousel,
                            LocalCoverMorphState provides coverMorphState,
                        ) {
                            UnifiedPlayerSheetLayers(
                                state = layerState,
                                queueState = queueState,
                                updateState = updateState,
                                likeBurst = likeBurstState,
                                miniHorizontalInset = collapsedHorizontalInset,
                                expansionFractionProvider = { motionScope.expansionFraction.value },
                                lyricsFractionProvider = motionScope.lyricsFractionProvider,
                                queueFractionProvider = motionScope.queueFractionProvider,
                                isPreparingLyricsProvider = motionScope.isPreparingLyricsProvider,
                                isPreparingQueueProvider = motionScope.isPreparingQueueProvider,
                                playbackProgress = playbackProgress,
                                fullPlayerVisualState = motionScope.fullPlayerVisualState,
                                onAction = onAction,
                                onCloseLyricsClick = onCloseLyricsClick,
                                onCloseQueueClick = motionScope.handleCloseQueue,
                                onSaveQueueClick = { isSaveQueueVisible = true },
                                onOpenQueue = motionScope.handleOpenQueue,
                                onMoreLyricsClick = { isLyricsMenuVisible = true },
                                onSearchLyricsClick = onSearchLyricsClick,
                                onCollapseClick = { motionScope.collapse() },
                                onExpandClick = { motionScope.expand() },
                                onSeek = onSeek,
                                onSeekStarted = onSeekStarted,
                                onImmersiveChanged = onImmersiveChanged,
                                onOpenSettingsMenu = { screen ->
                                    menuInitialScreen = screen
                                    showSettingsMenu = true
                                },
                                dragHandler = gestures.dragHandler,
                                onBadgeClick = { showSignalPathOverlay = !showSignalPathOverlay },
                            )
                        }

                        LikeBurstOverlay(state = likeBurstState)
                    }
                }
            )

            CoverMorphLayer(
                state = layerState,
                morphState = coverMorphState,
            )
        }

        PlayerSheetDialogs(
            state = state,
            queueState = queueState,
            updateState = updateState,
            onAction = onAction,
            onBackgroundStyleChanged = onBackgroundStyleChanged,
            onImmersiveChanged = onImmersiveChanged,
            isLyricsMenuVisible = isLyricsMenuVisible,
            onDismissLyricsMenu = { isLyricsMenuVisible = false },
            isSaveQueueVisible = isSaveQueueVisible,
            onDismissSaveQueue = { isSaveQueueVisible = false },
            showSettingsMenu = showSettingsMenu,
            menuInitialScreen = menuInitialScreen,
            onDismissSettingsMenu = { showSettingsMenu = false }
        )

        // Só acompanha o caminho do sinal com o painel aberto; ao fechar, o último valor fica até ele sumir.
        val signalPath by remember(audioSignalPath, showSignalPathOverlay) {
            if (showSignalPathOverlay) audioSignalPath else MutableStateFlow(audioSignalPath.value)
        }.collectAsStateWithLifecycle()
        AudioSignalPathOverlay(
            visible = showSignalPathOverlay,
            signalPath = signalPath,
            accentColor = Color(state.vibrantColor),
            hazeState = null,
            blurEnabled = false,
            blurRadius = blurRadius,
            onDismiss = { showSignalPathOverlay = false },
        )
    }
}
