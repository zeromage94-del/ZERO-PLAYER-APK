/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.zeroPalette
import re.muwmix.yuma.ui.theme.zeroPillShape
import re.muwmix.yuma.ui.theme.zeroShape

enum class ServiceTone { Ready, Attention, Failed, Off, Busy }

private const val STACKED_FONT_SCALE = 1.3f

/**
 * Um serviço, o estado real dele e a próxima ação. Nunca recebe token, cookie, App ID ou chave:
 * só a situação em palavras.
 */
@Composable
fun ZeroServiceCard(
    name: String,
    purpose: String,
    status: String,
    tone: ServiceTone,
    actionLabel: String,
    onAction: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    // Com letra grande o botão desce, para o texto não ficar espremido.
    val isStacked = LocalDensity.current.fontScale >= STACKED_FONT_SCALE
    val action = @Composable { buttonModifier: Modifier ->
        FilledTonalButton(
            onClick = onAction,
            enabled = tone != ServiceTone.Busy,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = colors.surfaceContainerHighest,
                contentColor = colors.onSurface,
            ),
            modifier = buttonModifier,
            shape = zeroPillShape(),
        ) {
            Text(actionLabel, maxLines = 1)
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(zeroShape(ZeroRadius.Large))
            .background(LocalYumaColors.current.glassBackground)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .background(colors.surfaceContainerHighest, CircleShape)
                    .clearAndSetSemantics {},
            ) {
                Text(
                    text = name.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                )
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Text(
                    text = purpose,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                ServiceStatus(status, tone)
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (!isStacked) action(Modifier)
        }
        if (isStacked) action(Modifier.fillMaxWidth())
    }
}

@Composable
private fun ServiceStatus(status: String, tone: ServiceTone) {
    val colors = MaterialTheme.colorScheme
    val palette = zeroPalette()
    val tint = when (tone) {
        ServiceTone.Ready -> palette.success
        ServiceTone.Attention -> palette.warning
        ServiceTone.Failed -> palette.error
        ServiceTone.Off, ServiceTone.Busy -> colors.onSurfaceVariant
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .padding(top = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        if (tone == ServiceTone.Busy) {
            CircularProgressIndicator(
                color = tint,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp),
            )
        } else {
            Icon(
                imageVector = when (tone) {
                    ServiceTone.Ready -> Icons.Rounded.CheckCircle
                    ServiceTone.Attention -> Icons.Rounded.Schedule
                    ServiceTone.Failed -> Icons.Rounded.Error
                    else -> Icons.Rounded.RemoveCircleOutline
                },
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = status,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface,
        )
    }
}
