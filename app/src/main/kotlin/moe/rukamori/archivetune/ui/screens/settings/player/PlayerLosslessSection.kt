/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings.player

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.FlacQuality
import moe.rukamori.archivetune.constants.PlaybackSource
import moe.rukamori.archivetune.flaccore.qbdlx.QobuzConnectionResult
import moe.rukamori.archivetune.flaccore.qbdlx.QobuzConnectionTester
import moe.rukamori.archivetune.flaccore.qbdlx.QobuzSecrets
import moe.rukamori.archivetune.flaccore.qbdlx.QobuzWebCredentialsClient
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import moe.rukamori.archivetune.ui.component.EditTextPreference
import moe.rukamori.archivetune.ui.component.EnumListPreference
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.PreferenceGroupScope
import moe.rukamori.archivetune.ui.component.SwitchPreference

@Composable
fun PlaybackSourceSelector(
    playbackSource: PlaybackSource,
    onPlaybackSourceChange: (PlaybackSource) -> Unit,
    onEnableLosslessChange: (Boolean) -> Unit,
) {
    EnumListPreference(
        title = { Text(stringResource(R.string.playback_source)) },
        icon = { Icon(painterResource(R.drawable.album), null) },
        selectedValue = playbackSource,
        onValueSelected = {
            onPlaybackSourceChange(it)
            onEnableLosslessChange(it == PlaybackSource.FLAC)
        },
        valueText = { source ->
            when (source) {
                PlaybackSource.YT_MUSIC -> stringResource(R.string.source_yt_music)
                PlaybackSource.FLAC -> stringResource(R.string.source_flac)
            }
        },
    )
}

