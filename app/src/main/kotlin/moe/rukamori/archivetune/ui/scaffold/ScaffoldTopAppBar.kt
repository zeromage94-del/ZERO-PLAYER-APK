/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.scaffold

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import moe.rukamori.archivetune.LocalAnimationsDisabled
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.navigation.SettingsRoutes
import moe.rukamori.archivetune.constants.AppBarHeight
import moe.rukamori.archivetune.constants.DisableBlurKey
import moe.rukamori.archivetune.ui.screens.Screens
import moe.rukamori.archivetune.ui.settings.SettingsDimensions
import moe.rukamori.archivetune.ui.state.UpdateState
import moe.rukamori.archivetune.ui.theme.YdsInsets
import moe.rukamori.archivetune.utils.rememberPreference
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.about_appbar),
                        contentDescription = null,
                        tint = titleColor,
                        modifier = Modifier
                            .size(35.dp)
                            .padding(end = 6.dp),
                    )

                    if (currentRoute == Screens.Home.route) {
                        var showGreeting by remember { mutableStateOf(false) }

                        LaunchedEffect(Unit) {
                            while (true) {
                                delay(6000.milliseconds)
                                showGreeting = !showGreeting
                            }
                        }

                        Crossfade(
                            targetState = showGreeting,
                            animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
                            label = "HomeTitleCrossfade",
                            modifier = Modifier.weight(1f, fill = false),
                        ) { isGreeting ->
                            Text(
                                text = if (isGreeting) getGreetingText() else stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            actions = {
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

@Composable
private fun getGreetingText(): String {
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> stringResource(R.string.good_morning)
        in 12..17 -> stringResource(R.string.good_afternoon)
        in 18..23 -> stringResource(R.string.good_evening)
        else -> stringResource(R.string.good_night)
    }
}
