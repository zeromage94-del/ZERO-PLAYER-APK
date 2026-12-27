/*
 * YumaPlayer (2026) | Original work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.scaffold

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import re.muwmix.yuma.ui.scaffold.accountmenu.TopBarAccountAnchor
import re.muwmix.yuma.ui.scaffold.accountmenu.TopBarAccountDropdownMenu
import re.muwmix.yuma.ui.scaffold.accountmenu.TopBarAccountMenuContent

@Composable
fun HomeTopBarAccountMenu(
    avatarUrl: String?,
    accountName: String,
    hasUpdate: Boolean,
    onNavigateProfile: () -> Unit,
    onNavigateHistory: () -> Unit,
    onNavigateNewRelease: () -> Unit,
    onNavigateSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        TopBarAccountAnchor(
            avatarUrl = avatarUrl,
            hasBadge = hasUpdate,
            onClick = { expanded = !expanded },
        )

        TopBarAccountDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            TopBarAccountMenuContent(
                avatarUrl = avatarUrl,
                accountName = accountName,
                hasUpdate = hasUpdate,
                onNavigateProfile = {
                    expanded = false
                    onNavigateProfile()
                },
                onNavigateHistory = {
                    expanded = false
                    onNavigateHistory()
                },
                onNavigateNewRelease = {
                    expanded = false
                    onNavigateNewRelease()
                },
                onNavigateSettings = {
                    expanded = false
                    onNavigateSettings()
                },
            )
        }
    }
}
