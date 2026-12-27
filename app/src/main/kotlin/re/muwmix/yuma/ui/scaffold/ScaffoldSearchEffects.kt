package re.muwmix.yuma.ui.scaffold

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.util.fastAny
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import re.muwmix.yuma.ui.PlayerViewModel
import re.muwmix.yuma.ui.main.ACTION_SEARCH
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.screens.search.OnlineSearchResultArgument
import re.muwmix.yuma.ui.screens.search.OnlineSearchResultRoutePrefix
import re.muwmix.yuma.ui.screens.search.SearchRequest
import re.muwmix.yuma.ui.screens.search.decodeOnlineSearchQuery
import re.muwmix.yuma.ui.screens.search.onlineSearchResultRoute
import re.muwmix.yuma.ui.screens.search.searchRequest

@Stable
class ScaffoldSearchState(
    val query: TextFieldValue,
    val onQueryChange: (TextFieldValue) -> Unit,
    val active: Boolean,
    val onActiveChange: (Boolean) -> Unit,
    val searchBarFocusRequester: FocusRequester,
    val tvRailFocusRequester: FocusRequester,
    val contentAreaFocusRequester: FocusRequester,
    val openSearch: () -> Unit,
    val onSearch: (String) -> Unit,
)

@Composable
fun rememberScaffoldSearchState(
    activity: ComponentActivity,
    navController: NavHostController,
    navBackStackEntry: NavBackStackEntry?,
    navigationItems: List<Screens>,
    topLevelScreens: List<String>,
    playerViewModel: PlayerViewModel,
    focusManager: FocusManager,
): ScaffoldSearchState {
    val (query, onQueryChange) = rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var active by rememberSaveable { mutableStateOf(false) }
    var openedOnEntry by rememberSaveable { mutableStateOf<String?>(null) }
    val searchBarFocusRequester = remember { FocusRequester() }
    val tvRailFocusRequester = remember { FocusRequester() }
    val contentAreaFocusRequester = remember { FocusRequester() }

    val shownQuery = navBackStackEntry?.searchedQuery()

    val onActiveChange: (Boolean) -> Unit = { newActive ->
        active = newActive
        if (newActive) {
            openedOnEntry = navBackStackEntry?.id
        } else {
            focusManager.clearFocus()
            // Desistiu de digitar: o campo volta a dizer o que os resultados mostram.
            onQueryChange(shownQuery.orEmpty().toFieldValue())
        }
    }

    val openSearch: () -> Unit = { onActiveChange(true) }

    // Todo caminho passa por aqui: teclado, voz, sugestão, histórico e link colado.
    val onSearch: (String) -> Unit = { text ->
        when (val request = searchRequest(text)) {
            null -> Unit
            is SearchRequest.OpenLink -> {
                onActiveChange(false)
                navController.navigate(request.route)
            }
            is SearchRequest.Find -> {
                onActiveChange(false)
                if (request.query != shownQuery) navController.navigate(onlineSearchResultRoute(request.query))
                playerViewModel.addSearchHistory(request.query)
            }
        }
    }

    var openSearchImmediately by remember { mutableStateOf(activity.intent?.action == ACTION_SEARCH) }
    val shouldShowSearchBar = remember(active, navBackStackEntry) {
        active || navigationItems.fastAny { it.route == navBackStackEntry?.destination?.route } ||
            navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == true
    }

    LaunchedEffect(shouldShowSearchBar, openSearchImmediately) {
        if (shouldShowSearchBar && openSearchImmediately) {
            onActiveChange(true)
            openSearchImmediately = false
        }
    }

    val openSearchFromRoute by navBackStackEntry?.savedStateHandle?.getStateFlow("openSearch", false)?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(false) }

    LaunchedEffect(openSearchFromRoute) {
        if (openSearchFromRoute) {
            navBackStackEntry?.savedStateHandle?.set("openSearch", false)
            openSearch()
        }
    }

    // Abrir um álbum, um artista ou uma playlist a partir da digitação fecha o campo.
    LaunchedEffect(navBackStackEntry?.id) {
        if (active && navBackStackEntry != null && navBackStackEntry.id != openedOnEntry) onActiveChange(false)
    }

    LaunchedEffect(navBackStackEntry) {
        if (shownQuery != null) {
            onQueryChange(shownQuery.toFieldValue())
        } else if (navigationItems.fastAny { it.route == navBackStackEntry?.destination?.route } || navBackStackEntry?.destination?.route in topLevelScreens) {
            onQueryChange(TextFieldValue())
        }
    }

    return remember(query, active, navBackStackEntry, searchBarFocusRequester, tvRailFocusRequester, contentAreaFocusRequester) {
        ScaffoldSearchState(
            query = query,
            onQueryChange = onQueryChange,
            active = active,
            onActiveChange = onActiveChange,
            searchBarFocusRequester = searchBarFocusRequester,
            tvRailFocusRequester = tvRailFocusRequester,
            contentAreaFocusRequester = contentAreaFocusRequester,
            openSearch = openSearch,
            onSearch = onSearch,
        )
    }
}

/** O texto buscado, quando esta entrada é a página de resultados. */
private fun NavBackStackEntry.searchedQuery(): String? =
    if (destination.route?.startsWith(OnlineSearchResultRoutePrefix) == true) {
        decodeOnlineSearchQuery(arguments?.getString(OnlineSearchResultArgument).orEmpty())
    } else {
        null
    }

private fun String.toFieldValue() = TextFieldValue(this, TextRange(length))

@Composable
fun rememberVoiceSearchLauncher(
    searchState: ScaffoldSearchState,
): ManagedActivityResultLauncher<Intent, ActivityResult> {
    return rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spokenText.isNullOrBlank()) {
                searchState.onQueryChange(TextFieldValue(spokenText, TextRange(spokenText.length)))
                searchState.onSearch(spokenText)
            }
        }
    }
}
