/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.theme.ZeroRadius

private val FieldHeight = 56.dp

/** O campo de busca parado: mostra o texto da busca ou o convite, e abre a digitação. */
@Composable
internal fun SearchFieldButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null,
    onBack: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    SearchFieldFrame(modifier) {
        if (onBack != null) SearchFieldIcon(R.drawable.arrow_back, stringResource(R.string.back_button_desc), onBack)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .focusProperties { leftFocusRequester?.let { left = it } }
                    .clickable(onClickLabel = stringResource(R.string.content_desc_search), role = Role.Button, onClick = onClick)
                    .padding(start = if (onBack != null) 0.dp else 16.dp, end = 12.dp),
        ) {
            if (onBack == null) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = null,
                    tint = colors.onSurface,
                    modifier = Modifier.padding(end = 12.dp).size(24.dp),
                )
            }
            Text(
                text = text.ifEmpty { stringResource(R.string.search_hint) },
                style = MaterialTheme.typography.bodyLarge,
                color = if (text.isEmpty()) colors.onSurfaceVariant else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onClear != null) SearchFieldIcon(R.drawable.close, stringResource(R.string.content_desc_clear_search), onClear)
    }
}

/** O campo aberto, com o teclado. Vazio oferece a busca por voz; com texto, limpar. */
@Composable
internal fun SearchFieldInput(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onSearch: (String) -> Unit,
    onBack: () -> Unit,
    onVoiceSearch: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)
    val label = stringResource(R.string.content_desc_search)
    // O campo só existe depois desta composição: pedir o foco antes disso não abre o teclado.
    LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
    SearchFieldFrame(modifier) {
        SearchFieldIcon(R.drawable.arrow_back, stringResource(R.string.back_button_desc), onBack)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(value.text) }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxHeight()) {
                    if (value.text.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_hint),
                            style = textStyle,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
            },
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRequester(focusRequester)
                    .semantics { contentDescription = label },
        )
        if (value.text.isEmpty()) {
            SearchFieldIcon(R.drawable.mic, stringResource(R.string.voice_search), onVoiceSearch)
        } else {
            SearchFieldIcon(R.drawable.close, stringResource(R.string.content_desc_clear_search)) {
                onValueChange(TextFieldValue())
                focusRequester.requestFocus()
            }
        }
    }
}

@Composable
private fun SearchFieldFrame(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        content = content,
        modifier =
            modifier
                .fillMaxWidth()
                .height(FieldHeight)
                .clip(RoundedCornerShape(ZeroRadius.Medium))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

@Composable
private fun SearchFieldIcon(@DrawableRes iconRes: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(iconRes), contentDescription = label, tint = MaterialTheme.colorScheme.onSurface)
    }
}
