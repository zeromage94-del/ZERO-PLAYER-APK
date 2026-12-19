/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import re.muwmix.yuma.ui.component.GlassDefaults
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.IconButton
import re.muwmix.yuma.ui.component.InfoLabel
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.SwitchPreference
import re.muwmix.yuma.ui.component.TextFieldDialog
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.theme.ThemePreviews
import re.muwmix.yuma.ui.theme.TestThemeWrapper
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.ui.settings.SettingsDimensions
import androidx.navigation.compose.rememberNavController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntegrationScreen(navController: NavController) {
    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.integration)) },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
    ) {
        PreferenceGroup(title = "Integrações ativas") {
            item {
                PreferenceEntry(
                    title = { Text("Integração de IA") },
                    description = "Tradução de letras e recursos de inteligência artificial.",
                    icon = { Icon(painterResource(R.drawable.token), null) },
                    onClick = { navController.navigate(SettingsRoutes.AI_INTEGRATION) },
                    showChevron = true,
                )
            }
            item {
                PreferenceEntry(
                    title = { Text("Central de serviços") },
                    description = "Gerenciar YouTube Music, Spotify e Qobuz.",
                    icon = { Icon(painterResource(R.drawable.music_note), null) },
                    onClick = { navController.navigate(SettingsRoutes.SERVICES) },
                    showChevron = true,
                )
            }
        }
    }
}

@ThemePreviews
@Composable
private fun IntegrationScreenPreview() {
    TestThemeWrapper {
        IntegrationScreen(navController = rememberNavController())
    }
}
