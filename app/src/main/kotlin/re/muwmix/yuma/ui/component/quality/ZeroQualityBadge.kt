package re.muwmix.yuma.ui.component.quality

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.ui.motion.rememberSceneBurst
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
    val shine = if (full) Modifier.shine(quality, content) else Modifier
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
            .then(shine)
            .padding(horizontal = if (full) 8.dp else 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (full) quality.fullLabel(locale) else quality.shortLabel,
            style = TextStyle(
                color = content,
                fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = if (full) 2 else 1,
            softWrap = full,
        )
    }
}

/** Reflexo que atravessa o selo uma vez, quando a faixa nova é Hi-Res. */
@Composable
private fun Modifier.shine(
    quality: AudioQuality,
    color: Color,
): Modifier {
    val burst = rememberSceneBurst(trigger = quality, durationMs = 900, plays = { it.tier == QualityTier.HIGH_RES })
    return clip(BadgeShape).drawWithCache {
        val band = size.height * 1.6f
        val light =
            Brush.linearGradient(
                listOf(Color.Transparent, color.copy(alpha = 0.55f), Color.Transparent),
                start = Offset.Zero,
                end = Offset(band, band * 0.4f),
            )
        onDrawBehind {
            val progress = burst.floatValue
            if (progress <= 0f) return@onDrawBehind
            translate(left = -band + (size.width + band) * progress) { drawRect(light, size = Size(band, size.height)) }
        }
    }
}
