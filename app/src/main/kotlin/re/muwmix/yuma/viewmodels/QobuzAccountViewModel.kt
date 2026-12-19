// YumaPlayer (2026) | Original work by MuwMix / GPL-3.0 License

package re.muwmix.yuma.viewmodels

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import re.muwmix.yuma.flaccore.qbdlx.QobuzAccountConnector
import re.muwmix.yuma.flaccore.qbdlx.QobuzLoginResult

enum class QobuzLoginError {
    INVALID_CREDENTIALS,
    FREE_ACCOUNT,
    GENERIC_ERROR,
}

@Immutable
data class QobuzAccountUiState(
    val connectedEmail: String = "",
    val isLoading: Boolean = false,
    val error: QobuzLoginError? = null,
)

/** Login por e-mail/senha da conta Qobuz. Não mexe no token colado nas configurações. */
@HiltViewModel
class QobuzAccountViewModel @Inject constructor(
    private val connector: QobuzAccountConnector,
) : ViewModel() {
    private val _uiState = MutableStateFlow(QobuzAccountUiState())
    val uiState: StateFlow<QobuzAccountUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val email = connector.connectedEmail().orEmpty()
            _uiState.update { it.copy(connectedEmail = email) }
        }
    }

    fun connect(email: String, password: String) {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            when (val result = connector.connect(email, password)) {
                is QobuzLoginResult.Success -> {
                    val resolvedEmail = result.email?.takeIf { it.isNotBlank() } ?: email.trim()
                    _uiState.update { it.copy(connectedEmail = resolvedEmail, isLoading = false, error = null) }
                }
                QobuzLoginResult.InvalidCredentials ->
                    _uiState.update { it.copy(isLoading = false, error = QobuzLoginError.INVALID_CREDENTIALS) }
                QobuzLoginResult.FreeAccount ->
                    _uiState.update { it.copy(isLoading = false, error = QobuzLoginError.FREE_ACCOUNT) }
                QobuzLoginResult.Error ->
                    _uiState.update { it.copy(isLoading = false, error = QobuzLoginError.GENERIC_ERROR) }
            }
        }
    }

    fun disconnect() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            connector.disconnect()
            _uiState.update { it.copy(connectedEmail = "", isLoading = false, error = null) }
        }
    }
}
