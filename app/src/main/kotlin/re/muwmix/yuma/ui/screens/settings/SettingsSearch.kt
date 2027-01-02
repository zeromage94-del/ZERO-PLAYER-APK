/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.zeroShape
import java.text.Normalizer

/** Uma tela dos ajustes e as opções que existem dentro dela. */
internal data class SettingsSearchScreen(
    val route: String,
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
    val optionRes: List<Int>,
)

/** Uma opção como aparece na busca: o nome dela e a tela onde ela está. */
@Immutable
internal data class SettingsSearchEntry(
    val title: String,
    val screen: String,
    val route: String,
    @DrawableRes val iconRes: Int,
)

/** Opção nova nos ajustes entra aqui para ser encontrada na busca. */
internal val SettingsSearchIndex: List<SettingsSearchScreen> =
    listOf(
        SettingsSearchScreen(
            route = SettingsRoutes.ACCOUNT,
            titleRes = R.string.account,
            iconRes = R.drawable.account,
            optionRes =
                listOf(
                    R.string.force_sync_on_switch_account,
                    R.string.home_screen_provider,
                    R.string.spotify_sync_likes,
                    R.string.hide_ytm_liked_songs,
                    R.string.yt_sync,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.SPOTIFY_TRANSFER,
            titleRes = R.string.account,
            iconRes = R.drawable.spotify_icon,
            optionRes =
                listOf(
                    R.string.spotify_transfer_title,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.HIDDEN_PLAYLISTS,
            titleRes = R.string.account,
            iconRes = R.drawable.account,
            optionRes =
                listOf(
                    R.string.hidden_playlists,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.SERVICES,
            titleRes = R.string.services_center_title,
            iconRes = R.drawable.lock,
            optionRes =
                listOf(
                    R.string.import_playlist_title,
                    R.string.import_playlist_by_link,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.AI_INTEGRATION,
            titleRes = R.string.ai_integration,
            iconRes = R.drawable.ai,
            optionRes =
                listOf(
                    R.string.ai_gemini_api_key,
                    R.string.ai_api_key,
                    R.string.ai_test_api,
                    R.string.ai_model,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.APPEARANCE,
            titleRes = R.string.appearance,
            iconRes = R.drawable.ic_palette,
            optionRes =
                listOf(
                    R.string.themes_and_colors,
                    R.string.dark_theme,
                    R.string.enable_dynamic_theme,
                    R.string.random_theme_on_startup,
                    R.string.pure_black,
                    R.string.splash_overlay_enabled,
                    R.string.splash_shape_preference,
                    R.string.font_preference,
                    R.string.custom_font,
                    R.string.quick_picks_display_mode,
                    R.string.default_open_tab,
                    R.string.default_lib_chips,
                    R.string.show_home_category_chips,
                    R.string.show_tags_in_library,
                    R.string.swipe_song_to_add,
                    R.string.marquee_enabled,
                    R.string.screen_orientation,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.GRAPHICS,
            titleRes = R.string.settings_graphics_title,
            iconRes = R.drawable.ic_palette,
            optionRes =
                listOf(
                    R.string.settings_graphics_title,
                    R.string.blur_nav_bar,
                    R.string.home_background,
                    R.string.random_home_background_on_startup,
                    R.string.home_background_parallax,
                    R.string.force_high_refresh_rate,
                    R.string.disable_animations,
                    R.string.live_scenes,
                    R.string.disable_player_cover_animations,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.LYRICS,
            titleRes = R.string.lyrics,
            iconRes = R.drawable.lyrics,
            optionRes =
                listOf(
                    R.string.lyrics_text_size,
                    R.string.lyrics_line_spacing,
                    R.string.lyrics_click_change,
                    R.string.lyrics_auto_scroll,
                    R.string.lyrics_line_blur,
                    R.string.enable_youlyplus_lyrics,
                    R.string.enable_unison_lyrics,
                    R.string.enable_lrclib,
                    R.string.set_first_lyrics_provider,
                    R.string.lyrics_romanize_japanese,
                    R.string.lyrics_romanize_korean,
                    R.string.lyrics_romanize_chinese,
                    R.string.lyrics_romanize_hindi,
                    R.string.lyrics_romanize_other_languages,
                    R.string.preload_queue_lyrics,
                    R.string.queue_lyrics_preload_count,
                    R.string.pre_translate_next_lyrics,
                    R.string.clear_lyrics_cache,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.PLAYER,
            titleRes = R.string.player_and_audio,
            iconRes = R.drawable.play,
            optionRes =
                listOf(
                    R.string.pure_sound,
                    R.string.skip_silence,
                    R.string.audio_normalization,
                    R.string.auto_start_on_bluetooth,
                    R.string.pause_on_device_mute,
                    R.string.screen_off_volume_skip,
                    R.string.auto_skip_next_on_error,
                    R.string.wakelock,
                    R.string.low_data_mode_title,
                    R.string.stop_music_on_task_clear,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.CAR,
            titleRes = R.string.car_mode,
            iconRes = R.drawable.car,
            optionRes =
                listOf(
                    R.string.car_autoplay,
                    R.string.car_open_screen,
                    R.string.car_lightweight_streaming_title,
                    R.string.car_voice_wake_word_title,
                    R.string.car_voice_hands_free_title,
                    R.string.car_wave_setting_title,
                    R.string.car_bt_eq_auto_title,
                    R.string.car_eq_profile_title,
                    R.string.car_bt_bind_device_title,
                    R.string.car_my_car,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.AUDIO_LAB,
            titleRes = R.string.audio_lab_title,
            iconRes = R.drawable.equalizer,
            optionRes =
                listOf(
                    R.string.device_profiles_title,
                    R.string.autoeq_title,
                    R.string.audio_lab_reset_all,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.AUDIO_LAB_EQUALIZER,
            titleRes = R.string.audio_lab_title,
            iconRes = R.drawable.equalizer,
            optionRes =
                listOf(
                    R.string.audio_lab_eq_title,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.AUDIO_LAB_FX,
            titleRes = R.string.audio_lab_title,
            iconRes = R.drawable.equalizer,
            optionRes =
                listOf(
                    R.string.audio_lab_fx_title,
                    R.string.audio_lab_spatial_title,
                    R.string.audio_lab_spatial_surround,
                    R.string.audio_lab_spatial_mono,
                    R.string.audio_lab_reverb_title,
                    R.string.audio_lab_loudness_title,
                    R.string.audio_lab_eight_d_title,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.AUDIO_LAB_QUALITY,
            titleRes = R.string.audio_quality_sources_title,
            iconRes = R.drawable.equalizer,
            optionRes =
                listOf(
                    R.string.audio_quality_sources_title,
                    R.string.stream_priority_section,
                    R.string.enable_lossless,
                    R.string.flac_streaming_toggle,
                    R.string.audio_quality_streaming,
                    R.string.flac_streaming_quality,
                    R.string.flac_download_quality,
                    R.string.memory_cache_toggle,
                    R.string.select_flac_download_folder,
                    R.string.provider_monochrome,
                    R.string.qobuz_login_title,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.AUDIO_LAB_PASS,
            titleRes = R.string.audiopass_hub_title,
            iconRes = R.drawable.equalizer,
            optionRes =
                listOf(
                    R.string.audiopass_hub_title,
                    R.string.audiopass_prefer_usb,
                    R.string.audiopass_hires,
                    R.string.audiopass_resampler,
                    R.string.audiopass_passthrough,
                    R.string.audiopass_dac_volume,
                    R.string.audiopass_fixed_volume,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.AUDIO_LAB_TRANSITIONS,
            titleRes = R.string.transitions_title,
            iconRes = R.drawable.equalizer,
            optionRes =
                listOf(
                    R.string.transitions_title,
                    R.string.transition_mode_crossfade,
                    R.string.transition_mode_automix,
                    R.string.transition_mode_crossmix,
                    R.string.transition_gapless_title,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.CONTENT,
            titleRes = R.string.content,
            iconRes = R.drawable.language,
            optionRes =
                listOf(
                    R.string.app_language,
                    R.string.content_language,
                    R.string.content_country,
                    R.string.you_might_like_source,
                    R.string.hide_explicit,
                    R.string.hide_video,
                    R.string.prefer_song_over_video,
                    R.string.top_length,
                    R.string.set_quick_picks,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.STORAGE,
            titleRes = R.string.storage,
            iconRes = R.drawable.storage,
            optionRes =
                listOf(
                    R.string.settings_download_wifi_only_title,
                    R.string.settings_download_charging_only_title,
                    R.string.settings_auto_lyrics_flac_title,
                    R.string.settings_remove_yt_after_flac_title,
                    R.string.settings_keep_16bit_flac_title,
                    R.string.settings_library_check_group,
                    R.string.downloaded_songs,
                    R.string.cleanup_title,
                    R.string.max_song_cache_size,
                    R.string.clear_song_cache,
                    R.string.max_image_cache_size,
                    R.string.clear_image_cache,
                    R.string.storage_folder,
                    R.string.smart_trimmer,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.BACKUP_RESTORE,
            titleRes = R.string.backup_restore,
            iconRes = R.drawable.backup,
            optionRes =
                listOf(
                    R.string.auto_backup_title,
                    R.string.backup_one_click_title,
                    R.string.action_backup,
                    R.string.action_restore,
                    R.string.import_online,
                    R.string.import_csv,
                    R.string.integrity_check_title,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.INTERNET,
            titleRes = R.string.internet,
            iconRes = R.drawable.wifi_proxy,
            optionRes =
                listOf(
                    R.string.dns_over_https,
                    R.string.dns_provider,
                    R.string.enable_proxy,
                    R.string.stream_bypass_proxy,
                    R.string.test_proxy_connection,
                    R.string.ip_rotation,
                    R.string.po_token_generation,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.PRIVACY,
            titleRes = R.string.settings_behavior_title,
            iconRes = R.drawable.swipe,
            optionRes =
                listOf(
                    R.string.pause_listen_history,
                    R.string.clear_listen_history,
                    R.string.pause_search_history,
                    R.string.clear_search_history,
                    R.string.haptics,
                    R.string.detect_copied_links,
                    R.string.disable_screenshot,
                ),
        ),
        SettingsSearchScreen(
            route = SettingsRoutes.MISC,
            titleRes = R.string.experiment_settings,
            iconRes = R.drawable.manage_search,
            optionRes =
                listOf(
                    R.string.show_nerd_stats,
                    R.string.debug_logs,
                ),
        ),
    )

private val CombiningMarks = Regex("\\p{Mn}+")
private val Spaces = Regex("\\s+")

/** Sem acento, maiúscula nem hífen: "wifi" também acha "Wi-Fi". */
private fun String.forSearch(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(CombiningMarks, "").replace("-", "").lowercase()

/**
 * As opções em que toda palavra de [query] aparece no nome ou no nome da tela, sem ligar para acento nem maiúscula.
 * Ao menos uma palavra precisa estar no nome, e o que bate só pelo nome vem primeiro.
 */
internal fun List<SettingsSearchEntry>.matching(query: String): List<SettingsSearchEntry> {
    val words = query.forSearch().split(Spaces).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return mapNotNull { entry ->
        val title = entry.title.forSearch()
        val whole = "$title ${entry.screen.forSearch()}"
        val inTitle = words.count { it in title }
        entry.takeIf { inTitle > 0 && words.all { it in whole } }?.let { it to inTitle }
    }.sortedByDescending { (_, inTitle) -> inTitle }
        .map { (entry, _) -> entry }
        .distinctBy { it.title.forSearch() to it.route }
}

/** O campo fica na tela inicial dos ajustes; Voltar ou o X limpam a busca. */
@Composable
internal fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(enabled = query.isNotEmpty()) { onQueryChange("") }
    TextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.settings_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon =
            if (query.isEmpty()) {
                null
            } else {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(painterResource(R.drawable.close), contentDescription = stringResource(R.string.clear))
                    }
                }
            },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        shape = zeroShape(ZeroRadius.Medium),
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        modifier = modifier.fillMaxWidth(),
    )
}
