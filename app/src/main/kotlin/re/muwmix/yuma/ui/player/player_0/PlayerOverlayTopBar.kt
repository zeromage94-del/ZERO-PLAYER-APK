package re.muwmix.yuma.ui.player.player_0

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerToolbarButton
import re.muwmix.yuma.ui.settings.SettingsDimensions

/** Medidas da barra de cima da fila e das letras, iguais às da barra do player para uma dar lugar à outra. */
internal object PlayerOverlayMetrics {
    private val TopBarSpacing = 8.dp

    /** Cresce com a letra do aparelho: as duas linhas do título não podem ser cortadas. */
    @Composable
    fun topBarHeight(): Dp {
        val typography = MaterialTheme.typography
        val texts = with(LocalDensity.current) { typography.bodyLarge.lineHeight.toDp() + typography.bodySmall.lineHeight.toDp() }
        return maxOf(56.dp, texts + 8.dp)
    }

    @Composable
    fun topPadding(): Dp = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()

    @Composable
    fun totalHeaderHeight(): Dp = topPadding() + topBarHeight() + TopBarSpacing
}

/** Barra de cima da fila e das letras: fechar à esquerda e o conteúdo da camada no resto da largura. */
@Composable
internal fun PlayerOverlayTopBar(
    progressProvider: () -> Float,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val haptics = rememberYumaHaptics()
    Box(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .fillMaxWidth()
            .height(PlayerOverlayMetrics.topBarHeight())
            .padding(horizontal = SettingsDimensions.PlayerControlsHorizontalPadding)
            .graphicsLayer { alpha = progressProvider().coerceIn(0f, 1f) },
        contentAlignment = Alignment.Center,
    ) {
        content()
        PlayerToolbarButton(
            iconRes = R.drawable.ic_collapse,
            contentDescription = stringResource(R.string.collapse),
            enabled = true,
            onClick = {
                haptics.click()
                onCloseClick()
            },
            modifier = Modifier.align(Alignment.CenterStart),
        )
    }
}

/** Nome da camada, no lugar da música: com a tela deitada ela já aparece ao lado. */
@Composable
internal fun PlayerOverlayTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = PlayerColors.Text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 48.dp),
    )
}
