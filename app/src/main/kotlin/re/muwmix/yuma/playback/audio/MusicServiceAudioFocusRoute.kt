/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */
package re.muwmix.yuma.playback.audio

import re.muwmix.yuma.utils.get
import re.muwmix.yuma.car.CarAudioProfiles
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.car.isAndroidAutoConnected
import re.muwmix.yuma.car.isCarDevice
import re.muwmix.yuma.constants.CarAutoplayKey
import re.muwmix.yuma.constants.CarBluetoothAddressesKey
import re.muwmix.yuma.constants.CarEqAutoEnabledKey
import re.muwmix.yuma.constants.CarEqCustomCurvesJsonKey
import re.muwmix.yuma.constants.CarEqDefaultProfileKey
import re.muwmix.yuma.constants.CarEqDeviceMapJsonKey
import re.muwmix.yuma.constants.CarOpenScreenKey
import re.muwmix.yuma.constants.PureSoundKey
import re.muwmix.yuma.constants.DefaultPureSound
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.PlaybackConstants
import re.muwmix.yuma.playback.crossfade.cancelCrossfade

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import re.muwmix.yuma.utils.reportException
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

internal fun MusicService.setupAudioFocusRequest() {
    audioFocusRequest = AudioManager.AUDIOFOCUS_GAIN.let { _ ->
        AudioManager.AUDIOFOCUS_GAIN
        android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(if (isAlarmAudio) android.media.AudioAttributes.USAGE_ALARM else android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            ).setOnAudioFocusChangeListener { focusChange -> handleAudioFocusChange(focusChange) }
            .setAcceptsDelayedFocusGain(true).build()
    }
}

internal fun MusicService.shouldKeepPlaybackAudible(): Boolean {
    if (!isPlayerInitialized()) return false
    if (player.currentMediaItem == null || !player.playWhenReady) return false
    return player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
}

internal fun MusicService.restoreAudioFocusVolume() {
    audioFocusVolumeFactor.value = 1f
    hasAudioFocus = true
    lastAudioFocusState = AudioManager.AUDIOFOCUS_GAIN
}

internal fun MusicService.pauseForAudioFocusLoss(resumeWhenFocusReturns: Boolean) {
    audioFocusVolumeFactor.value = 1f
    wasPlayingBeforeAudioFocusLoss = resumeWhenFocusReturns && player.playWhenReady
    if (player.playWhenReady) player.pause()
}

internal fun MusicService.ensureAudioFocusForActivePlayback(): Boolean {
    if (!player.playWhenReady) return true
    if (requestAudioFocus()) return true
    pauseForAudioFocusLoss(resumeWhenFocusReturns = true)
    return false
}

internal fun MusicService.handleAudioFocusChange(focusChange: Int) {
    when (focusChange) {
        AudioManager.AUDIOFOCUS_GAIN -> {
            hasAudioFocus = true
            audioFocusVolumeFactor.value = 1f
            if (wasPlayingBeforeAudioFocusLoss) { player.play(); wasPlayingBeforeAudioFocusLoss = false }
            lastAudioFocusState = focusChange
        }
        AudioManager.AUDIOFOCUS_LOSS -> {
            hasAudioFocus = false
            pauseForAudioFocusLoss(resumeWhenFocusReturns = false)
            abandonAudioFocus()
            lastAudioFocusState = focusChange
        }
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
            hasAudioFocus = false
            pauseForAudioFocusLoss(resumeWhenFocusReturns = true)
            lastAudioFocusState = focusChange
        }
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
            hasAudioFocus = false
            pauseForAudioFocusLoss(resumeWhenFocusReturns = true)
            lastAudioFocusState = focusChange
        }
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT -> {
            hasAudioFocus = true
            audioFocusVolumeFactor.value = 1f
            if (wasPlayingBeforeAudioFocusLoss) { player.play(); wasPlayingBeforeAudioFocusLoss = false }
            lastAudioFocusState = focusChange
        }
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK -> {
            hasAudioFocus = true
            audioFocusVolumeFactor.value = 1f
            lastAudioFocusState = focusChange
        }
    }
}

internal fun MusicService.requestAudioFocus(): Boolean {
    if (hasAudioFocus) {
        if (audioFocusVolumeFactor.value != 1f || lastAudioFocusState == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) restoreAudioFocusVolume()
        return true
    }
    audioFocusRequest?.let { request ->
        val result = audioManager.requestAudioFocus(request)
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (hasAudioFocus) restoreAudioFocusVolume()
        return hasAudioFocus
    }
    return false
}

