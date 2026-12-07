/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.audiolab.quality

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.documentfile.provider.DocumentFile
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.FlacQuality

internal fun isValidRelayUrl(url: String): Boolean {
    if (url.contains(",")) return false
    val afterScheme = when {
        url.startsWith("https://") -> url.removePrefix("https://")
        url.startsWith("http://") -> url.removePrefix("http://")
        else -> return false
    }
    return afterScheme.isNotBlank() && !afterScheme.contains(" ")
}

internal fun normalizeProviderOrder(
    raw: String,
    addonIds: List<String> = emptyList(),
): List<String> {
    val allowed = listOf("qbdlx") + addonIds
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
