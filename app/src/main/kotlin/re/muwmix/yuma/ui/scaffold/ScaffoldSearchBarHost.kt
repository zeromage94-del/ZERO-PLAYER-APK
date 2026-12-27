package re.muwmix.yuma.ui.scaffold

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.ui.screens.search.OnlineSearchResultRoutePrefix
import re.muwmix.yuma.ui.screens.search.SearchFieldButton
import re.muwmix.yuma.ui.screens.search.SearchFieldInput
import re.muwmix.yuma.ui.screens.search.SearchTypingPage
import re.muwmix.yuma.ui.theme.YdsInsets

/** O campo de busca sobre as telas: aberto com o teclado, ou parado no topo da página de resultados. */
@Composable
internal fun ScaffoldSearchBarHost(
    searchState: ScaffoldSearchState,
    navController: NavHostController,
    navBackStackEntry: NavBackStackEntry?,
    disableAnimations: Boolean,
    pureBlack: Boolean,
    modifier: Modifier = Modifier,
) {
    val voiceSearchLauncher = rememberVoiceSearchLauncher(searchState)
    val isOnResults = navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == true
    val insets = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal)
    val fieldModifier =
        Modifier
            .windowInsetsPadding(YdsInsets.stableSystemBars.only(WindowInsetsSides.Top))
            .windowInsetsPadding(insets)
            .height(AppBarHeight)
            .padding(horizontal = 16.dp, vertical = 4.dp)
    val close = { searchState.onActiveChange(false) }
    val paneTitle = stringResource(R.string.search)

    AnimatedVisibility(
        visible = searchState.active || isOnResults,
        enter = fadeIn(animationSpec = tween(durationMillis = if (disableAnimations) 0 else 200)),
        exit = fadeOut(animationSpec = tween(durationMillis = if (disableAnimations) 0 else 150)),
        modifier = modifier,
    ) {
        if (searchState.active) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(if (pureBlack) Color.Black else MaterialTheme.colorScheme.surface)
                    // A tela de baixo não recebe os toques que caem no vazio desta, nem é lida pelo leitor de tela.
                    .pointerInput(Unit) {}
                    .semantics { this.paneTitle = paneTitle },
            ) {
                SearchFieldInput(
                    value = searchState.query,
                    onValueChange = searchState.onQueryChange,
                    onSearch = searchState.onSearch,
                    onBack = close,
                    onVoiceSearch = {
                        val intent =
                            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        runCatching { voiceSearchLauncher.launch(intent) }
                    },
                    focusRequester = searchState.searchBarFocusRequester,
                    modifier = fieldModifier,
                )
                SearchTypingPage(
                    query = searchState.query.text,
                    navController = navController,
                    onFill = { searchState.onQueryChange(TextFieldValue(it, TextRange(it.length))) },
                    onSearch = searchState.onSearch,
                    onClose = close,
                )
            }
        } else {
            SearchFieldButton(
                text = searchState.query.text,
                onClick = searchState.openSearch,
                onBack = navController::navigateUp,
                onClear = {
                    searchState.onQueryChange(TextFieldValue())
                    searchState.openSearch()
                },
                focusRequester = searchState.searchBarFocusRequester,
                leftFocusRequester = searchState.tvRailFocusRequester,
                modifier = fieldModifier,
            )
        }
    }

    BackHandler(enabled = searchState.active, onBack = close)
}
