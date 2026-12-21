/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * O YouTube Music respondeu LOGIN_REQUIRED mesmo com o cookie salvo: a sessão expirou. Antes o player
 * só falhava em silêncio, em loop; agora a interface avisa uma vez para o usuário entrar de novo.
 */
object YtmSessionHealth {
    private val _expired = MutableStateFlow(false)
    val expired: StateFlow<Boolean> = _expired.asStateFlow()

    fun reportLoginRequiredWhileLoggedIn() {
        _expired.value = true
    }

    /** Aviso mostrado (ou sessão renovada): não repete até o próximo LOGIN_REQUIRED. */
    fun acknowledge() {
        _expired.value = false
    }
}