fun PreferenceGroupScope.FlacTokenInputs(
    qobuzAppId: String,
    onQobuzAppIdChange: (String) -> Unit,
    qobuzAppSecret: String,
    onQobuzAppSecretChange: (String) -> Unit,
    qobuzUserAuthToken: String,
    onQobuzUserAuthTokenChange: (String) -> Unit,
) {
    item {
        EditTextPreference(
            title = { Text(stringResource(R.string.qobuz_app_id)) },
            icon = { Icon(painterResource(R.drawable.lock), null) },
            value = qobuzAppId,
            onValueChange = { onQobuzAppIdChange(it.filterNot(Char::isWhitespace)) },
            isMasked = true,
        )
    }
    item {
        EditTextPreference(
            title = { Text(stringResource(R.string.qobuz_app_secret)) },
            icon = { Icon(painterResource(R.drawable.lock), null) },
            value = qobuzAppSecret,
            // Vários secrets (espaço, quebra de linha, ; ou ,) são guardados separados por vírgula.
            onValueChange = { onQobuzAppSecretChange(QobuzSecrets.normalize(it)) },
            isMasked = true,
        )
    }
    item {
        var fetchStatus by remember { mutableStateOf<QobuzCredsFetchStatus>(QobuzCredsFetchStatus.Idle) }
        val scope = rememberCoroutineScope()
        val description =
            when (fetchStatus) {
                QobuzCredsFetchStatus.Idle -> stringResource(R.string.qobuz_fetch_web_credentials_desc)
                QobuzCredsFetchStatus.Loading -> stringResource(R.string.qobuz_fetch_web_credentials_loading)
                QobuzCredsFetchStatus.Success -> stringResource(R.string.qobuz_fetch_web_credentials_success)
                QobuzCredsFetchStatus.Failed -> stringResource(R.string.qobuz_fetch_web_credentials_failed)
            }
        PreferenceEntry(
            title = { Text(stringResource(R.string.qobuz_fetch_web_credentials)) },
            description = description,
            icon = { Icon(painterResource(R.drawable.cached), null) },
            isEnabled = fetchStatus != QobuzCredsFetchStatus.Loading,
            onClick = {
                fetchStatus = QobuzCredsFetchStatus.Loading
                scope.launch {
                    val client =
                        OkHttpClient
                            .Builder()
                            .connectTimeout(12, TimeUnit.SECONDS)
                            .readTimeout(20, TimeUnit.SECONDS)
                            .build()
                    val creds = QobuzWebCredentialsClient(client).fetch()
                    if (creds != null) {
                        onQobuzAppIdChange(creds.appId)
                        onQobuzAppSecretChange(creds.normalizedSecrets)
                        fetchStatus = QobuzCredsFetchStatus.Success
                    } else {
                        fetchStatus = QobuzCredsFetchStatus.Failed
                    }
                }
            },
        )
    }
    item {
        EditTextPreference(
            title = { Text(stringResource(R.string.qobuz_user_auth_token)) },
            icon = { Icon(painterResource(R.drawable.lock), null) },
            value = qobuzUserAuthToken,
            onValueChange = { onQobuzUserAuthTokenChange(it.filterNot(Char::isWhitespace)) },
            isMasked = true,
        )
    }
    item {
        var testStatus by remember {
            mutableStateOf<QobuzTestUiStatus>(QobuzTestUiStatus.Idle)
        }
        var lastTestedInputs by remember {
            mutableStateOf<Triple<String, String, String>?>(null)
        }
        var pendingHealedPair by remember {
            mutableStateOf<Pair<String, String>?>(null)
        }
        LaunchedEffect(qobuzAppId, qobuzAppSecret, qobuzUserAuthToken) {
            val current = Triple(qobuzAppId, qobuzAppSecret, qobuzUserAuthToken)
            val pending = pendingHealedPair
            if (pending != null) {
                if (qobuzAppId == pending.first && qobuzAppSecret == pending.second) {
                    pendingHealedPair = null
                    lastTestedInputs = current
                }
            } else if (lastTestedInputs != null && lastTestedInputs != current) {
                testStatus = QobuzTestUiStatus.Idle
                lastTestedInputs = null
            }
        }
        val scope = rememberCoroutineScope()
        val description =
            when (val status = testStatus) {
                QobuzTestUiStatus.Idle -> stringResource(R.string.qobuz_test_connection_desc)
                QobuzTestUiStatus.Testing -> stringResource(R.string.qobuz_test_connection_loading)
                QobuzTestUiStatus.Missing -> stringResource(R.string.qobuz_test_connection_missing)
                QobuzTestUiStatus.InvalidToken -> stringResource(R.string.qobuz_test_connection_invalid_token)
                is QobuzTestUiStatus.Connected -> {
                    val qualityLabel =
                        when {
                            status.hiRes -> stringResource(R.string.qobuz_test_tier_hires)
                            status.lossless -> stringResource(R.string.qobuz_test_tier_cd)
                            else -> stringResource(R.string.qobuz_test_tier_mp3)
                        }
                    if (status.signingValid) {
                        stringResource(R.string.qobuz_test_connection_ok, qualityLabel, status.planOrName)
                    } else {
                        stringResource(R.string.qobuz_test_connection_bad_secret, qualityLabel)
                    }
                }
                is QobuzTestUiStatus.Error -> stringResource(R.string.qobuz_test_connection_error, status.detail)
            }
        PreferenceEntry(
            title = { Text(stringResource(R.string.qobuz_test_connection)) },
            description = description,
            icon = { Icon(painterResource(R.drawable.check), null) },
            isEnabled = testStatus != QobuzTestUiStatus.Testing,
            onClick = {
                testStatus = QobuzTestUiStatus.Testing
                val testedInputs = Triple(qobuzAppId, qobuzAppSecret, qobuzUserAuthToken)
                scope.launch {
                    val client =
                        OkHttpClient
                            .Builder()
                            .connectTimeout(12, TimeUnit.SECONDS)
                            .readTimeout(20, TimeUnit.SECONDS)
                            .build()
                    val result =
                        QobuzConnectionTester(client).test(
                            appId = testedInputs.first,
                            appSecretRaw = testedInputs.second,
                            userAuthToken = testedInputs.third,
                            tryWebCredentialsFallback = true,
                        )
                    testStatus =
                        when (result) {
                            QobuzConnectionResult.MissingCredentials -> {
                                lastTestedInputs = testedInputs
                                QobuzTestUiStatus.Missing
                            }
                            QobuzConnectionResult.InvalidToken -> {
                                lastTestedInputs = testedInputs
                                QobuzTestUiStatus.InvalidToken
                            }
                            is QobuzConnectionResult.Connected -> {
                                val healed = result.healedCredentials
                                if (healed != null) {
                                    pendingHealedPair = healed.appId to healed.normalizedSecrets
                                    lastTestedInputs = Triple(healed.appId, healed.normalizedSecrets, testedInputs.third)
                                    onQobuzAppIdChange(healed.appId)
                                    onQobuzAppSecretChange(healed.normalizedSecrets)
                                } else {
                                    lastTestedInputs = testedInputs
                                }
                                val label =
                                    listOfNotNull(
                                        result.account.plan?.takeIf(String::isNotBlank),
                                        result.account.country?.takeIf(String::isNotBlank),
                                    ).joinToString(" · ").ifBlank { result.account.name.ifBlank { "Qobuz" } }
                                QobuzTestUiStatus.Connected(
                                    hiRes = result.account.hiRes,
                                    lossless = result.account.lossless,
                                    signingValid = result.signingValid,
                                    planOrName = label,
                                )
                            }
                            is QobuzConnectionResult.Error -> {
                                lastTestedInputs = testedInputs
                                QobuzTestUiStatus.Error(result.detail)
                            }
                        }
                }
            },
        )
    }
}

