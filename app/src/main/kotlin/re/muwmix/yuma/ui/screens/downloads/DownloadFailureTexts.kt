/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import re.muwmix.yuma.R
import re.muwmix.yuma.download.DownloadFailureReason
import re.muwmix.yuma.download.FlacDownloader.FlacFailureReason
import re.muwmix.yuma.downloads.QobuzFailedItem

/** O motivo guardado de cada falha, em texto para a pessoa. */
@Composable
internal fun QobuzFailedItem.reasonText(): String =
    when {
        httpCode == 429 -> stringResource(R.string.qobuz_failed_rate_limited)
        httpCode != null && reason == FlacFailureReason.NETWORK_ERROR -> stringResource(R.string.qobuz_failed_http, httpCode)
        else ->
            stringResource(
                when (reason) {
                    FlacFailureReason.MISSING_INPUT -> R.string.qobuz_failed_missing_input
                    FlacFailureReason.STORAGE_UNAVAILABLE -> R.string.qobuz_failed_storage
                    FlacFailureReason.SOURCE_UNAVAILABLE -> R.string.qobuz_failed_source
                    FlacFailureReason.NETWORK_ERROR -> R.string.qobuz_failed_network
                    FlacFailureReason.TIMEOUT -> R.string.qobuz_failed_timeout
                    FlacFailureReason.INVALID_FORMAT -> R.string.qobuz_failed_invalid_format
                    FlacFailureReason.CORRUPT_FILE -> R.string.qobuz_failed_corrupt_file
                    FlacFailureReason.WRITE_ERROR -> R.string.qobuz_failed_write
                    FlacFailureReason.STORAGE_FULL -> R.string.qobuz_failed_storage_full
                    FlacFailureReason.UNKNOWN -> R.string.qobuz_failed_unknown
                    null -> R.string.download_failed_reason_not_saved
                },
            )
    }

internal fun DownloadFailureReason?.labelRes(): Int =
    when (this) {
        DownloadFailureReason.MATCH_FAILED -> R.string.download_failed_match
        DownloadFailureReason.TIMED_OUT -> R.string.download_failed_timeout
        DownloadFailureReason.LOGIN_REQUIRED -> R.string.download_failed_login
        DownloadFailureReason.ACCESS_DENIED -> R.string.download_failed_access_denied
        DownloadFailureReason.RATE_LIMITED -> R.string.download_failed_rate_limited
        DownloadFailureReason.NO_CONNECTION -> R.string.download_failed_no_connection
        DownloadFailureReason.STORAGE_UNAVAILABLE -> R.string.download_failed_storage
        DownloadFailureReason.STREAM_FAILED -> R.string.download_failed_stream
        // Falhas gravadas antes de o app guardar o motivo.
        null -> R.string.download_failed_reason_not_saved
    }
