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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CommunityCustomServerApiKeyKey
import re.muwmix.yuma.constants.CommunityCustomServerUrlKey
import re.muwmix.yuma.constants.CommunityLosslessBackendKey
import re.muwmix.yuma.constants.CommunityLosslessRegionKey
import re.muwmix.yuma.constants.DefaultCommunityLossless
import re.muwmix.yuma.constants.EnableCommunityLosslessKey
import re.muwmix.yuma.flaccore.community.CommunityBackend
import re.muwmix.yuma.flaccore.community.CommunityBackendHealthChecker
import re.muwmix.yuma.lossless.CommunitySourceState
import re.muwmix.yuma.ui.component.EditTextPreference
import re.muwmix.yuma.ui.component.ListPreference
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.SwitchPreference
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.utils.rememberCommunitySourceState
import re.muwmix.yuma.utils.rememberPreference

private val COMMUNITY_REGIONS = listOf("US", "BR", "FR", "NL", "NZ", "JP", "GB", "DE")

@Composable
internal fun CommunityLosslessConfigSheet(
    onDismiss: () -> Unit,
) {
    val state = rememberCommunitySourceState()
    val actions = rememberCommunityLosslessActions()
    val (enabled, onEnabledChange) = rememberPreference(EnableCommunityLosslessKey, DefaultCommunityLossless)
    val (selectedBackendId, onSelectedBackendChange) = rememberPreference(CommunityLosslessBackendKey, CommunityBackend.AUTO.id)
    val (region, onRegionChange) = rememberPreference(CommunityLosslessRegionKey, "US")
    val (customServerUrl, onCustomServerUrlChange) = rememberPreference(CommunityCustomServerUrlKey, "")
    val (customServerApiKey, onCustomServerApiKeyChange) = rememberPreference(CommunityCustomServerApiKeyKey, "")
    val selectedBackend = remember(selectedBackendId) { CommunityBackend.fromId(selectedBackendId) }

    QualityConfigSheetShell(
        title = stringResource(R.string.provider_monochrome),
        subtitle = stringResource(R.string.community_config_subtitle),
        onDismiss = onDismiss,
    ) {
        PreferenceGroup(horizontalPadding = 0.dp) {
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.community_enable)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    checked = enabled,
                    onCheckedChange = { on -> if (on) actions.turnOn() else onEnabledChange(false) },
                )
            }
            item {
                val isActive = state is CommunitySourceState.Active
                PreferenceEntry(
                    title = {
                        Text(stringResource(if (isActive) R.string.monochrome_renew_session else R.string.monochrome_activate_session))
                    },
                    description = stringResource(R.string.monochrome_session_exchanging).takeIf { actions.isActivating }
                        ?: communityStatusText(state).takeIf { isActive }
                        ?: stringResource(R.string.monochrome_session_inactive_desc),
                    icon = { Icon(painterResource(if (isActive) R.drawable.check else R.drawable.lock), null) },
                    isEnabled = !actions.isActivating,
                    onClick = actions::activateSession,
                )
            }
            item {
                ListPreference(
                    title = { Text(stringResource(R.string.community_backend_title)) },
                    icon = { Icon(painterResource(R.drawable.cached), null) },
                    selectedValue = selectedBackend,
                    values = CommunityBackend.entries,
                    valueText = { backend -> communityBackendLabel(backend) },
                    onValueSelected = { backend -> onSelectedBackendChange(backend.id) },
                )
            }
            if (selectedBackend == CommunityBackend.CUSTOM || customServerUrl.isNotBlank()) {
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
            }
            item {
                EditTextPreference(
                    title = { Text(stringResource(R.string.community_custom_server_title)) },
                    icon = { Icon(painterResource(R.drawable.link), null) },
                    value = customServerUrl,
                    onValueChange = { onCustomServerUrlChange(it.trim()) },
                )
            }
            if (selectedBackend == CommunityBackend.CUSTOM || customServerUrl.isNotBlank()) {
                item {
                    EditTextPreference(
                        title = { Text(stringResource(R.string.community_custom_server_api_key_title)) },
                        icon = { Icon(painterResource(R.drawable.lock), null) },
                        value = customServerApiKey,
                        onValueChange = { onCustomServerApiKeyChange(it.trim()) },
                    )
                }
            }
        }
        Spacer(Modifier.height(SettingsDimensions.SegmentGap))
        PreferenceGroup(horizontalPadding = 0.dp) {
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.community_health_check_title)) },
                    description = when {
                        actions.isTesting -> stringResource(R.string.community_health_check_running)
                        actions.testResults.isEmpty() -> stringResource(R.string.community_health_check_desc)
                        else -> testSummary(actions.testResults)
                    },
                    icon = { Icon(painterResource(R.drawable.sync), null) },
                    isEnabled = !actions.isTesting,
                    onClick = actions::testServers,
                )
            }
        }
        Spacer(Modifier.height(SettingsDimensions.SegmentGap))
    }
}

@Composable
private fun testSummary(results: List<CommunityBackendHealthChecker.Result>): String {
    val lines = results.map { result ->
        val status = stringResource(
            when (result.status) {
                CommunityBackendHealthChecker.Status.ONLINE -> R.string.community_server_online
                CommunityBackendHealthChecker.Status.NEEDS_SESSION -> R.string.community_server_needs_session
                CommunityBackendHealthChecker.Status.OFFLINE -> R.string.community_server_offline
            },
        )
        val latency = result.latencyMs?.let { " · $it ms" }.orEmpty()
        "${communityBackendLabel(result.target.backend)}: $status$latency"
    }
    return lines.joinToString("\n")
}
