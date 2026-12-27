/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.scaffold

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.constants.DisableBlurKey
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.screens.library.LIBRARY_CREATE_PLAYLIST_KEY
import re.muwmix.yuma.ui.screens.library.LIBRARY_SEARCH_KEY
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.UpdateState
import re.muwmix.yuma.ui.theme.YdsInsets
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun ScaffoldTopAppBar(
    visible: Boolean,
    navController: NavHostController,
    navBackStackEntry: NavBackStackEntry?,
    scrollController: ScaffoldScrollController,
    useRail: Boolean,
    pureBlack: Boolean,
    splashDone: Boolean,
    updateState: UpdateState,
    modifier: Modifier = Modifier,
    avatarUrl: String? = null,
    accountName: String = "",
    accentColor: Color? = null,
    hazeState: HazeState? = null,
    blurRadius: Float = SettingsDimensions.BlurRadiusDefault,
    blurNavBar: Boolean = true,
    onShuffle: (() -> Unit)? = null,
) {
    if (!visible) return

    val isLibraryRoute = navBackStackEntry?.destination?.route == Screens.Library.route
    val currentRoute = navBackStackEntry?.destination?.route
    val isHomeRoute = currentRoute == Screens.Home.route
    val shouldUseFloatingTopBar = remember(currentRoute) {
        currentRoute == Screens.Home.route || currentRoute == Screens.Search.route || currentRoute == Screens.Library.route
    }
    val surfaceColor = MaterialTheme.colorScheme.surface
    val (disableBlur) = rememberPreference(DisableBlurKey, false)
    val animationsDisabled = LocalAnimationsDisabled.current

    val isTopBlurActive = shouldUseFloatingTopBar &&
            blurNavBar &&
            !disableBlur &&
            !animationsDisabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            hazeState != null

    val currentScrollBehavior = scrollController.currentScrollBehavior(currentRoute)

    var headerHeightPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(currentScrollBehavior, headerHeightPx) {
        if (headerHeightPx > 0 && !isLibraryRoute) {
            val limit = -headerHeightPx.toFloat()
            val state = currentScrollBehavior.state
            if (state.heightOffsetLimit != limit) {
                state.heightOffsetLimit = limit
                state.heightOffset = state.heightOffset.coerceIn(limit, 0f)
            }
        }
    }

    val isOverArtwork by remember(scrollController, isHomeRoute) {
        derivedStateOf { isHomeRoute && scrollController.isHomeHeaderOverArtwork }
    }
    val titleColor by animateColorAsState(
        targetValue = if (isOverArtwork) Color.White else MaterialTheme.colorScheme.onSurface,
        label = "HomeTitleColor",
    )

    Box(
        modifier = modifier
            .onSizeChanged { if (it.height > 0) headerHeightPx = it.height }
            .offset { IntOffset(0, if (isLibraryRoute) 0 else currentScrollBehavior.state.heightOffset.roundToInt()) },
    ) {
        if (shouldUseFloatingTopBar) {
            val appBarHeightPx = with(LocalDensity.current) { AppBarHeight.toPx() }
            val headerScrollConnection = currentScrollBehavior.nestedScrollConnection as? HeaderScrollConnection
            val progressProvider: () -> Float = {
                if (headerScrollConnection != null && headerScrollConnection.isBound) {
                    headerScrollConnection.scrollProgress()
                } else {
                    val offset = currentScrollBehavior.state.heightOffset
                    val limit = currentScrollBehavior.state.heightOffsetLimit
                    if (limit != 0f) (-offset / -limit).coerceIn(0f, 1f) else 0f
                }
            }

            HeaderHazeBackdrop(
                progress = progressProvider,
                hasCollapsibleHeader = headerScrollConnection?.hasCollapsibleHeader == true,
                hazeState = if (isTopBlurActive) hazeState else null,
                pureBlack = pureBlack,
                blurRadius = blurRadius,
                alwaysShowFallback = true,
                statusBarScrim = false,
                blurAllowed = isTopBlurActive,
                modifier = Modifier.offset {
                    if (isLibraryRoute) IntOffset(0, 0) else {
                        val raw = currentScrollBehavior.state.heightOffset
                        IntOffset(0, (raw.coerceAtLeast(-appBarHeightPx) - raw).roundToInt())
                    }
                },
            )
        }

        if (isHomeRoute) {
            val homeConnection = currentScrollBehavior.nestedScrollConnection as? HeaderScrollConnection
            val statusBarHeight = with(LocalDensity.current) { YdsInsets.stableSystemBars.getTop(this).toDp() }
            val scrimColor by animateColorAsState(
                targetValue = if (isOverArtwork || surfaceColor.luminance() <= 0.5f) Color.Black else Color.White,
                label = "HomeStatusBarScrim",
            )
            // A sombra da própria foto sobe com a rolagem; esta fica presa no topo até o fundo do cabeçalho entrar.
            Spacer(
                modifier = Modifier
                    .offset { IntOffset(0, -currentScrollBehavior.state.heightOffset.roundToInt()) }
                    .fillMaxWidth()
                    .height(statusBarHeight + AppBarHeight + SettingsDimensions.HeaderFadeFeather)
                    .graphicsLayer {
                        val progress = homeConnection?.scrollProgress?.invoke() ?: 0f
                        alpha = if (homeConnection?.hasCollapsibleHeader == true) {
                            smoothstep(0f, 0.2f, progress) * (1f - smoothstep(0.7f, 0.95f, progress))
                        } else {
                            0f
                        }
                    }
                    .statusBarScrim(scrimColor, statusBarHeight),
            )
        }

        TopAppBar(
            windowInsets = WindowInsets.safeDrawing.only(
                (if (useRail) WindowInsetsSides.Right else WindowInsetsSides.Horizontal) + WindowInsetsSides.Top,
            ),
            title = {
                Text(
                    text = stringResource(
                        when (currentRoute) {
                            Screens.Search.route -> R.string.search
                            Screens.Library.route -> R.string.filter_library
                            else -> R.string.home
                        },
                    ),
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    // Com letra muito grande o nome encolhe em vez de ser cortado pelos botões.
                    autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = MaterialTheme.typography.headlineMedium.fontSize),
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
            },
            actions = {
                if (isHomeRoute) {
                    if (onShuffle != null) {
                        IconButton(onClick = onShuffle) {
                            Icon(painterResource(R.drawable.shuffle), stringResource(R.string.shuffle), tint = titleColor)
                        }
                    }
                    IconButton(onClick = { navController.navigate("history") }) {
                        Icon(painterResource(R.drawable.history), stringResource(R.string.history), tint = titleColor)
                    }
                }
                if (isLibraryRoute) {
                    val library = navBackStackEntry?.savedStateHandle
                    IconButton(
                        onClick = {
                            library?.set(LIBRARY_SEARCH_KEY, library.get<Boolean>(LIBRARY_SEARCH_KEY) != true)
                        },
                    ) {
                        Icon(painterResource(R.drawable.ic_search), stringResource(R.string.library_search_hint), tint = titleColor)
                    }
                    IconButton(onClick = { library?.set(LIBRARY_CREATE_PLAYLIST_KEY, true) }) {
                        Icon(painterResource(R.drawable.add), stringResource(R.string.create_playlist), tint = titleColor)
                    }
                }
                val hasUpdate = splashDone && (updateState is UpdateState.SoftUpdate || updateState is UpdateState.CriticalUpdate)
                HomeTopBarAccountMenu(
                    avatarUrl = avatarUrl,
                    accountName = accountName,
                    accentColor = accentColor,
                    hasUpdate = hasUpdate,
                    onNavigateProfile = { navController.navigate("account") },
                    onNavigateHistory = { navController.navigate("history") },
                    onNavigateNewRelease = { navController.navigate("new_release") },
                    onNavigateSettings = { navController.navigate(SettingsRoutes.ROOT) },
                    hazeState = hazeState,
                    blurRadius = blurRadius,
                    blurNavBar = blurNavBar,
                    pureBlack = pureBlack,
                )
            },
            scrollBehavior = if (isLibraryRoute || shouldUseFloatingTopBar) null else scrollController.topAppBarScrollBehavior,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (shouldUseFloatingTopBar) Color.Transparent else if (pureBlack) Color.Black else surfaceColor,
                scrolledContainerColor = if (shouldUseFloatingTopBar) Color.Transparent else if (pureBlack) Color.Black else surfaceColor,
                titleContentColor = titleColor,
                actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
}
