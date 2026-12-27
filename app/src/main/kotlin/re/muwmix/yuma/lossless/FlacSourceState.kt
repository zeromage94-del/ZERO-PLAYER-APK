/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lossless

/** Conta do Qobuz que o app usa para o FLAC. O token colado tem prioridade sobre o login por e-mail. */
enum class QobuzAccount { None, Email, Token }

/** App ID, App Secret e token de uma origem; só interessa se os três existem, nunca o conteúdo. */
internal fun qobuzAccountOf(
    pasted: List<String?>,
    emailLogin: List<String?>,
): QobuzAccount =
    when {
        pasted.isNotEmpty() && pasted.none { it.isNullOrBlank() } -> QobuzAccount.Token
        emailLogin.isNotEmpty() && emailLogin.none { it.isNullOrBlank() } -> QobuzAccount.Email
        else -> QobuzAccount.None
    }

/** Situação da fonte comunitária de FLAC (Monochrome ou servidor próprio). */
sealed interface CommunitySourceState {
    data object Off : CommunitySourceState

    /** Falta a verificação rápida que libera a sessão do Monochrome. */
    data object NeedsCheck : CommunitySourceState

    /** Modo "servidor próprio" sem endereço preenchido. */
    data object NeedsServer : CommunitySourceState

    /** [minutesLeft] nulo: sessão sem prazo informado. */
    data class Active(val minutesLeft: Long?) : CommunitySourceState {
        val isExpiring: Boolean get() = minutesLeft != null && minutesLeft < EXPIRING_MINUTES
    }

    data object OwnServer : CommunitySourceState

    data class Unreachable(val atMillis: Long) : CommunitySourceState

    companion object {
        const val EXPIRING_MINUTES = 30L
    }
}

/** Depois disso a falha do último teste já não diz nada sobre agora. */
private const val UNREACHABLE_VALID_MILLIS = 6 * 60 * 60 * 1000L

internal fun communitySourceState(
    isEnabled: Boolean,
    usesMonochrome: Boolean,
    hasOwnServer: Boolean,
    hasSession: Boolean,
    sessionExpiresSec: Long,
    unreachableAtMillis: Long,
    nowMillis: Long,
): CommunitySourceState {
    if (!isEnabled) return CommunitySourceState.Off
    if (unreachableAtMillis > 0L && nowMillis - unreachableAtMillis in 0..UNREACHABLE_VALID_MILLIS) {
        return CommunitySourceState.Unreachable(unreachableAtMillis)
    }
    if (usesMonochrome && hasSession) {
        if (sessionExpiresSec == 0L) return CommunitySourceState.Active(minutesLeft = null)
        val secondsLeft = sessionExpiresSec - nowMillis / 1000L
        // No último minuto a sessão já não dura uma música.
        if (secondsLeft > 60L) return CommunitySourceState.Active(minutesLeft = secondsLeft / 60L)
    }
    return when {
        hasOwnServer -> CommunitySourceState.OwnServer
        usesMonochrome -> CommunitySourceState.NeedsCheck
        else -> CommunitySourceState.NeedsServer
    }
}
