/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.crossmix

import androidx.datastore.preferences.core.Preferences
import re.muwmix.yuma.audiodsp.CrossfadeConfig
import re.muwmix.yuma.audiodsp.CrossfadeConstants
import re.muwmix.yuma.constants.AudioOffload
import re.muwmix.yuma.constants.AutomixEnabledKey
import re.muwmix.yuma.constants.AutomixTransitionDurationKey
import re.muwmix.yuma.constants.CrossfadeDurationKey
import re.muwmix.yuma.constants.CrossfadeEnabledKey
import re.muwmix.yuma.constants.CrossfadeGaplessKey
import re.muwmix.yuma.constants.CrossmixAlwaysMixKey
import re.muwmix.yuma.constants.CrossmixLength
import re.muwmix.yuma.constants.CrossmixLengthKey
import re.muwmix.yuma.constants.CrossmixStuntsKey
import re.muwmix.yuma.constants.CrossmixStyleAuto
import re.muwmix.yuma.constants.CrossmixStyleKey
import re.muwmix.yuma.constants.CrossmixTempoKey
import re.muwmix.yuma.constants.CrossmixTempoMatch
import re.muwmix.yuma.constants.SkipSilenceKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey
import kotlin.math.roundToLong

/** Tudo o que decide como uma música passa para a outra, lido de uma vez das preferências. */
internal data class TransitionSettings(
    val mode: TransitionMode,
    val crossfade: CrossfadeConfig,
    val crossmix: CrossmixSettings,
)

/**
 * O modo de transição em vigor. [TransitionModeKey] manda; só quando ela nunca foi gravada (ou tem um valor
 * desconhecido) valem as chaves antigas, na mesma ordem que as telas usam: automix, depois crossfade.
 */
internal fun Preferences.effectiveTransitionMode(): TransitionMode =
    this[TransitionModeKey]?.toEnumOrNull<TransitionMode>()
        ?: when {
            this[AutomixEnabledKey] == true -> TransitionMode.AUTOMIX
            this[CrossfadeEnabledKey] == true -> TransitionMode.CROSSFADE
            else -> TransitionMode.OFF
        }

internal fun Preferences.transitionSettings(): TransitionSettings {
    val mode = effectiveTransitionMode()
    val style = this[CrossmixStyleKey]
    return TransitionSettings(
        mode = mode,
        crossfade = CrossfadeConfig(
            durationMs = ((this[CrossfadeDurationKey] ?: 5f) * 1000f).roundToLong()
                .coerceIn(0L, CrossfadeConstants.CLAMP_MAX_MS),
            automixEnabled = mode == TransitionMode.AUTOMIX,
            preset = this[AutomixTransitionDurationKey] ?: "auto",
            gapless = this[CrossfadeGaplessKey] ?: true,
            enabled = mode == TransitionMode.CROSSFADE || mode == TransitionMode.AUTOMIX,
        ),
        crossmix = CrossmixSettings(
            length = this[CrossmixLengthKey]?.toEnumOrNull<CrossmixLength>() ?: CrossmixLength.MEDIUM,
            tempoMatch = this[CrossmixTempoKey]?.toEnumOrNull<CrossmixTempoMatch>() ?: CrossmixTempoMatch.FULL,
            style = style?.takeIf { it != CrossmixStyleAuto }?.toEnumOrNull<CrossmixStyle>(),
            stunts = this[CrossmixStuntsKey] ?: true,
            alwaysMix = this[CrossmixAlwaysMixKey] ?: true,
        ),
    )
}

/** Com offload o áudio não passa pelos processadores: qualquer transição (Crossmix incluso) ou pular silêncio o desliga. */
internal fun Preferences.effectiveAudioOffload(): Boolean =
    (this[AudioOffload] ?: false) &&
        effectiveTransitionMode() == TransitionMode.OFF &&
        !(this[SkipSilenceKey] ?: false)

private inline fun <reified T : Enum<T>> String.toEnumOrNull(): T? = enumValues<T>().firstOrNull { it.name == this }
