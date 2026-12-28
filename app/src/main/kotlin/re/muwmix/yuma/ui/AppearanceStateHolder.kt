package re.muwmix.yuma.ui

import android.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import re.muwmix.yuma.data.repository.SettingsRepository
import re.muwmix.yuma.ui.state.PlayerUiState
import java.util.Collections

class AppearanceStateHolder(
    private val coroutineScope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val uiStateProvider: () -> PlayerUiState,
    private val updateUiState: ((PlayerUiState) -> PlayerUiState) -> Unit,
) {
    @Volatile
    private var hasExtractedColors = false

    private val userModified = Collections.synchronizedSet(HashSet<String>())

    init {
        // Lê SharedPreferences fora da Main Thread para eliminar StrictMode DiskReadViolation (~192 ms) no primeiro frame.
        coroutineScope.launch(Dispatchers.IO) {
            val blur = settingsRepository.isBlurBackgroundEnabled()
            val autoDownload = settingsRepository.isAutoDownloadLyricsEnabled()
            val immersive = settingsRepository.isImmersiveEnabled()
            val showCodec = settingsRepository.isShowCodecInfoEnabled()
            val coverGlow = settingsRepository.isAlbumCoverGlowEnabled()
            val liveBackground = settingsRepository.isLiveBackgroundEnabled()
            val firstLaunch = settingsRepository.isFirstLaunch()
            updateUiState { current ->
                current.copy(
                    isBlurBackgroundEnabled = if (FIELD_BLUR in userModified) current.isBlurBackgroundEnabled else blur,
                    isAutoDownloadEnabled = if (FIELD_AUTO_DOWNLOAD in userModified) current.isAutoDownloadEnabled else autoDownload,
                    isImmersiveEnabled = if (FIELD_IMMERSIVE in userModified) current.isImmersiveEnabled else immersive,
                    showCodecInfo = if (FIELD_CODEC_INFO in userModified) current.showCodecInfo else showCodec,
                    isAlbumCoverGlowEnabled = if (FIELD_COVER_GLOW in userModified) current.isAlbumCoverGlowEnabled else coverGlow,
                    isLiveBackgroundEnabled = if (FIELD_LIVE_BG in userModified) current.isLiveBackgroundEnabled else liveBackground,
                    shouldShowWelcome = if (FIELD_WELCOME in userModified) current.shouldShowWelcome else firstLaunch,
                )
            }
        }

        coroutineScope.launch {
            val colors = settingsRepository.playerColorsFlow
                .catch { }
                .firstOrNull() ?: return@launch

            if (!hasExtractedColors && (colors.vibrant != null || colors.darkMuted != null || colors.gradient != null)) {
                updateUiState { current ->
                    val isDefault = current.vibrantColor == Color.WHITE &&
                        current.darkMutedColor == Color.parseColor("#282828") &&
                        current.gradientColor == Color.parseColor("#121212")
                    if (isDefault && !hasExtractedColors) {
                        current.copy(
                            vibrantColor = colors.vibrant ?: current.vibrantColor,
                            darkMutedColor = colors.darkMuted ?: current.darkMutedColor,
                            gradientColor = colors.gradient ?: current.gradientColor,
                        )
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun setAutoDownloadEnabled(enabled: Boolean) {
        userModified.add(FIELD_AUTO_DOWNLOAD)
        settingsRepository.setAutoDownloadLyricsEnabled(enabled)
        updateUiState { it.copy(isAutoDownloadEnabled = enabled) }
    }

    fun toggleAutoDownload() {
        setAutoDownloadEnabled(!uiStateProvider().isAutoDownloadEnabled)
    }

    fun setBlurBackgroundEnabled(enabled: Boolean) {
        userModified.add(FIELD_BLUR)
        settingsRepository.setBlurBackgroundEnabled(enabled)
        updateUiState { it.copy(isBlurBackgroundEnabled = enabled) }
    }

    fun setImmersiveEnabled(enabled: Boolean) {
        userModified.add(FIELD_IMMERSIVE)
        settingsRepository.setImmersiveEnabled(enabled)
        updateUiState { it.copy(isImmersiveEnabled = enabled) }
    }

    fun dismissWelcome() {
        userModified.add(FIELD_WELCOME)
        settingsRepository.setFirstLaunch(false)
        updateUiState { it.copy(shouldShowWelcome = false) }
    }

    fun toggleCodecInfo() {
        userModified.add(FIELD_CODEC_INFO)
        val newValue = !uiStateProvider().showCodecInfo
        settingsRepository.setShowCodecInfoEnabled(newValue)
        updateUiState { it.copy(showCodecInfo = newValue) }
    }

    fun toggleAlbumCoverGlow() {
        userModified.add(FIELD_COVER_GLOW)
        val newValue = !uiStateProvider().isAlbumCoverGlowEnabled
        settingsRepository.setAlbumCoverGlowEnabled(newValue)
        updateUiState { it.copy(isAlbumCoverGlowEnabled = newValue) }
    }

    fun toggleLiveBackground() {
        userModified.add(FIELD_LIVE_BG)
        val newValue = !uiStateProvider().isLiveBackgroundEnabled
        settingsRepository.setLiveBackgroundEnabled(newValue)
        updateUiState { it.copy(isLiveBackgroundEnabled = newValue) }
    }

    fun updateColors(vibrant: Int, darkMuted: Int, gradient: Int) {
        hasExtractedColors = true
        updateUiState {
            it.copy(
                vibrantColor = vibrant,
                darkMutedColor = darkMuted,
                gradientColor = gradient,
            )
        }
        coroutineScope.launch {
            settingsRepository.savePlayerColors(vibrant, darkMuted, gradient)
        }
    }

    fun resetColors() {
        updateUiState {
            it.copy(
                vibrantColor = Color.WHITE,
                darkMutedColor = Color.parseColor("#282828"),
                gradientColor = Color.parseColor("#121212"),
            )
        }
    }

    private companion object {
        const val FIELD_BLUR = "blur"
        const val FIELD_AUTO_DOWNLOAD = "auto_download"
        const val FIELD_IMMERSIVE = "immersive"
        const val FIELD_CODEC_INFO = "codec_info"
        const val FIELD_COVER_GLOW = "cover_glow"
        const val FIELD_LIVE_BG = "live_bg"
        const val FIELD_WELCOME = "welcome"
    }
}
