package re.muwmix.yuma.ui.component.quality

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.zeroShape
import androidx.compose.ui.graphics.Shape

private val BadgeShape: Shape @Composable get() = zeroShape(ZeroRadius.Small)

/** Selo do formato real. [full] é a versão do player, com taxa de amostragem ou bitrate por extenso. */
@Composable
fun ZeroQualityBadge(
    quality: AudioQuality,
    palette: ZeroPalette,
    modifier: Modifier = Modifier,
    full: Boolean = false,
) {
    val container: Color
    val content: Color
    when (quality.tier) {
        QualityTier.HIGH_RES -> {
            container = palette.goldTint
            content = palette.goldStrong
        }
        QualityTier.LOSSLESS -> {
            container = palette.surface4
            content = palette.text
        }
        QualityTier.LOSSY -> {
            container = Color.Transparent
            content = palette.text2
        }
    }
    val locale = LocalConfiguration.current.locales[0]
    Box(
        modifier = modifier
            .heightIn(min = 20.dp)
            .background(container, BadgeShape)
            .then(
                if (quality.tier == QualityTier.LOSSY) {
                    Modifier.border(1.dp, palette.outline, BadgeShape)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = if (full) 8.dp else 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (full) quality.fullLabel(locale) else quality.shortLabel,
            style = TextStyle(
                color = content,
                fontFamily = LocalArchiveTuneFontFamily.current,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = if (full) 2 else 1,
            softWrap = full,
        )
    }
}
