/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewMenuItem
import re.muwmix.yuma.ui.component.YumaSwitch

/** Ação da tela que abriu o menu, como "Alterar capa". Com [isChecked] vira uma chave liga/desliga. */
@Immutable
class CollectionMenuAction(
    val label: String,
    @param:DrawableRes val iconRes: Int,
    val detail: String? = null,
    val isChecked: Boolean? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun CollectionMenuActionList(actions: List<CollectionMenuAction>) {
    MenuSurfaceSection {
        actions.forEachIndexed { index, action ->
            NewMenuItem(
                headlineContent = { Text(action.label) },
                leadingContent = { Icon(painterResource(action.iconRes), contentDescription = null) },
                supportingContent = action.detail?.let { detail -> { Text(detail) } },
                trailingContent = action.isChecked?.let { checked -> { YumaSwitch(checked = checked, onCheckedChange = null) } },
                onClick = action.onClick,
                index = index,
                count = actions.size,
                modifier =
                    if (action.isChecked == null) {
                        Modifier
                    } else {
                        Modifier.semantics(mergeDescendants = true) {
                            role = Role.Switch
                            toggleableState = ToggleableState(action.isChecked)
                        }
                    },
            )
        }
    }
}
