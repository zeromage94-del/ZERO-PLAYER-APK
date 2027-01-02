package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.motion.enterOnChange
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction

import re.muwmix.yuma.ui.component.LikeBurstState
import re.muwmix.yuma.ui.component.LikeSlot
import re.muwmix.yuma.ui.component.likeButtonTarget
import re.muwmix.yuma.ui.component.MarqueeText
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.theme.SoftTextShadow
import re.muwmix.yuma.ui.theme.zeroShape

@Composable
fun PlayerMetadata(
    title: String,
    artist: String,
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
    onMoreClick: () -> Unit = {},
    isVisible: Boolean = true,
    enabled: Boolean = true,
    likeFractionProvider: (() -> Float)? = null,
    likeEnabled: Boolean = true,
    likeBurst: LikeBurstState? = null,
) {
    val haptics = rememberYumaHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PlayerSeekBarDefaults.HorizontalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 14.dp),
            horizontalAlignment = Alignment.Start
        ) {
            // Клик по треку -> Открыть альбом
            var lastTrackClickTime by remember { mutableLongStateOf(0L) }
            val trackInteraction = remember { MutableInteractionSource() }
            val isTrackPressed by trackInteraction.collectIsPressedAsState()
            val trackScale by animateFloatAsState(
                targetValue = if (isTrackPressed) 0.97f else 1f,
                animationSpec = tween(120),
                label = "TrackClickBounce"
            )

            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = if (enabled) trackScale else 1f
                        scaleY = if (enabled) trackScale else 1f
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .clip(zeroShape(4.dp))
                    .then(
                        if (enabled) {
                            Modifier.clickable(
                                role = Role.Button,
                                interactionSource = trackInteraction,
                                indication = null
                            ) {
                        val now = System.currentTimeMillis()
                        if (now - lastTrackClickTime > 450L) {
                            lastTrackClickTime = now
                            onAction(PlayerAction.OpenAlbum)
                        }
                    }
                } else Modifier
            )
            ) {
                MarqueeText(
                    text = title,
                    style = TextStyle(
                        color = PlayerColors.Text,
                        fontSize = 22.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = MaterialTheme.typography.titleLarge.fontFamily,
                        shadow = SoftTextShadow
                    ),
                    maxLines = 1,
                    modifier = Modifier.enterOnChange(title),
                    isVisible = isVisible
                )
            }

            // Клик по артисту -> Открыть артиста
            var lastArtistClickTime by remember { mutableLongStateOf(0L) }
            val artistInteraction = remember { MutableInteractionSource() }
            val isArtistPressed by artistInteraction.collectIsPressedAsState()
            val artistScale by animateFloatAsState(
                targetValue = if (isArtistPressed) 0.97f else 1f,
                animationSpec = tween(120),
                label = "ArtistClickBounce"
            )

            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .graphicsLayer {
                        scaleX = if (enabled) artistScale else 1f
                        scaleY = if (enabled) artistScale else 1f
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .clip(zeroShape(4.dp))
                    .then(
                        if (enabled) {
                            Modifier.clickable(
                                role = Role.Button,
                                interactionSource = artistInteraction,
                                indication = null
                            ) {
                        val now = System.currentTimeMillis()
                        if (now - lastArtistClickTime > 450L) {
                            lastArtistClickTime = now
                            onAction(PlayerAction.OpenArtist)
                        }
                    }
                } else Modifier
            )
            ) {
                MarqueeText(
                    text = artist,
                    style = TextStyle(
                        color = PlayerColors.TextSecondary,
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        fontFamily = LocalArchiveTuneFontFamily.current,
                        shadow = SoftTextShadow
                    ),
                    maxLines = 1,
                    modifier = Modifier.enterOnChange(title, from = 28.dp),
                    isVisible = isVisible
                )
            }

        }

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Кнопка лайка
            var lastLikeClickTime by remember { mutableLongStateOf(0L) }

            val heartColor by animateColorAsState(
                targetValue = if (state.isLiked) PlayerColors.accent else PlayerColors.TextSecondary,
                animationSpec = tween(300),
                label = "MetadataHeartColor"
            )

            val interactionSource = remember { MutableInteractionSource() }
            val isPressed by interactionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (isPressed) 0.85f else 1f,
                label = "LikeBounce"
            )

            val resolvedLikeEnabled = enabled && likeEnabled

            Box(
                modifier = Modifier
                    .padding(start = 12.dp)
                    .size(48.dp)
                    .likeButtonTarget(likeBurst, LikeSlot.PLAYER)
                    .graphicsLayer {
                        scaleX = if (resolvedLikeEnabled) scale else 1f
                        scaleY = if (resolvedLikeEnabled) scale else 1f
                        if (likeFractionProvider != null) {
                            val p = (likeFractionProvider.invoke() / 0.45f).coerceIn(0f, 1f)
                            alpha = (1f - p).coerceIn(0f, 1f)
                        }
                    }
                    .clip(CircleShape)
                    .then(
                        if (resolvedLikeEnabled) {
                            Modifier.clickable(
                                role = Role.Button,
                                interactionSource = interactionSource,
                                indication = null
                            ) {
                        val now = System.currentTimeMillis()
                        if (now - lastLikeClickTime > 450L) {
                            lastLikeClickTime = now
                            if (likeBurst != null) {
                                likeBurst.likeFromButton(LikeSlot.PLAYER, state.isLiked) {
                                    onAction(PlayerAction.Like)
                                }
                            } else {
                                onAction(PlayerAction.Like)
                            }
                        }
                    }
                } else Modifier
            ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = if (state.isLiked) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline),
                    contentDescription = androidx.compose.ui.res.stringResource(if (state.isLiked) R.string.action_remove_like else R.string.action_like),
                    tint = heartColor,
                    modifier = Modifier.size(26.dp)
                )
            }

            if (state.isImmersiveEnabled) {
                var lastMoreClickTime by remember { mutableLongStateOf(0L) }
                val moreInteractionSource = remember { MutableInteractionSource() }
                val isMorePressed by moreInteractionSource.collectIsPressedAsState()
                val moreScale by animateFloatAsState(
                    targetValue = if (isMorePressed) 0.85f else 1f,
                    label = "MetadataMoreBounce"
                )

                Box(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(48.dp)
                        .graphicsLayer {
                            scaleX = if (enabled) moreScale else 1f
                            scaleY = if (enabled) moreScale else 1f
                        }
                        .clip(CircleShape)
                        .then(
                            if (enabled) {
                                Modifier.clickable(
                                    role = Role.Button,
                                    interactionSource = moreInteractionSource,
                                    indication = null
                                ) {
                            val now = System.currentTimeMillis()
                            if (now - lastMoreClickTime > 450L) {
                                lastMoreClickTime = now
                                haptics.click()
                                onMoreClick()
                            }
                        }
                    } else Modifier
                ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_more),
                        contentDescription = androidx.compose.ui.res.stringResource(R.string.more_options),
                        tint = PlayerColors.TextSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
