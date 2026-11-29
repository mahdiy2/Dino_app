package com.dino.message.threadfeature.presentation.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.feed_mode_followers
import com.dino.message.composeapp.generated.resources.feed_mode_mixed
import com.dino.message.composeapp.generated.resources.feed_mode_music
import com.dino.message.threadfeature.domain.model.FeedMode
import org.jetbrains.compose.resources.stringResource

@Composable
fun ExpressiveFeedModeTabs(
    selectedMode: FeedMode,
    onModeSelected: (FeedMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabItems = listOf(
        FeedMode.FOLLOWERS to stringResource(Res.string.feed_mode_followers),
        FeedMode.MIXED to stringResource(Res.string.feed_mode_mixed),
        FeedMode.MUSIC to stringResource(Res.string.feed_mode_music),
    )

    val selectedIndex = tabItems.indexOfFirst { it.first == selectedMode }.coerceAtLeast(0)
    val horizontalInset = 6.dp
    val tabSpacing = 6.dp

    val interactionSource = remember { MutableInteractionSource() }


    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalInset, vertical = 6.dp)
        ) {
            val tabCount = tabItems.size
            val tabWidth = (maxWidth - (tabSpacing * (tabCount - 1))) / tabCount
            val indicatorOffsetTarget =
                (tabWidth + tabSpacing) * selectedIndex
            val indicatorOffset by animateDpAsState(
                targetValue = indicatorOffsetTarget,
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.78f,
                    stiffness = 520f
                ),
                label = "feedTabsIndicatorOffset"
            )
            val indicatorColor by animateColorAsState(
                targetValue = MaterialTheme.colorScheme.primaryContainer,
                label = "feedTabsIndicatorColor"
            )

            Surface(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(tabWidth)
                    .requiredHeightIn(min = 44.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = indicatorColor,
                tonalElevation = 2.dp,
                shadowElevation = 0.dp
            ) {}

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tabSpacing)
            ) {
                tabItems.forEach { (mode, label) ->
                    val selected = mode == selectedMode
                    val animatedTextColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        label = "feedTabTextColor"
                    )

                    Surface(
                        modifier = Modifier
                            .width(tabWidth)
                            .requiredHeightIn(min = 44.dp)
                            .clip(MaterialTheme.shapes.extraLarge)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null
                            ) {
                                onModeSelected(mode)
                            },
                        color = Color.Transparent,
                        shape = MaterialTheme.shapes.extraLarge
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 12.dp),
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = if (selected) {
                                    MaterialTheme.typography.labelLarge
                                } else {
                                    MaterialTheme.typography.labelMedium
                                },
                                color = animatedTextColor
                            )
                        }
                    }
                }
            }
        }
    }
}
