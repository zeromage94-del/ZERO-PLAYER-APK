/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.utils

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState

/** A linha inteira é a chave: o TalkBack lê "ligado" ou "desligado" junto do nome. Vem antes do modificador de toque. */
fun Modifier.switchRowSemantics(
    checked: Boolean,
    role: Role = Role.Switch,
): Modifier =
    semantics {
        this.role = role
        toggleableState = ToggleableState(checked)
    }

/** Uma opção entre várias: o TalkBack lê qual está escolhida. Vem antes do modificador de toque. */
fun Modifier.optionRowSemantics(selected: Boolean): Modifier =
    semantics {
        role = Role.RadioButton
        this.selected = selected
    }

/** A chave desenhada dentro de uma linha que já é a chave: sem isto o TalkBack para duas vezes, a segunda sem nome. */
fun Modifier.hiddenFromTalkBack(): Modifier = clearAndSetSemantics { }