internal fun MusicService.abandonAudioFocus() {
    if (hasAudioFocus) {
        audioFocusRequest?.let { request ->
            audioManager.abandonAudioFocusRequest(request)
            hasAudioFocus = false
        }
    }
}

internal fun MusicService.isDeviceMutedNow(): Boolean {
    // O despertador segue o volume de alarme, não o de mídia.
    if (isAlarmAudio) return false
    val streamVolume = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrElse { error ->
        reportException(error); return player.isDeviceMuted || player.deviceVolume <= 0
    }
    val isStreamMuted = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
        runCatching { audioManager.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrElse { error -> reportException(error); false }
    return isStreamMuted || streamVolume <= 0
}

internal fun MusicService.registerMuteRecoveryObserver() {
    if (muteRecoveryObserver != null) return
    val observer = object : ContentObserver(Handler(mainLooper)) {
        override fun onChange(selfChange: Boolean) {
            if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) handleDeviceMuteStateChanged()
        }
    }
    contentResolver.registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, observer)
    muteRecoveryObserver = observer
}

internal fun MusicService.unregisterMuteRecoveryObserver() {
    muteRecoveryObserver?.let { contentResolver.unregisterContentObserver(it) }
    muteRecoveryObserver = null
}

internal fun MusicService.handleDeviceMuteStateChanged(playbackRequestedWhileMuted: Boolean = false) {
    if (!pauseOnDeviceMuteEnabled) {
        wasAutoPausedByDeviceMute = false
        unregisterMuteRecoveryObserver()
        return
    }
    if (isDeviceMutedNow()) {
        if (playbackRequestedWhileMuted && restoreDeviceMusicVolumeForPlayback()) {
            wasAutoPausedByDeviceMute = false
            unregisterMuteRecoveryObserver()
            return
        }
        val canPauseNow = player.currentMediaItem != null && player.playWhenReady && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
        if (canPauseNow) {
            player.pause()
            wasAutoPausedByDeviceMute = true
            registerMuteRecoveryObserver()
            if (playbackRequestedWhileMuted) showDeviceMutePlaybackNotice()
        }
        return
    }
    unregisterMuteRecoveryObserver()
    if (!wasAutoPausedByDeviceMute) return
    wasAutoPausedByDeviceMute = false
    val canResumeNow = player.currentMediaItem != null && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
    if (canResumeNow) player.play()
}

internal fun MusicService.restoreDeviceMusicVolumeForPlayback(): Boolean {
    val recoveryPercent = deviceMutePlaybackRecoveryVolumePercent.coerceIn(0, 100)
    if (recoveryPercent <= 0) return false
    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    if (maxVolume <= 0) return false
    val targetVolume = kotlin.math.ceil(maxVolume * (recoveryPercent / 100.0)).toInt().coerceIn(1, maxVolume)
    return runCatching {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, 0)
        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
    }.getOrElse { reportException(it); false }
}

internal fun MusicService.showDeviceMutePlaybackNotice() {
    val now = android.os.SystemClock.elapsedRealtime()
    if (now - lastDeviceMutePlaybackNoticeAtElapsedMs < AudioPolicyConstants.DEVICE_MUTE_PLAYBACK_NOTICE_INTERVAL_MS) return
    lastDeviceMutePlaybackNoticeAtElapsedMs = now
    scope.launch(re.muwmix.yuma.extensions.SilentHandler) {
        android.widget.Toast.makeText(this@showDeviceMutePlaybackNotice, re.muwmix.yuma.R.string.device_volume_zero_playback_paused, android.widget.Toast.LENGTH_SHORT).show()
    }
}

internal fun MusicService.ensureAudiblePlaybackVolume(reason: String) {
    if (!isPlayerInitialized()) return
    if (isCrossfading || crossfadeHandoffInProgress) return
    if (!shouldKeepPlaybackAudible()) return
    if (playerVolume.value <= 0f) return
    val expectedVolume = currentEffectivePlayerVolume()
    if (expectedVolume <= AudioPolicyConstants.MIN_AUDIBLE_EFFECTIVE_VOLUME) return
    if (player.volume > AudioPolicyConstants.STUCK_MUTED_VOLUME_EPSILON) return
    Timber.tag(PlaybackConstants.TAG).w("Restoring muted primary player volume during active playback: reason=%s expected=%s actual=%s", reason, expectedVolume, player.volume)
    applyEffectiveVolumeImmediately(expectedVolume)
}

