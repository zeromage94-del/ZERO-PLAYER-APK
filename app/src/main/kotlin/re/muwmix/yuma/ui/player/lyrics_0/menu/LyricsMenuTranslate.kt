package re.muwmix.yuma.ui.player.lyrics_0.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.YumaDropdownMenu
import re.muwmix.yuma.ui.component.YumaDropdownMenuItem
import re.muwmix.yuma.constants.AiApiValidationStatus
import re.muwmix.yuma.constants.AiApiValidationStatusKey
import re.muwmix.yuma.constants.GeminiApiKeyEncryptedKey
import re.muwmix.yuma.constants.OpenRouterApiKeyEncryptedKey
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

@Composable
internal fun LyricsMenuTranslate(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    onBack: () -> Unit
) {
    val font = LocalArchiveTuneFontFamily.current
    val context = LocalContext.current
    val languages = remember(context) { re.muwmix.yuma.utils.TranslatorLanguages.load(context) }

    val (encryptedOpenRouterKey) = rememberPreference(OpenRouterApiKeyEncryptedKey, "")
    val (encryptedGeminiKey) = rememberPreference(GeminiApiKeyEncryptedKey, "")
    val (aiValidationStatus) = rememberEnumPreference(AiApiValidationStatusKey, AiApiValidationStatus.UNKNOWN)

    val hasAiKey = encryptedGeminiKey.isNotBlank() || encryptedOpenRouterKey.isNotBlank()
    val isAiTranslationEnabled = hasAiKey &&
            aiValidationStatus != re.muwmix.yuma.constants.AiApiValidationStatus.FAILED

    var userToggledAi by remember { mutableStateOf(false) }
    var useAi by remember { mutableStateOf(isAiTranslationEnabled) }
    var langExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(isAiTranslationEnabled) {
        if (!userToggledAi) {
            useAi = isAiTranslationEnabled
        } else if (!isAiTranslationEnabled) {
            useAi = false
        }
    }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    LaunchedEffect(languages, state.lyricsTranslateLanguage, configuration) {
        if (languages.isEmpty()) return@LaunchedEffect
        val locale = configuration.locales.takeUnless { it.isEmpty }?.get(0)
            ?: java.util.Locale.getDefault()
        val resolvedCode = re.muwmix.yuma.utils.TranslatorLanguages.resolveValidLanguageCode(
            currentCode = state.lyricsTranslateLanguage,
            locale = locale,
            languages = languages,
        )
        if (resolvedCode.isNotBlank() && resolvedCode != state.lyricsTranslateLanguage) {
            onAction(PlayerAction.UpdateTranslateLanguage(resolvedCode))
        }
    }

    val selectedLang = languages.find { it.code == state.lyricsTranslateLanguage }
    val canTranslate = languages.isNotEmpty() && selectedLang != null && state.lyricsTranslateLanguage.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = stringResource(R.string.translate_lyrics),
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = font,
            modifier = Modifier.padding(start = 4.dp, bottom = 16.dp)
        )

        if (state.isAiTranslating || state.isStandardTranslating) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Color(state.vibrantColor))
            }
        } else {
            if (state.aiTranslationError != null) {
                Text(
                    text = stringResource(R.string.error_with_message, state.aiTranslationError),
                    color = Color(0xFFFF5252),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            if (isAiTranslationEnabled) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.use_ai_translation),
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = useAi,
                        onCheckedChange = {
                            userToggledAi = true
                            useAi = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(state.vibrantColor),
                            checkedTrackColor = Color(state.vibrantColor).copy(alpha = 0.5f)
                        )
                    )
                }
            }

            Text(
                text = stringResource(R.string.target_language_label),
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = selectedLang?.name ?: stringResource(R.string.select_language),
                    onValueChange = {},
                    readOnly = true,
                    trailingIcon = {
                        IconButton(onClick = { langExpanded = true }) {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = stringResource(R.string.content_desc_select_language),
                                tint = Color.White
                            )
                        }
                    },
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontFamily = font),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { langExpanded = true },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(state.vibrantColor),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                    )
                )

                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable { langExpanded = true }
                )

                YumaDropdownMenu(
                    expanded = langExpanded,
                    onDismissRequest = { langExpanded = false },
                    modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .heightIn(max = 280.dp)
                ) {
                    languages.forEach { lang ->
                        YumaDropdownMenuItem(
                            text = lang.name,
                            selected = state.lyricsTranslateLanguage == lang.code,
                            onClick = {
                                onAction(PlayerAction.UpdateTranslateLanguage(lang.code))
                                langExpanded = false
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.action_cancel), color = Color.White, fontFamily = font)
                }
                TextButton(
                    enabled = canTranslate,
                    onClick = {
                        val langCode = selectedLang?.code.orEmpty()
                        if (langCode.isNotBlank()) {
                            onAction(PlayerAction.TranslateLyrics(langCode, useAi && isAiTranslationEnabled))
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_translate),
                        color = if (canTranslate) Color(state.vibrantColor) else Color.White.copy(alpha = 0.35f),
                        fontWeight = FontWeight.Bold,
                        fontFamily = font
                    )
                }
            }
        }
    }
}
