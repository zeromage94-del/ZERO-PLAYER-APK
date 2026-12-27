/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings.services

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import re.muwmix.yuma.R
import re.muwmix.yuma.lossless.CommunitySourceState
import re.muwmix.yuma.lossless.QobuzAccount
import re.muwmix.yuma.ui.component.ServiceTone
import re.muwmix.yuma.ui.component.ZeroServiceCard
import re.muwmix.yuma.ui.screens.audiolab.quality.communityStatusText
import re.muwmix.yuma.ui.screens.audiolab.quality.qobuzStatusText
import re.muwmix.yuma.ui.screens.audiolab.quality.rememberCommunityLosslessActions
import re.muwmix.yuma.utils.rememberCommunitySourceState

@Composable
internal fun QobuzServiceCard(
    isEnabled: Boolean,
    account: QobuzAccount,
    check: QobuzCheck,
    onTest: () -> Unit,
    onOpen: () -> Unit,
) {
    val canTest = isEnabled && account != QobuzAccount.None
    // O resultado de um teste antigo não vale para uma conta desligada ou removida.
    val shownCheck = if (canTest) check else QobuzCheck.Idle
    ZeroServiceCard(
        name = stringResource(R.string.provider_qobuz),
        purpose = stringResource(R.string.service_qobuz_purpose),
        status = when (shownCheck) {
            QobuzCheck.Checking -> stringResource(R.string.service_checking)
            QobuzCheck.Rejected -> stringResource(
                if (account == QobuzAccount.Email) R.string.service_qobuz_login_rejected else R.string.service_qobuz_rejected,
            )
            is QobuzCheck.Failed -> stringResource(R.string.service_check_failed, shownCheck.reason)
            else -> qobuzStatusText(isEnabled, account)
        },
        tone = when {
            shownCheck == QobuzCheck.Checking -> ServiceTone.Busy
            shownCheck == QobuzCheck.Rejected || shownCheck is QobuzCheck.Failed -> ServiceTone.Failed
            canTest -> ServiceTone.Ready
            else -> ServiceTone.Off
        },
        detail = (shownCheck as? QobuzCheck.Valid)?.let { qobuzPlanText(it) },
        actionLabel = stringResource(if (canTest) R.string.service_action_test else R.string.service_action_set_up),
        onAction = if (canTest) onTest else onOpen,
        onClick = onOpen,
    )
}

@Composable
internal fun MonochromeServiceCard(onOpen: () -> Unit) {
    val state = rememberCommunitySourceState()
    val actions = rememberCommunityLosslessActions()
    val isBusy = actions.isActivating || actions.isTesting
    ZeroServiceCard(
        name = stringResource(R.string.provider_monochrome),
        purpose = stringResource(R.string.service_monochrome_purpose),
        status = when {
            actions.isActivating -> stringResource(R.string.monochrome_session_exchanging)
            actions.isTesting -> stringResource(R.string.community_health_check_running)
            else -> communityStatusText(state)
        },
        tone = when {
            isBusy -> ServiceTone.Busy
            state is CommunitySourceState.Unreachable -> ServiceTone.Failed
            state == CommunitySourceState.Off -> ServiceTone.Off
            state is CommunitySourceState.Active && !state.isExpiring -> ServiceTone.Ready
            state == CommunitySourceState.OwnServer -> ServiceTone.Ready
            else -> ServiceTone.Attention
        },
        actionLabel = stringResource(
            when (state) {
                CommunitySourceState.Off -> R.string.service_action_turn_on
                CommunitySourceState.NeedsCheck -> R.string.service_action_activate
                CommunitySourceState.NeedsServer -> R.string.service_action_set_up
                CommunitySourceState.OwnServer -> R.string.service_action_test
                is CommunitySourceState.Active -> R.string.service_action_renew
                is CommunitySourceState.Unreachable -> R.string.service_action_test
            },
        ),
        onAction = when (state) {
            CommunitySourceState.Off -> actions::turnOn
            CommunitySourceState.NeedsServer -> onOpen
            CommunitySourceState.NeedsCheck, is CommunitySourceState.Active -> actions::activateSession
            CommunitySourceState.OwnServer, is CommunitySourceState.Unreachable -> actions::testServers
        },
        onClick = onOpen,
    )
}

@Composable
private fun qobuzPlanText(check: QobuzCheck.Valid): String {
    val info = check.info
    val quality = stringResource(
        when {
            info.hiRes -> R.string.service_qobuz_quality_hires
            info.lossless -> R.string.service_qobuz_quality_lossless
            else -> R.string.service_qobuz_quality_lossy
        },
    )
    val signing = when (check.signingOk) {
        true -> stringResource(R.string.service_qobuz_signing_ok)
        false -> stringResource(R.string.service_qobuz_signing_bad)
        null -> null
    }
    return listOfNotNull(
        info.name.takeIf { it.isNotBlank() },
        info.plan?.takeIf { it.isNotBlank() },
        info.country?.takeIf { it.isNotBlank() },
        quality,
        signing,
    ).joinToString(" · ")
}