internal fun MusicService.updateAudiblePlaybackRecovery() {
    if (!isPlayerInitialized() || !shouldKeepPlaybackAudible()) {
        audiblePlaybackRecoveryJob?.cancel()
        audiblePlaybackRecoveryJob = null
        return
    }
    if (audiblePlaybackRecoveryJob?.isActive == true) return
    audiblePlaybackRecoveryJob = scope.launch {
        while (isActive && shouldKeepPlaybackAudible()) {
            ensureAudiblePlaybackVolume("watchdog")
            delay(AudioPolicyConstants.AUDIBLE_PLAYBACK_VOLUME_CHECK_MS.milliseconds)
        }
        audiblePlaybackRecoveryJob = null
    }
}

/**
 * Um fone conectou ou desconectou. O Android já levou o som para a saída nova; aqui nada toca no
 * AudioTrack. Só os efeitos do Android, quando ligados, precisam ser recriados na saída nova.
 */
internal fun MusicService.onAudioOutputDeviceChanged() {
    if (!isPlayerInitialized()) return
    val outputSignature = currentAudioOutputDeviceSignature()
    if (outputSignature == lastAudioOutputDeviceSignature) return
    lastAudioOutputDeviceSignature = outputSignature
    cancelCrossfade(resetVolume = true, resetPauseAtEnd = true)
    audioRouteRecoveryJob?.cancel()
    audioRouteRecoveryJob = scope.launch {
        // O Bluetooth anuncia A2DP e BLE em sequência: uma recriação só para a rajada inteira.
        delay(AudioPolicyConstants.AUDIO_ROUTE_CHANGE_DEBOUNCE_MS.milliseconds)
        rebindAudioEffectsAfterRouteChange()
        syncCarAudioProfileForActiveOutput()
    }
}

/**
 * Reconhece automaticamente o carro conectado (Bluetooth / Android Auto) e aplica a assinatura
 * acústica configurada (ex.: Nissan Sentra Bose), restaurando o EQ anterior ao desconectar.
 */
internal fun MusicService.syncCarAudioProfileForActiveOutput() {
    val autoEnabled = dataStore.get(CarEqAutoEnabledKey, true)
    val defaultProfileId = dataStore.get(CarEqDefaultProfileKey, CarAudioProfiles.AUTO_DETECT_ID)
    val deviceOverrides = CarAudioProfiles.decodeDeviceMap(dataStore.get(CarEqDeviceMapJsonKey, ""))
    val customCurves = CarAudioProfiles.decodeCustomCurves(dataStore.get(CarEqCustomCurvesJsonKey, ""))
    val chosenAddresses = dataStore.get(CarBluetoothAddressesKey, emptySet())
    val active = audioOutputs.activeDevice()
    val activeKind = active?.let { AudioOutputs.kindOf(it.type) }
    val androidAuto = isAndroidAutoConnected()

    val wasConnectedCar = audioLabStore.connectedCarName.value != null
    if (activeKind != AudioOutputs.Kind.BLUETOOTH && !androidAuto) {
        if (wasConnectedCar) CarMode.onCarDisconnected()
        val nonBtKey =
            when (activeKind) {
                AudioOutputs.Kind.WIRED, AudioOutputs.Kind.USB -> CarAudioProfiles.WIRED_HEADSET_KEY
                else -> CarAudioProfiles.PHONE_SPEAKER_KEY
            }
        val nonBtLabel =
            when (activeKind) {
                AudioOutputs.Kind.WIRED, AudioOutputs.Kind.USB -> "Fone cabeado"
                else -> "Alto-falante"
            }
        val nonBtProfile =
            CarAudioProfiles.resolveForDevice(
                deviceName = nonBtLabel,
                deviceAddress = nonBtKey,
                isKnownCar = false,
                autoEnabled = autoEnabled,
                defaultProfileId = CarAudioProfiles.OFF_ID,
                deviceOverrides = deviceOverrides,
                customCurves = customCurves,
            )
        audioLabStore.applyCarProfile(nonBtProfile, null)
        return
    }

    val deviceName = active?.productName?.toString()?.trim()?.takeIf(String::isNotEmpty)
    val canReadBt =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    val matchedBonded =
        if (canReadBt && deviceName != null) {
            runCatching {
                getSystemService(BluetoothManager::class.java)
                    ?.adapter
                    ?.bondedDevices
                    .orEmpty()
                    .firstOrNull { it.name?.trim().equals(deviceName, ignoreCase = true) }
            }.getOrNull()
        } else {
            null
        }
    val address = matchedBonded?.address
    val deviceClass = runCatching { matchedBonded?.bluetoothClass?.deviceClass }.getOrNull()
    val isKnownCar =
        androidAuto ||
            isCarDevice(address, deviceClass, chosenAddresses, deviceName)

    val profile =
        CarAudioProfiles.resolveForDevice(
            deviceName = deviceName,
            deviceAddress = address,
            isKnownCar = isKnownCar,
            autoEnabled = autoEnabled,
            defaultProfileId = defaultProfileId,
            deviceOverrides = deviceOverrides,
            customCurves = customCurves,
        )
    Timber.tag("CarEq").i(
        "syncCarAudioProfile device=%s addr=%s knownCar=%s profile=%s",
        deviceName ?: "(none)",
        address ?: "(none)",
        isKnownCar,
        profile?.id ?: "none",
    )
    audioLabStore.applyCarProfile(profile, if (isKnownCar) (deviceName ?: "Android Auto") else deviceName)

    // Autoplay + abertura automática do Modo Carro quando a saída Bluetooth do carro conecta com o serviço ativo.
    if (isKnownCar && !wasConnectedCar && dataStore.get(CarAutoplayKey, false)) {
        if (dataStore.get(CarOpenScreenKey, true)) {
            CarMode.onCarConnected()
        }
        if (isPlayerInitialized() && player.mediaItemCount > 0 && !player.playWhenReady) {
            scope.launch {
                delay(1_200.milliseconds)
                if (isPlayerInitialized() && player.mediaItemCount > 0 && !player.playWhenReady) {
                    if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.play()
                }
            }
        }
    }
}

