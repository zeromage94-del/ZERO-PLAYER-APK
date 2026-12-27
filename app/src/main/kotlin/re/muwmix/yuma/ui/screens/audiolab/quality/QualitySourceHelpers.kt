/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.audiolab.quality

import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.documentfile.provider.DocumentFile
import java.util.Date
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.flaccore.community.CommunityBackend
import re.muwmix.yuma.lossless.CommunitySourceState
import re.muwmix.yuma.lossless.QobuzAccount

internal fun normalizeProviderOrder(
    raw: String,
    addonIds: List<String> = emptyList(),
): List<String> {
    val allowed = listOf("qbdlx", re.muwmix.yuma.flaccore.community.CommunityStreamResolver.PROVIDER_ID) + addonIds
    val allowedSet = allowed.toSet()
    val saved = raw.split(",").map { it.trim() }.filter { it in allowedSet }.distinct()
    return saved + allowed.filterNot { it in saved }
}

internal fun resolveFolderPath(context: Context, downloadLocationUri: String): String? =
    downloadLocationUri.takeIf { it.isNotBlank() }?.let { raw ->
        runCatching {
            val uri = Uri.parse(raw)
            DocumentFile.fromTreeUri(context, uri)?.name?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast(":")?.takeIf { it.isNotBlank() }
                ?: raw
        }.getOrNull() ?: raw
    }

@Composable
internal fun audioQualityLabel(quality: AudioQuality): String = stringResource(
    when (quality) {
        AudioQuality.AUTO -> R.string.audio_quality_auto
        AudioQuality.HIGH -> R.string.audio_quality_high
        AudioQuality.LOW -> R.string.audio_quality_low
        AudioQuality.HIGHEST -> R.string.audio_quality_highest
    }
)

@Composable
internal fun flacQualityLabel(quality: FlacQuality): String = stringResource(
    when (quality) {
        FlacQuality.CD -> R.string.flac_quality_cd
        FlacQuality.HI_RES -> R.string.flac_quality_hi_res
        FlacQuality.MAX -> R.string.flac_quality_max
    }
)

@Composable
internal fun communityBackendLabel(backend: CommunityBackend): String = stringResource(
    when (backend) {
        CommunityBackend.AUTO -> R.string.community_backend_auto
        CommunityBackend.MONOCHROME -> R.string.provider_monochrome
        CommunityBackend.CUSTOM -> R.string.community_backend_own
    }
)

@Composable
internal fun communityStatusText(state: CommunitySourceState): String = when (state) {
    CommunitySourceState.Off -> stringResource(R.string.flac_source_off)
    CommunitySourceState.NeedsCheck -> stringResource(R.string.community_status_needs_check)
    CommunitySourceState.NeedsServer -> stringResource(R.string.community_status_needs_server)
    CommunitySourceState.OwnServer -> stringResource(R.string.community_status_own_server)
    is CommunitySourceState.Active -> {
        val minutes = state.minutesLeft
        when {
            minutes == null -> stringResource(R.string.community_status_active)
            state.isExpiring -> stringResource(R.string.community_status_expiring, minutes.toInt())
            minutes < 60L -> stringResource(R.string.community_status_active_minutes, minutes.toInt())
            else -> stringResource(R.string.community_status_active_hours, (minutes / 60L).toInt())
        }
    }
    is CommunitySourceState.Unreachable -> stringResource(
        R.string.community_status_unreachable,
        DateFormat.getTimeFormat(LocalContext.current).format(Date(state.atMillis)),
    )
}

@Composable
internal fun qobuzStatusText(isEnabled: Boolean, account: QobuzAccount): String = stringResource(
    when {
        !isEnabled -> R.string.flac_source_off
        account == QobuzAccount.Email -> R.string.service_qobuz_by_email
        account == QobuzAccount.Token -> R.string.service_qobuz_by_token
        else -> R.string.service_not_configured
    }
)