private enum class QobuzCredsFetchStatus { Idle, Loading, Success, Failed }

private sealed interface QobuzTestUiStatus {
    data object Idle : QobuzTestUiStatus
    data object Testing : QobuzTestUiStatus
    data object Missing : QobuzTestUiStatus
    data object InvalidToken : QobuzTestUiStatus
    data class Connected(
        val hiRes: Boolean,
        val lossless: Boolean,
        val signingValid: Boolean,
        val planOrName: String,
    ) : QobuzTestUiStatus
    data class Error(val detail: String) : QobuzTestUiStatus
}

@Composable
internal fun PlayerLosslessSection(
    state: PlayerSettingsUiState,
    actions: PlayerSettingsUiActions,
    modifier: Modifier = Modifier,
) {
    PreferenceGroup(
        title = stringResource(R.string.lossless_integration),
        modifier = modifier,
    ) {
        item {
            PlaybackSourceSelector(
                playbackSource = state.playbackSource,
                onPlaybackSourceChange = actions.onPlaybackSourceChange,
                onEnableLosslessChange = actions.onEnableLosslessChange,
            )
        }
        if (state.playbackSource == PlaybackSource.FLAC) {
            item {
                EnumListPreference(
                    title = { Text(stringResource(R.string.flac_streaming_quality)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    selectedValue = state.flacStreamingQuality,
                    onValueSelected = actions.onFlacStreamingQualityChange,
                    valueText = { quality ->
                        when (quality) {
                            FlacQuality.CD -> stringResource(R.string.flac_quality_cd)
                            FlacQuality.HI_RES -> stringResource(R.string.flac_quality_hi_res)
                            FlacQuality.MAX -> stringResource(R.string.flac_quality_max)
                        }
                    },
                )
            }
            item {
                EnumListPreference(
                    title = { Text(stringResource(R.string.flac_download_quality)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    selectedValue = state.flacDownloadQuality,
                    onValueSelected = actions.onFlacDownloadQualityChange,
                    valueText = { quality ->
                        when (quality) {
                            FlacQuality.CD -> stringResource(R.string.flac_quality_cd)
                            FlacQuality.HI_RES -> stringResource(R.string.flac_quality_hi_res)
                            FlacQuality.MAX -> stringResource(R.string.flac_quality_max)
                        }
                    },
                )
            }
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.memory_cache_toggle)) },
                    icon = { Icon(painterResource(R.drawable.cached), null) },
                    checked = state.memoryCacheToggle,
                    onCheckedChange = actions.onMemoryCacheToggleChange,
                )
            }
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.select_flac_download_folder)) },
                    description = state.flacFolderPath,
                    icon = { Icon(painterResource(R.drawable.snippet_folder), null) },
                    onClick = actions.onSelectFlacDownloadFolder,
                )
            }
            FlacTokenInputs(
                qobuzAppId = state.qobuzAppId,
                onQobuzAppIdChange = actions.onQobuzAppIdChange,
                qobuzAppSecret = state.qobuzAppSecret,
                onQobuzAppSecretChange = actions.onQobuzAppSecretChange,
                qobuzUserAuthToken = state.qobuzUserAuthToken,
                onQobuzUserAuthTokenChange = actions.onQobuzUserAuthTokenChange,
            )
        } else {
            item {
                EnumListPreference(
                    title = { Text(stringResource(R.string.audio_quality)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    selectedValue = state.audioQuality,
                    onValueSelected = actions.onAudioQualityChange,
                    valueText = { quality ->
                        when (quality) {
                            AudioQuality.AUTO -> stringResource(R.string.audio_quality_auto)
                            AudioQuality.HIGH -> stringResource(R.string.audio_quality_high)
                            AudioQuality.LOW -> stringResource(R.string.audio_quality_low)
                            AudioQuality.HIGHEST -> stringResource(R.string.audio_quality_highest)
                        }
                    },
                )
            }
        }
    }
}
