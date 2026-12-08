/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings.account.providers

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.utils.hasYouTubeLoginCookie
import moe.rukamori.archivetune.ui.component.InfoLabel
import moe.rukamori.archivetune.ui.component.TextFieldDialog
import moe.rukamori.archivetune.ui.screens.settings.TokenEditorDialogActions
import moe.rukamori.archivetune.ui.screens.settings.TokenEditorDialogState

internal data class ParsedYouTubeTokenInput(
    val innerTubeCookie: String? = null,
    val visitorData: String? = null,
    val dataSyncId: String? = null,
    val poToken: String? = null,
    val accountName: String? = null,
    val accountEmail: String? = null,
    val accountChannelHandle: String? = null,
)

internal fun parseYouTubeTokenInput(rawData: String): ParsedYouTubeTokenInput {
    val trimmed = rawData.trim()
    if (trimmed.isEmpty()) return ParsedYouTubeTokenInput()
    val hasStructuredHeaders = trimmed.contains("***INNERTUBE COOKIE***")
    if (!hasStructuredHeaders) {
        val cleanedCookie = trimmed
            .removePrefix("Cookie:")
            .removePrefix("cookie:")
            .replace("\r", "")
            .replace("\n", "; ")
            .trim()
        return ParsedYouTubeTokenInput(innerTubeCookie = cleanedCookie)
    }
    var innerTubeCookie: String? = null
    var visitorData: String? = null
    var dataSyncId: String? = null
    var poToken: String? = null
    var accountName: String? = null
    var accountEmail: String? = null
    var accountChannelHandle: String? = null
    trimmed.split("\n").forEach { rawLine ->
        val line = rawLine.trim()
        when {
            line.startsWith("***INNERTUBE COOKIE***") -> innerTubeCookie = line.substringAfter("=").trim()
            line.startsWith("***VISITOR DATA***") -> visitorData = line.substringAfter("=").trim()
            line.startsWith("***DATASYNC ID***") -> dataSyncId = line.substringAfter("=").trim()
            line.startsWith("***PO TOKEN***") -> poToken = line.substringAfter("=").trim()
            line.startsWith("***ACCOUNT NAME***") -> accountName = line.substringAfter("=").trim()
            line.startsWith("***ACCOUNT EMAIL***") -> accountEmail = line.substringAfter("=").trim()
            line.startsWith("***ACCOUNT CHANNEL HANDLE***") -> accountChannelHandle = line.substringAfter("=").trim()
        }
    }
    return ParsedYouTubeTokenInput(
        innerTubeCookie = innerTubeCookie,
        visitorData = visitorData,
        dataSyncId = dataSyncId,
        poToken = poToken,
        accountName = accountName,
        accountEmail = accountEmail,
        accountChannelHandle = accountChannelHandle,
    )
}

@Composable
fun TokenEditorDialog(
    innerTubeCookie: String,
    visitorData: String,
    dataSyncId: String,
    accountNamePref: String,
    accountEmail: String,
    accountChannelHandle: String,
    onInnerTubeCookieChange: (String) -> Unit,
    onPoTokenChange: (String) -> Unit,
    onVisitorDataChange: (String) -> Unit,
    onDataSyncIdChange: (String) -> Unit,
    onAccountNameChange: (String) -> Unit,
    onAccountEmailChange: (String) -> Unit,
    onAccountChannelHandleChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val text =
        if (innerTubeCookie.isBlank()) {
            ""
        } else {
            """
            ***INNERTUBE COOKIE*** =$innerTubeCookie
            ***VISITOR DATA*** =$visitorData
            ***DATASYNC ID*** =$dataSyncId
            ***PO TOKEN*** =${YouTube.poToken.orEmpty()}
            ***ACCOUNT NAME*** =$accountNamePref
            ***ACCOUNT EMAIL*** =$accountEmail
            ***ACCOUNT CHANNEL HANDLE*** =$accountChannelHandle
            """.trimIndent()
        }

    TextFieldDialog(
        initialTextFieldValue = TextFieldValue(text),
        onDone = { data ->
            val parsed = parseYouTubeTokenInput(data)
            parsed.innerTubeCookie?.let(onInnerTubeCookieChange)
            parsed.visitorData?.let(onVisitorDataChange)
            parsed.dataSyncId?.let(onDataSyncIdChange)
            parsed.poToken?.let(onPoTokenChange)
            parsed.accountName?.let(onAccountNameChange)
            parsed.accountEmail?.let(onAccountEmailChange)
            parsed.accountChannelHandle?.let(onAccountChannelHandleChange)
        },
        onDismiss = onDismiss,
        singleLine = false,
        maxLines = 20,
        isInputValid = { raw ->
            val parsed = parseYouTubeTokenInput(raw)
            val cookie = parsed.innerTubeCookie.orEmpty()
            hasYouTubeLoginCookie(cookie) || hasYouTubeLoginCookie(raw)
        },
        isMasked = false,
        extraContent = {
            InfoLabel(text = "Cole o cookie do YouTube Music (contendo SAPISID / __Secure-3PAPISID) diretamente aqui ou no formato completo.")
        },
    )
}

@Composable
fun TokenEditorDialog(
    state: TokenEditorDialogState,
    actions: TokenEditorDialogActions,
) {
    TokenEditorDialog(
        innerTubeCookie = state.innerTubeCookie,
        visitorData = state.visitorData,
        dataSyncId = state.dataSyncId,
        accountNamePref = state.accountNamePref,
        accountEmail = state.accountEmail,
        accountChannelHandle = state.accountChannelHandle,
        onInnerTubeCookieChange = actions.onInnerTubeCookieChange,
        onPoTokenChange = actions.onPoTokenChange,
        onVisitorDataChange = actions.onVisitorDataChange,
        onDataSyncIdChange = actions.onDataSyncIdChange,
        onAccountNameChange = actions.onAccountNameChange,
        onAccountEmailChange = actions.onAccountEmailChange,
        onAccountChannelHandleChange = actions.onAccountChannelHandleChange,
        onDismiss = actions.onDismiss,
    )
}
