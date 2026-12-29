package re.muwmix.yuma.ui.component.splash

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlin.random.Random
import kotlinx.coroutines.isActive
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.constants.SplashOverlayEnabledKey
import re.muwmix.yuma.constants.SplashShapePreference
import re.muwmix.yuma.constants.SplashShapePreferenceKey
import re.muwmix.yuma.utils.isInternetAvailable
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

/**
 * Determina se o splash deve pular a animação e disparar os callbacks imediatamente
 * (splash desativado nas configurações ou animações globais desabilitadas).
 */
internal fun shouldSkipSplashImmediately(
    splashOverlayEnabled: Boolean,
    animationsDisabled: Boolean,
): Boolean = !splashOverlayEnabled || animationsDisabled

/** Dispara os callbacks de ciclo de vida do splash na ordem esperada quando pulado imediatamente. */
internal fun dispatchImmediateSplashCompletion(
    onPrewarmStart: () -> Unit,
    onBurstStart: () -> Unit,
    onDismiss: () -> Unit,
) {
    onPrewarmStart()
    onBurstStart()
    onDismiss()
}

@Composable
fun SplashOverlay(
    modifier: Modifier = Modifier,
    isReady: Boolean = true,
    isDark: Boolean = true,
    contentColor: Color? = null,
    primaryColor: Color? = null,
    glowColor: Color? = null,
    onBurstStart: () -> Unit = {},
    onPrewarmStart: () -> Unit = {},
    onDismiss: () -> Unit = {},
) {
    val splashOverlayEnabled by rememberPreference(SplashOverlayEnabledKey, defaultValue = true)
    val animationsDisabled = LocalAnimationsDisabled.current
    val currentOnBurstStart by rememberUpdatedState(onBurstStart)
    val currentOnPrewarmStart by rememberUpdatedState(onPrewarmStart)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    if (shouldSkipSplashImmediately(splashOverlayEnabled, animationsDisabled)) {
        // Garante que quem aguarda o fim do splash nunca fique travado quando animações/splash estão off.
        LaunchedEffect(Unit) {
            dispatchImmediateSplashCompletion(
                onPrewarmStart = { currentOnPrewarmStart() },
                onBurstStart = { currentOnBurstStart() },
                onDismiss = { currentOnDismiss() },
            )
        }
        return
    }

    run {
        val colorScheme = MaterialTheme.colorScheme
        val resolvedContentColor = remember(isDark, contentColor, colorScheme) {
            contentColor ?: if (isDark) Color.White else colorScheme.onSurface
        }
        val resolvedPrimaryColor = remember(isDark, primaryColor, colorScheme) {
            primaryColor ?: if (isDark) Color.White else colorScheme.primary
        }
        val vv = SplashSlots.vectorVersion
        var showSplash by remember { mutableStateOf(true) }
        var isInitialized by remember { mutableStateOf(false) }
        var burstTriggered by remember { mutableStateOf(false) }
        var prewarmTriggered by remember { mutableStateOf(false) }

        val density = LocalDensity.current.density
        val engine = remember { SplashEngine() }
        val renderer = remember { SplashRenderer() }
        var frameTick by remember { mutableLongStateOf(0L) }

        val context = LocalContext.current
        val isOffline = remember { !isInternetAvailable(context) }
        val splashShapePreference by rememberEnumPreference(
            SplashShapePreferenceKey,
            defaultValue = SplashShapePreference.LOGO,
        )
        val initialShape = remember(isOffline, splashShapePreference) {
            if (isOffline) {
                SplashSlots.SHAPE_CROSS
            } else {
                when (splashShapePreference) {
                    SplashShapePreference.LOGO -> SplashSlots.SHAPE_LOGO
                    SplashShapePreference.BOLT -> SplashSlots.SHAPE_BOLT
                    SplashShapePreference.RANDOM -> if (Random.nextBoolean()) SplashSlots.SHAPE_LOGO else SplashSlots.SHAPE_BOLT
                }
            }
        }

        LaunchedEffect(vv) {
            if (vv > 0 && isInitialized) engine.rebuildSlots()
        }

        LaunchedEffect(isReady) {
            if (isReady) {
                if (engine.width > 0f && engine.height > 0f && !isInitialized) {
                    engine.density = density
                    engine.shape = initialShape
                    engine.init(engine.width, engine.height, density)
                    isInitialized = true
                }
            }
        }

        LaunchedEffect(showSplash, isReady) {
            if (!showSplash || !isReady) return@LaunchedEffect
            while (isActive && !isInitialized) {
                withFrameNanos { }
            }
            repeat(2) { withFrameNanos { } }
            // Montar a tela custa um quadro longo. Aqui ele cai antes de a animação começar, e a tela já está
            // pronta (e carregando os dados dela) quando a animação termina.
            if (!prewarmTriggered) {
                prewarmTriggered = true
                currentOnPrewarmStart()
                repeat(2) { withFrameNanos { } }
            }
            var lastTime = 0L
            while (isActive) {
                val now = withFrameNanos { it }
                if (lastTime == 0L) {
                    lastTime = now
                    continue
                }
                val dt = ((now - lastTime) / 1_000_000_000f).coerceIn(0f, 0.033f)
                lastTime = now

                engine.update(dt, now / 1_000_000)
                frameTick = now

                val burstLimit = if (engine.isShort) SplashConfig.Timings.BURST_SHORT_MS else SplashConfig.Timings.BURST_FULL_MS
                if (engine.currentPhase == SplashPhase.Burst && !burstTriggered && engine.phaseElapsedMs >= burstLimit * SplashConfig.Reveal.START_FRACTION) {
                    burstTriggered = true
                    currentOnBurstStart()
                }

                if (engine.currentPhase == SplashPhase.Idle && engine.shockwave == null && showSplash) {
                    showSplash = false
                    currentOnDismiss()
                }
            }
        }

        AnimatedVisibility(
            visible = showSplash,
            enter = EnterTransition.None,
            exit = fadeOut(animationSpec = tween(durationMillis = SplashConfig.Reveal.FADE_MS)),
            modifier = modifier
                .fillMaxSize()
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { size ->
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        if (w > 0f && h > 0f && (engine.width != w || engine.height != h)) {
                            engine.density = density
                            engine.shape = initialShape
                            engine.init(w, h, density)
                            if (isReady && !isInitialized) {
                                isInitialized = true
                            }
                        }
                    }
                    .drawWithContent {
                        frameTick
                        with(renderer) {
                            render(
                                engine = engine,
                                isDark = isDark,
                                contentColor = resolvedContentColor,
                                primaryColor = resolvedPrimaryColor,
                                glowColor = glowColor,
                            )
                        }
                    },
            )
        }
    }
}
