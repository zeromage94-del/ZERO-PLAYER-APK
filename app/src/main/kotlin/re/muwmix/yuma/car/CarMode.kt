/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.car

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Se a tela do modo carro está aberta. Vive no processo porque o carro pode conectar antes de o app abrir. */
object CarMode {
    private val _isOpen = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    @Volatile
    private var openedByCar = false

    fun open() {
        openedByCar = false
        _isOpen.value = true
    }

    fun close() {
        _isOpen.value = false
    }

    fun onCarConnected() {
        if (_isOpen.value) return
        openedByCar = true
        _isOpen.value = true
    }

    /** Fecha só a tela que o próprio carro abriu. */
    fun onCarDisconnected() {
        if (openedByCar) close()
    }
}
