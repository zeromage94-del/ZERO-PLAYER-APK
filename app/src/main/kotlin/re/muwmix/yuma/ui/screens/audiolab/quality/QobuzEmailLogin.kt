package re.muwmix.yuma.ui.screens.audiolab.quality

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.EditTextPreference
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroupScope
import re.muwmix.yuma.viewmodels.QobuzAccountUiState
import re.muwmix.yuma.viewmodels.QobuzLoginError

/**
 * Conexão da conta Qobuz por e-mail e senha. A senha só vive na memória da tela até o login;
 * o app guarda apenas o token devolvido pelo Qobuz. O token colado continua com prioridade.
 */
internal fun PreferenceGroupScope.QobuzEmailLoginInputs(
    state: QobuzAccountUiState,
    onConnect: (email: String, password: String) -> Unit,
    onDisconnect: () -> Unit,
) {
    if (state.connectedEmail.isNotBlank()) {
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.qobuz_disconnect)) },
                description = stringResource(R.string.qobuz_connected_as, state.connectedEmail),
                icon = { Icon(painterResource(R.drawable.logout), null) },
                isEnabled = !state.isLoading,
                onClick = onDisconnect,
            )
        }
        return
    }
    item {
        var email by rememberSaveable { mutableStateOf("") }
        var password by rememberSaveable { mutableStateOf("") }
        EditTextPreference(
            title = { Text(stringResource(R.string.qobuz_email)) },
            icon = { Icon(painterResource(R.drawable.person), null) },
            value = email,
            onValueChange = { email = it.trim() },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
        )
        EditTextPreference(
            title = { Text(stringResource(R.string.qobuz_password)) },
            icon = { Icon(painterResource(R.drawable.lock), null) },
            value = password,
            onValueChange = { password = it },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            isMasked = true,
        )
        val description =
            when {
                state.isLoading -> stringResource(R.string.qobuz_login_connecting)
                state.error == QobuzLoginError.INVALID_CREDENTIALS -> stringResource(R.string.qobuz_login_invalid)
                state.error == QobuzLoginError.FREE_ACCOUNT -> stringResource(R.string.qobuz_login_free)
                state.error == QobuzLoginError.GENERIC_ERROR -> stringResource(R.string.qobuz_login_error)
                else -> stringResource(R.string.qobuz_login_desc)
            }
        PreferenceEntry(
            title = { Text(stringResource(R.string.qobuz_connect)) },
            description = description,
            icon = { Icon(painterResource(R.drawable.login), null) },
            isEnabled = !state.isLoading && email.isNotBlank() && password.isNotEmpty(),
            onClick = {
                onConnect(email, password)
                password = ""
            },
        )
    }
}
