package re.muwmix.yuma.ui.component

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import re.muwmix.yuma.LocalAnimationsDisabled

/**
 * Animação de item para listas longas (Top, Playlists automáticas, Downloads, Biblioteca): só o
 * reposicionamento é animado. Fade-in/out em centenas de itens na primeira carga (ou num filtro) custava
 * frames; com as animações desligadas nas configurações não há animação alguma.
 */
@Composable
fun LazyItemScope.longListItemAnimation(): Modifier =
    if (LocalAnimationsDisabled.current) {
        Modifier
    } else {
        Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
    }
