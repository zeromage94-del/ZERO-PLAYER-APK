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
    onDismiss: () -> Unit,
) {
    val selectedBackend = remember(selectedBackendId) { CommunityBackend.fromId(selectedBackendId) }
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var healthResults by remember { mutableStateOf<List<CommunityBackendHealthChecker.Result>>(emptyList()) }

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
                                    CommunityBackendHealthChecker.Status.REACHABLE -> "◐"
                                    CommunityBackendHealthChecker.Status.OFFLINE -> "○"
                                }
                            val lat = res.latencyMs?.let { "${it}ms" } ?: res.message
                            "$icon ${res.target.backend.displayName}: ${res.status.name} ($lat)"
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
                            healthResults = CommunityBackendHealthChecker().checkAll(customServerUrl)
                            testing = false
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(SettingsDimensions.SegmentGap))
    }
}
