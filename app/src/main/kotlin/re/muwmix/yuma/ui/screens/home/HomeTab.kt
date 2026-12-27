/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.SpotifySpDcKey
import re.muwmix.yuma.constants.UseSpotifyHomeKey
import re.muwmix.yuma.spotify.SpotifyAccountViewModel
import re.muwmix.yuma.spotify.library.clearSpotifySession
import re.muwmix.yuma.ui.component.ZeroSegmentedControl
import re.muwmix.yuma.ui.screens.settings.SpotifyLoginFallback
import re.muwmix.yuma.ui.screens.settings.SpotifyLoginSheet
import re.muwmix.yuma.ui.screens.spotifyhome.SpotifyHomeScreen
import re.muwmix.yuma.utils.PreferenceStore
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.rememberPreference

/** A aba Início: as casas do YouTube Music e do Spotify, com a troca sempre no topo. */
@Composable
internal fun HomeTab(
    navController: NavController,
    headerScrollConnection: NestedScrollConnection?,
) {
    var useSpotify by rememberPreference(UseSpotifyHomeKey, defaultValue = false)
    val spDc by rememberPreference(SpotifySpDcKey, defaultValue = "")
    val sourceSelector: @Composable () -> Unit = {
        ZeroSegmentedControl(
            labels = listOf(
                stringResource(R.string.home_provider_youtube_music),
                stringResource(R.string.home_provider_spotify),
            ),
            selectedIndex = if (useSpotify) 1 else 0,
            onSelect = { useSpotify = it == 1 },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        )
    }

    when {
        !useSpotify -> HomeScreen(navController, sourceSelector, headerScrollConnection)
        spDc.isBlank() -> SpotifyHomeLogin(sourceSelector)
        else -> {
            val context = LocalContext.current
            SpotifyHomeScreen(
                navController = navController,
                sourceSelector = sourceSelector,
                headerScrollConnection = headerScrollConnection,
                // Só aparece quando a sessão do Spotify deixou de valer.
                onSwitchToYoutube = {
                    PreferenceStore.launchEdit(context.dataStore) { clearSpotifySession() }
                },
            )
        }
    }
}

@Composable
private fun SpotifyHomeLogin(
    sourceSelector: @Composable () -> Unit,
    viewModel: SpotifyAccountViewModel = hiltViewModel(),
) {
    var showLogin by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(homeStateInsets()),
    ) {
        sourceSelector()
        SpotifyLoginFallback(
            onLoginClick = { showLogin = true },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
    if (showLogin) {
        SpotifyLoginSheet(
            onDismiss = { showLogin = false },
            onCookiesCaptured = { spDc, spKey ->
                viewModel.connectWithCookies(spDc = spDc, spKey = spKey)
                showLogin = false
            },
        )
    }
}
