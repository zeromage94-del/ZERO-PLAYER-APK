/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.audiolab.quality

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.flaccore.community.CommunityBackend
import re.muwmix.yuma.flaccore.community.CommunityBackendHealthChecker
import re.muwmix.yuma.ui.component.EditTextPreference
import re.muwmix.yuma.ui.component.ListPreference
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.SwitchPreference
import re.muwmix.yuma.ui.settings.SettingsDimensions

private val COMMUNITY_REGIONS = listOf("US", "BR", "FR", "NL", "NZ", "JP", "GB", "DE")

@Composable
internal fun CommunityLosslessConfigSheet(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    selectedBackendId: String,
    onSelectedBackendChange: (String) -> Unit,
    region: String,
    onRegionChange: (String) -> Unit,
    customServerUrl: String,
    onCustomServerUrlChange: (String) -> Unit,
    monochromeSessionToken: String,
    monochromeSessionExpiresSec: Long,
    onMonochromeSessionChange: (session: String, expiresSec: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedBackend = remember(selectedBackendId) { CommunityBackend.fromId(selectedBackendId) }
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var healthResults by remember { mutableStateOf<List<CommunityBackendHealthChecker.Result>>(emptyList()) }
    var showMonochromeDialog by remember { mutableStateOf(false) }

    val nowSec = System.currentTimeMillis() / 1000L
    val sessionRemainingMin = if (monochromeSessionToken.isNotBlank() && monochromeSessionExpiresSec > nowSec + 60L) {
        ((monochromeSessionExpiresSec - nowSec) / 60L).coerceAtLeast(1L)
    } else {
        0L
    }
    val sessionActive = monochromeSessionToken.isNotBlank() && (monochromeSessionExpiresSec == 0L || sessionRemainingMin > 0L)

    if (showMonochromeDialog) {
        MonochromeSessionDialog(
            onSessionReady = { session, expiresSec ->
                onMonochromeSessionChange(session, expiresSec)
                if (!enabled) onEnabledChange(true)
                showMonochromeDialog = false
            },
            onDismiss = { showMonochromeDialog = false },
        )
    }

    QualityConfigSheetShell(
        title = stringResource(R.string.community_config_title),
        subtitle = stringResource(R.string.community_config_subtitle),
        onDismiss = onDismiss,
    ) {
        PreferenceGroup(horizontalPadding = 0.dp) {
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.community_enable)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                )
            }
            item {
                val sessionDesc = if (sessionActive) {
                    if (sessionRemainingMin >= 60L) {
                        stringResource(R.string.monochrome_session_active_hours, (sessionRemainingMin / 60L).toInt())
                    } else {
                        stringResource(R.string.monochrome_session_active_mins, sessionRemainingMin.toInt())
                    }
                } else {
                    stringResource(R.string.monochrome_session_inactive_desc)
                }
                PreferenceEntry(
                    title = { Text(stringResource(R.string.monochrome_session_title)) },
                    description = sessionDesc,
                    icon = { Icon(painterResource(if (sessionActive) R.drawable.check else R.drawable.lock), null) },
                    onClick = { showMonochromeDialog = true },
                )
            }
            item {
                ListPreference(
                    title = { Text(stringResource(R.string.community_backend_title)) },
                    icon = { Icon(painterResource(R.drawable.cached), null) },
                    selectedValue = selectedBackend,
                    values = CommunityBackend.entries,
                    valueText = { backend -> "${backend.displayName} (${backend.originProject})" },
                    onValueSelected = { backend -> onSelectedBackendChange(backend.id) },
                )
            }
            item {
                ListPreference(
                    title = { Text(stringResource(R.string.community_region_title)) },
                    icon = { Icon(painterResource(R.drawable.language), null) },
                    selectedValue = region.ifBlank { "US" },
                    values = COMMUNITY_REGIONS,
                    valueText = { it },
                    onValueSelected = onRegionChange,
                )
            }
            item {
                EditTextPreference(
                    title = { Text(stringResource(R.string.community_custom_server_title)) },
                    icon = { Icon(painterResource(R.drawable.link), null) },
                    value = customServerUrl,
                    onValueChange = { onCustomServerUrlChange(it.trim()) },
                )
            }
        }
        Spacer(Modifier.height(SettingsDimensions.SegmentGap))
        PreferenceGroup(horizontalPadding = 0.dp) {
            item {
                val summary =
                    when {
                        testing -> stringResource(R.string.community_health_check_running)
                        healthResults.isEmpty() -> stringResource(R.string.community_health_check_desc)
                        else -> healthResults.joinToString("\n") { res ->
                            val icon =
                                when (res.status) {
                                    CommunityBackendHealthChecker.Status.ONLINE -> "●"
                                    CommunityBackendHealthChecker.Status.NEEDS_SESSION -> "◐"
                                    CommunityBackendHealthChecker.Status.OFFLINE -> "○"
                                }
                            val label =
                                when (res.status) {
                                    CommunityBackendHealthChecker.Status.ONLINE -> "ONLINE (${res.message})"
                                    CommunityBackendHealthChecker.Status.NEEDS_SESSION -> "SESSÃO (${res.message})"
                                    CommunityBackendHealthChecker.Status.OFFLINE -> "OFFLINE (${res.message})"
                                }
                            "$icon ${res.target.backend.displayName}: $label"
                        }
                    }
                PreferenceEntry(
                    title = { Text(stringResource(R.string.community_health_check_title)) },
                    description = summary,
                    icon = { Icon(painterResource(R.drawable.check), null) },
                    isEnabled = !testing,
                    onClick = {
                        testing = true
                        scope.launch {
                            healthResults = CommunityBackendHealthChecker().checkAll(
                                customServerUrl = customServerUrl,
                                monochromeSessionToken = monochromeSessionToken,
                                monochromeSessionExpiresSec = monochromeSessionExpiresSec,
                            )
                            testing = false
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(SettingsDimensions.SegmentGap))
    }
}
