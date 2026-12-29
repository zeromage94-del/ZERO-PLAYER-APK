package re.muwmix.yuma.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.constants.NavigationTabActivityDotSize
import re.muwmix.yuma.constants.NavigationTabContentDurationMs
import re.muwmix.yuma.constants.NavigationTabContentPaddingVertical
import re.muwmix.yuma.constants.NavigationTabIconSize
import re.muwmix.yuma.constants.NavigationTabLabelLineHeight
import re.muwmix.yuma.constants.NavigationTabLabelSize
import re.muwmix.yuma.constants.NavigationTabLabelTopPadding
import re.muwmix.yuma.constants.NavigationTabPressedScale
import re.muwmix.yuma.constants.NavigationTabSlotPaddingHorizontal
import re.muwmix.yuma.constants.NavigationTabSlotPaddingVertical
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.theme.yumaCombinedClickable
import re.muwmix.yuma.ui.theme.zeroPillShape

private const val NavigationTabArrivalScale = 0.84f

internal val NavigationTabLabelStyle = TextStyle(
    fontSize = NavigationTabLabelSize,
    lineHeight = NavigationTabLabelLineHeight,
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun RowScope.NavigationTabItem(
    screen: Screens,
    selected: Boolean,
    showLabel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDoubleClick: (() -> Unit)? = null,
    activityDescription: String? = null,
) {
    val contentColor by animateColorAsState(
        targetValue = if (selected) NavBarColors.iconSelected else NavBarColors.iconInactive,
        animationSpec = tween(durationMillis = NavigationTabContentDurationMs),
        label = "ContentColor",
    )
    val label = stringResource(screen.titleId)
    val animationsDisabled = LocalAnimationsDisabled.current
    val selection = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (animationsDisabled) snap() else tween(durationMillis = NavigationTabContentDurationMs),
        label = "Selection",
    )
    val iconScale = remember { Animatable(1f) }
    var wasSelected by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) {
        val isArriving = selected && !wasSelected
        wasSelected = selected
        if (isArriving && !animationsDisabled) {
            iconScale.snapTo(NavigationTabArrivalScale)
            iconScale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 650f))
        } else {
            iconScale.snapTo(1f)
        }
    }

    Box(
        modifier = modifier
            .weight(1f)
            .fillMaxHeight()
            .padding(
                horizontal = NavigationTabSlotPaddingHorizontal,
                vertical = NavigationTabSlotPaddingVertical,
            )
            .clip(zeroPillShape())
            .yumaCombinedClickable(
                pressedScale = NavigationTabPressedScale,
                onClick = onClick,
                onDoubleClick = onDoubleClick,
            )
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
                activityDescription?.let { stateDescription = it }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(vertical = NavigationTabContentPaddingVertical),
        ) {
            Box {
                // O contorno vira o preenchido por cima dele, e não de um quadro para o outro.
                Box(
                    Modifier.graphicsLayer {
                        scaleX = iconScale.value
                        scaleY = iconScale.value
                    },
                ) {
                    Icon(
                        painter = painterResource(screen.iconIdInactive),
                        contentDescription = label.takeIf { !showLabel },
                        tint = contentColor,
                        modifier = Modifier.size(NavigationTabIconSize).graphicsLayer { alpha = 1f - selection.value },
                    )
                    Icon(
                        painter = painterResource(screen.iconIdActive),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(NavigationTabIconSize).graphicsLayer { alpha = selection.value },
                    )
                }
                if (activityDescription != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = NavigationTabActivityDotSize)
                            .size(NavigationTabActivityDotSize)
                            .background(if (selected) NavBarColors.iconSelected else NavBarColors.iconActive, CircleShape),
                    )
                }
            }
            if (showLabel) {
                Text(
                    text = label,
                    color = contentColor,
                    style = LocalTextStyle.current.merge(NavigationTabLabelStyle),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(top = NavigationTabLabelTopPadding),
                )
            }
        }
    }
}
