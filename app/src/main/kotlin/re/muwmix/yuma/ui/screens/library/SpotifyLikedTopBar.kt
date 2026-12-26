/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.IconButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyLikedTopBar(
    isSearching: Boolean,
    query: TextFieldValue,
    showTopBarTitle: Boolean,
    focusRequester: FocusRequester,
    scrollBehavior: TopAppBarScrollBehavior,
    onQueryChange: (TextFieldValue) -> Unit,
    onNavigationClick: () -> Unit,
    onNavigationLongClick: () -> Unit,
    onSearchClick: () -> Unit,
    onMenuClick: (() -> Unit)? = null,
    selectedCount: Int? = null,
    onSelectAll: (() -> Unit)? = null,
    onSelectionMenuClick: (() -> Unit)? = null,
    onExitSelection: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val isSelecting = selectedCount != null
    TopAppBar(
        modifier = modifier,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
        ),
        title = {
            if (selectedCount != null) {
                Text(
                    text = pluralStringResource(R.plurals.n_selected, selectedCount, selectedCount),
                    style = MaterialTheme.typography.titleLarge,
                )
            } else if (isSearching) {
                TextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.search),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    colors =
                        TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                )
            } else {
                re.muwmix.yuma.ui.component.YumaTopBarTitle(
                    visible = showTopBarTitle,
                    text = stringResource(R.string.spotify_liked_songs),
                )
            }
        },
        navigationIcon = {
            if (isSelecting && onExitSelection != null) {
                IconButton(onClick = onExitSelection, onLongClick = {}) {
                    Icon(painter = painterResource(R.drawable.close), contentDescription = stringResource(R.string.close))
                }
            } else if (isSearching) {
                IconButton(
                    onClick = onNavigationClick,
                    onLongClick = onNavigationLongClick,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.close),
                        contentDescription = stringResource(R.string.close),
                    )
                }
            } else {
                re.muwmix.yuma.ui.component.YumaBackButton(
                    onClick = onNavigationClick,
                    onLongClick = onNavigationLongClick,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        },
        actions = {
            if (isSelecting) {
                if (onSelectAll != null) {
                    IconButton(onClick = onSelectAll, onLongClick = {}) {
                        Icon(painter = painterResource(R.drawable.select_all), contentDescription = stringResource(R.string.select))
                    }
                }
                if (onSelectionMenuClick != null) {
                    IconButton(onClick = onSelectionMenuClick, onLongClick = {}, enabled = (selectedCount ?: 0) > 0) {
                        Icon(painter = painterResource(R.drawable.more_vert), contentDescription = stringResource(R.string.more_options))
                    }
                }
            } else if (!isSearching) {
                IconButton(
                    onClick = onSearchClick,
                    onLongClick = {},
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = stringResource(R.string.search),
                    )
                }
                if (onMenuClick != null) {
                    IconButton(onClick = onMenuClick, onLongClick = {}) {
                        Icon(painter = painterResource(R.drawable.more_vert), contentDescription = stringResource(R.string.more_options))
                    }
                }
            }
        },
        scrollBehavior = null,
    )
}
