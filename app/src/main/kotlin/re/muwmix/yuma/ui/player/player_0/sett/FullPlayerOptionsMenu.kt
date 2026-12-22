package re.muwmix.yuma.ui.player.player_0.sett

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import re.muwmix.yuma.playback.service.reloadQobuzVersion
import re.muwmix.yuma.playback.service.replaceSpotifyVersion
import re.muwmix.yuma.ui.menu.YoutubeVersionMenuContent
import re.muwmix.yuma.ui.menu.rememberSpotifyVersionTarget
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.component.YumaPopupSheet
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.state.UpdateState
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.theme.darkYumaColorScheme
import re.muwmix.yuma.ui.utils.ShowMediaInfoContent

enum class PlayerMenuScreen { SETTINGS, CUSTOMIZATION, SLEEP_TIMER, ABOUT, DETAILS, DOWNLOAD, QOBUZ_VERSION, YOUTUBE_VERSION, KARAOKE }

@Composable
fun FullPlayerOptionsMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    state: PlayerUiState,
    updateState: UpdateState,
    onAction: (PlayerAction) -> Unit,
    onBackgroundStyleChanged: (Boolean) -> Unit,
    onImmersiveChanged: (Boolean) -> Unit,
    onOpenEqualizer: () -> Unit = {},
    onOpenPlaybackSpeed: () -> Unit = {},
    onOpenAddToPlaylist: () -> Unit = {},
    hasArtistId: Boolean = false,
    hasAlbumId: Boolean = false,
    modifier: Modifier = Modifier,
    initialScreen: PlayerMenuScreen = PlayerMenuScreen.SETTINGS
) {
    var currentScreen by remember { mutableStateOf(initialScreen) }

    LaunchedEffect(expanded, initialScreen) {
        if (expanded) {
            currentScreen = initialScreen
        }
    }

    YumaPopupSheet(
        visible = expanded,
        onDismiss = onDismissRequest,
        modifier = modifier,
        containerColor = Color(state.darkMutedColor).copy(alpha = 1f),
        contentColor = Color.White,
        onDismissFinished = {
            currentScreen = initialScreen
        },
    ) {
        BackHandler(enabled = expanded && currentScreen != PlayerMenuScreen.SETTINGS) {
            currentScreen = PlayerMenuScreen.SETTINGS
        }

        val darkScheme = darkColorScheme()
        MaterialTheme(colorScheme = darkScheme) {
            CompositionLocalProvider(
                LocalContentColor provides Color.White,
                LocalYumaColors provides darkYumaColorScheme(darkScheme),
            ) {
                AnimatedContent(
                    targetState = currentScreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    transitionSpec = {
                        if (targetState != PlayerMenuScreen.SETTINGS) {
                            (slideInHorizontally { it } + fadeIn()) togetherWith (slideOutHorizontally { -it } + fadeOut())
                        } else {
                            (slideInHorizontally { -it } + fadeIn()) togetherWith (slideOutHorizontally { it } + fadeOut())
                        }.using(SizeTransform(clip = true))
                    },
                    label = "MenuScreenTransition"
                ) { screen ->
                    when (screen) {
                        PlayerMenuScreen.SETTINGS -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                SettingsMenuContent(
                                    state = state,
                                    updateState = updateState,
                                    onNavigateToAbout = { currentScreen = PlayerMenuScreen.ABOUT },
                                    onNavigateToCustomization = { currentScreen = PlayerMenuScreen.CUSTOMIZATION },
                                    onNavigateToSleepTimer = { currentScreen = PlayerMenuScreen.SLEEP_TIMER },
                                    onNavigateToDetails = { currentScreen = PlayerMenuScreen.DETAILS },
                                    onNavigateToDownload = { currentScreen = PlayerMenuScreen.DOWNLOAD },
                                    onNavigateToQobuzVersion = { currentScreen = PlayerMenuScreen.QOBUZ_VERSION },
                                    onNavigateToYoutubeVersion = { currentScreen = PlayerMenuScreen.YOUTUBE_VERSION },
                                    onNavigateToKaraoke = { currentScreen = PlayerMenuScreen.KARAOKE },
                                    onOpenEqualizer = onOpenEqualizer,
                                    onOpenPlaybackSpeed = onOpenPlaybackSpeed,
                                    onOpenAddToPlaylist = onOpenAddToPlaylist,
                                    onDismissRequest = onDismissRequest,
                                    hasArtistId = hasArtistId,
                                    hasAlbumId = hasAlbumId,
                                    onAction = onAction
                                )
                            }
                        }

                        PlayerMenuScreen.CUSTOMIZATION -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                CustomizationMenuContent(
                                    state = state,
                                    onBackgroundStyleChanged = onBackgroundStyleChanged,
                                    onImmersiveChanged = onImmersiveChanged,
                                    onAction = onAction
                                )
                            }
                        }
                        PlayerMenuScreen.SLEEP_TIMER -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                SleepTimerMenuContent(
                                    state = state,
                                    onAction = onAction,
                                    onBackClick = { currentScreen = PlayerMenuScreen.SETTINGS }
                                )
                            }
                        }
                        PlayerMenuScreen.ABOUT -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = SettingsDimensions.SectionSpacing)
                            ) {
                                AboutMenuSection(
                                    state = state,
                                    updateState = updateState,
                                    onAction = onAction,
                                    onDismissRequest = onDismissRequest
                                )
                            }
                        }
                        PlayerMenuScreen.DOWNLOAD -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                DownloadMenuContent(
                                    state = state,
                                    onDismissRequest = onDismissRequest
                                )
                            }
                        }
                        PlayerMenuScreen.KARAOKE -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                KaraokeMenuContent(accent = Color(state.vibrantColor))
                            }
                        }
                        PlayerMenuScreen.QOBUZ_VERSION -> {
                            val playerConnection = LocalPlayerConnection.current
                            val media = playerConnection?.mediaMetadata?.collectAsStateWithLifecycle()?.value
                            if (media != null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    QobuzVersionMenuContent(
                                        media = media,
                                        accent = Color(state.vibrantColor),
                                        onChosen = {
                                            playerConnection.service.reloadQobuzVersion(media.id)
                                            onDismissRequest()
                                        },
                                    )
                                }
                            }
                        }
                        PlayerMenuScreen.YOUTUBE_VERSION -> {
                            val playerConnection = LocalPlayerConnection.current
                            val target = rememberSpotifyVersionTarget()
                            if (playerConnection != null && target != null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    YoutubeVersionMenuContent(
                                        target = target,
                                        onChosen = { song, previousId ->
                                            playerConnection.service.replaceSpotifyVersion(target.spotifyId, previousId, song)
                                            onDismissRequest()
                                        },
                                    )
                                }
                            }
                        }
                        PlayerMenuScreen.DETAILS -> {
                            val songId = state.trackUrl
                            if (songId.isNotBlank()) {
                                ShowMediaInfoContent(
                                    videoId = songId,
                                    onDismiss = onDismissRequest,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
