package re.muwmix.yuma.ui.player.player_0.sett

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.KaraokeKey
import re.muwmix.yuma.constants.KaraokeModelKey
import re.muwmix.yuma.playback.karaoke.KaraokeModel
import re.muwmix.yuma.playback.karaoke.KaraokeModels
import re.muwmix.yuma.playback.karaoke.KaraokeState
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference
import javax.inject.Inject

@HiltViewModel
class KaraokeViewModel
    @Inject
    constructor(
        private val models: KaraokeModels,
    ) : ViewModel() {
        val state: StateFlow<KaraokeState> = models.state

        fun retry(model: KaraokeModel) = models.use(model)
    }

@Composable
internal fun KaraokeMenuContent(
    accent: Color,
    viewModel: KaraokeViewModel = hiltViewModel(),
) {
    val (enabled, onEnabledChange) = rememberPreference(KaraokeKey, false)
    val (model, onModelChange) = rememberEnumPreference(KaraokeModelKey, KaraokeModel.QUALITY)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val font = LocalArchiveTuneFontFamily.current
    val failed = enabled && state == KaraokeState.DownloadFailed

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.karaoke_title),
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = font,
            modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
        )
        SettingsSwitchRow(
            title = stringResource(R.string.karaoke_remove_vocals),
            subtitle = when (val current = state.takeIf { enabled } ?: KaraokeState.Off) {
                KaraokeState.Off -> stringResource(R.string.karaoke_desc)
                is KaraokeState.Downloading ->
                    stringResource(R.string.karaoke_downloading, (current.progress * 100).toInt())
                KaraokeState.Loading -> stringResource(R.string.karaoke_loading)
                KaraokeState.Ready -> stringResource(R.string.karaoke_ready)
                KaraokeState.DownloadFailed -> stringResource(R.string.karaoke_download_failed)
                KaraokeState.Unsupported -> stringResource(R.string.karaoke_unsupported)
            },
            checked = enabled,
            onCheckedChange = { if (failed) viewModel.retry(model) else onEnabledChange(it) },
            vibrantColor = accent,
            index = 0,
            count = KaraokeModel.entries.size + 1,
        )
        (state as? KaraokeState.Downloading)?.takeIf { enabled }?.let { download ->
            LinearProgressIndicator(
                progress = { download.progress },
                color = accent,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            )
        }
        KaraokeModel.entries.forEachIndexed { index, option ->
            Spacer(Modifier.height(SettingsDimensions.SegmentedItemGap))
            CompactMenuRow(
                title = stringResource(
                    if (option == KaraokeModel.QUALITY) R.string.karaoke_model_quality else R.string.karaoke_model_light,
                ),
                subtitle = stringResource(
                    if (option == KaraokeModel.QUALITY) R.string.karaoke_model_quality_desc else R.string.karaoke_model_light_desc,
                ),
                iconResId = if (option == model) R.drawable.check else R.drawable.graphic_eq,
                isActive = option == model,
                activeIconTint = accent,
                onClick = { onModelChange(option) },
                index = index + 1,
                count = KaraokeModel.entries.size + 1,
            )
        }
        Text(
            text = stringResource(R.string.karaoke_hint),
            color = Color.White.copy(alpha = SettingsDimensions.YumaRowSubtitleAlpha),
            fontSize = 12.sp,
            fontFamily = font,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp),
        )
    }
}