internal fun MusicService.rebindAudioEffectsAfterRouteChange() {
    if (!isPlayerInitialized()) return
    val needed = shouldRebindEffectsAfterRouteChange(
        sessionOpened = isAudioEffectSessionOpened,
        pureSound = dataStore.get(PureSoundKey, DefaultPureSound),
        internalEqualizerActive = isEqualizerServiceActive,
        settings = desiredEqSettings.value,
    )
    if (!needed) return
    // A sessão de áudio é a mesma: basta recriar os efeitos, sem fechá-la nem esperar com o som sem efeito.
    releaseAudioEffectInstances()
    ensureAudioEffects(localPlayer.audioSessionId)
}

/** Só saídas de música entram: o canal de chamada (SCO) do fone não muda por onde a música sai. */
internal fun MusicService.currentAudioOutputDeviceSignature(): String = runCatching {
    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).asSequence().filter { it.isSink && AudioOutputs.kindOf(it.type) != null }.sortedWith(
        compareBy<android.media.AudioDeviceInfo>({ it.type }, { it.id }, { it.productName?.toString().orEmpty() })
    ).joinToString(separator = "|") { device -> "${device.type}:${device.id}:${device.productName?.toString().orEmpty()}" }
}.getOrDefault("")

/** Enquanto o despertador toca, todo o som do player é do tipo alarme, inclusive o do deck que entra no crossfade. */
internal fun MusicService.setAlarmAudio(enabled: Boolean) {
    if (isAlarmAudio == enabled) return
    abandonAudioFocus()
    isAlarmAudio = enabled
    setupAudioFocusRequest()
    if (!isPlayerInitialized()) return
    localPlayer.setAudioAttributes(playbackAudioAttributes(), false)
    if (player.playWhenReady) requestAudioFocus()
}

internal fun MusicService.playbackAudioAttributes(): androidx.media3.common.AudioAttributes = androidx.media3.common.AudioAttributes.Builder()
    .setUsage(if (isAlarmAudio) androidx.media3.common.C.USAGE_ALARM else androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
    .setAllowedCapturePolicy(androidx.media3.common.C.ALLOW_CAPTURE_BY_ALL).build()

internal fun MusicService.isPlayerInitialized(): Boolean = try { player; true } catch (_: UninitializedPropertyAccessException) { false }
