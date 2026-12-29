/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.theme.zeroPillShape

enum class ZeroStateKind { Empty, Error, Loading }

@Immutable
data class ZeroStateAction(
    val label: String,
    val isEnabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * Vazio, erro e carregando com a mesma cara: círculo com ícone, título, uma frase e até duas ações.
 * O erro é anunciado pelo leitor de tela assim que aparece.
 */
@Composable
fun ZeroStatePanel(
    title: String,
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    message: String? = null,
    detail: String? = null,
    kind: ZeroStateKind = ZeroStateKind.Empty,
    action: ZeroStateAction? = null,
    secondaryAction: ZeroStateAction? = null,
) {
    val colors = MaterialTheme.colorScheme
    Box(contentAlignment = Alignment.Center, modifier = modifier.fillMaxWidth()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 480.dp)
                .padding(horizontal = 32.dp, vertical = 40.dp),
        ) {
            StateBadge(iconRes, kind)
            Spacer(Modifier.height(20.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics {
                    heading()
                    if (kind != ZeroStateKind.Empty) liveRegion = LiveRegionMode.Polite
                },
            )
            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (action != null || secondaryAction != null) Spacer(Modifier.height(20.dp))
            action?.let { StateButton(it, isPrimary = true) }
            secondaryAction?.let {
                if (action != null) Spacer(Modifier.height(8.dp))
                StateButton(it, isPrimary = false)
            }
        }
    }
}

@Composable
private fun StateBadge(@DrawableRes iconRes: Int, kind: ZeroStateKind) {
    val colors = MaterialTheme.colorScheme
    val isError = kind == ZeroStateKind.Error
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(80.dp)
            .background(if (isError) colors.errorContainer else colors.surfaceContainerHigh, CircleShape),
    ) {
        if (kind == ZeroStateKind.Loading) {
            CircularProgressIndicator(
                color = colors.onSurfaceVariant,
                strokeWidth = 2.dp,
                modifier = Modifier.size(80.dp),
            )
        }
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (isError) colors.onErrorContainer else colors.onSurfaceVariant,
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun StateButton(action: ZeroStateAction, isPrimary: Boolean) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = action.onClick,
        enabled = action.isEnabled,
        colors =
            if (isPrimary) {
                ButtonDefaults.buttonColors()
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = colors.surfaceContainerHighest,
                    contentColor = colors.onSurface,
                )
            },
        modifier = Modifier.heightIn(min = 48.dp),
        shape = zeroPillShape(),
    ) {
        Text(action.label, textAlign = TextAlign.Center)
    }
}
