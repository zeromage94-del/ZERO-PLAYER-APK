/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ai.AiModelOption
import moe.rukamori.archivetune.ai.AiServiceConfig
import moe.rukamori.archivetune.ai.AiTextService
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.constants.AiApiValidationStatusKey
import moe.rukamori.archivetune.utils.dataStore
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

data class AiIntegrationActionState(
    val isTesting: Boolean = false,
    val isFetchingModels: Boolean = false,
    val errorMessage: String? = null,
)

private const val MaxInlineErrorLength = 140

@HiltViewModel
class AiIntegrationSettingsViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val credentialStore: OpenRouterCredentialStore,
    ) : ViewModel() {
        private val _actionState = MutableStateFlow(AiIntegrationActionState())
        val actionState: StateFlow<AiIntegrationActionState> = _actionState.asStateFlow()

        private val _events = MutableSharedFlow<String>()
        val events: SharedFlow<String> = _events.asSharedFlow()

        private val _availableModels = MutableStateFlow<List<AiModelOption>>(emptyList())
        val availableModels: StateFlow<List<AiModelOption>> = _availableModels.asStateFlow()
        private var saveJob: Job? = null
        private var fetchModelsJob: Job? = null
        private val fetchModelsRequestId = AtomicInteger()

        fun clearAvailableModels() {
            fetchModelsRequestId.incrementAndGet()
            fetchModelsJob?.cancel()
            fetchModelsJob = null
            _availableModels.value = emptyList()
            _actionState.value =
                _actionState.value.copy(
                    isFetchingModels = false,
                    errorMessage = null,
                )
        }

        fun clearError() {
            _actionState.value = _actionState.value.copy(errorMessage = null)
        }

        fun saveApiKey(apiKey: String) {
            val previousSave = saveJob
            saveJob = viewModelScope.launch(Dispatchers.IO) {
                previousSave?.join()
                credentialStore.save(apiKey)
                context.dataStore.edit { prefs ->
                    prefs[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
                }
            }
            clearAvailableModels()
        }

        /** Remove a credencial cifrada, o status de validação e a lista de modelos carregada. */
        fun removeApiKey() {
            val previousSave = saveJob
            saveJob = viewModelScope.launch(Dispatchers.IO) {
                previousSave?.join()
                credentialStore.clear()
                context.dataStore.edit { prefs ->
                    prefs[AiApiValidationStatusKey] = AiApiValidationStatus.UNKNOWN.name
                }
            }
            clearAvailableModels()
        }

        fun fetchModels() {
            if (fetchModelsJob?.isActive == true) return
            val requestId = fetchModelsRequestId.incrementAndGet()
            fetchModelsJob =
                viewModelScope.launch(Dispatchers.IO) {
                    _actionState.value =
                        _actionState.value.copy(
                            isFetchingModels = true,
                            errorMessage = null,
                        )
                    _availableModels.value = emptyList()
                    try {
                        saveJob?.join()
                        val config = AiServiceConfig(apiKey = credentialStore.apiKey().orEmpty(), model = "")
                        val models = AiTextService.fetchModels(config)
                        if (requestId == fetchModelsRequestId.get()) {
                            _availableModels.value = models
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (requestId == fetchModelsRequestId.get()) {
                            _actionState.value =
                                _actionState.value.copy(
                                    errorMessage = e.shortMessage(context.getString(R.string.ai_model_fetch_failed)),
                                )
                        }
                    } finally {
                        if (requestId == fetchModelsRequestId.get()) {
                            _actionState.value = _actionState.value.copy(isFetchingModels = false)
                            fetchModelsJob = null
                        }
                    }
                }
        }

        fun testApi() {
            if (_actionState.value.isTesting) return
            viewModelScope.launch(Dispatchers.IO) {
                _actionState.value =
                    _actionState.value.copy(
                        isTesting = true,
                        errorMessage = null,
                    )
                try {
                    saveJob?.join()
                    AiTextService.test(context.readOpenRouterConfig())
                    context.dataStore.edit { prefs ->
                        prefs[AiApiValidationStatusKey] = AiApiValidationStatus.SUCCESS.name
                    }
                    _actionState.value = _actionState.value.copy(errorMessage = null)
                    _events.emit(context.getString(R.string.ai_api_connected))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val status =
                        if ((e as? AiServiceException)?.isTransient == true) {
                            AiApiValidationStatus.UNKNOWN
                        } else {
                            AiApiValidationStatus.FAILED
                        }
                    context.dataStore.edit { prefs -> prefs[AiApiValidationStatusKey] = status.name }
                    _actionState.value =
                        _actionState.value.copy(
                            errorMessage = e.shortMessage(context.getString(R.string.ai_api_test_failed)),
                        )
                } finally {
                    _actionState.value = _actionState.value.copy(isTesting = false)
                }
            }
        }

        private fun Throwable.shortMessage(fallback: String): String {
            val raw = localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
            val message =
                raw
                    .lineSequence()
                    .firstOrNull { it.isNotBlank() }
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    .orEmpty()
                    .ifBlank { fallback }
                    .removePrefix("AI API failed ")
                    .replace(Regex("^\\((\\d{3})\\):\\s*"), "HTTP $1: ")
            return if (message.length <= MaxInlineErrorLength) {
                message
            } else {
                message.take(MaxInlineErrorLength).trimEnd() + "..."
            }
        }
    }
