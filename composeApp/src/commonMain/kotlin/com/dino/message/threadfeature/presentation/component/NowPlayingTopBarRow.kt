package com.dino.message.threadfeature.presentation.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController

@Composable
fun NowPlayingTopBarRow(
    onOpenPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
    liquidGlass: Boolean = false,
) {
    val playback = requireNotNull(LocalMediaPlaybackController.current)
    val playbackState by playback.playbackState.collectAsState()
    val currentTrackUrl = playbackState.currentTrackUrl

    AnimatedVisibility(
        visible = !currentTrackUrl.isNullOrBlank(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val rowShape = RoundedCornerShape(28.dp)
        val coolGradient = Brush.horizontalGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.tertiaryContainer
            )
        )
        val contentColor = if (liquidGlass) dinoSettings.accent else MaterialTheme.colorScheme.onPrimaryContainer

        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            shape = rowShape,
            color = if (liquidGlass) dinoSettings.surface else Color.Transparent,
            shadowElevation = if (liquidGlass) 0.dp else 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (liquidGlass) Modifier else Modifier.background(brush = coolGradient, shape = rowShape))
                    .clickable(onClick = { onOpenPlaylist(currentTrackUrl.orEmpty()) }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val playIcon = if (playbackState.isPlaying) AppIcons.Pause else AppIcons.PlayArrow
                val playLabel = if (playbackState.isPlaying) "Pause music" else "Play music"
                NowPlayingAction(playIcon, playLabel, liquidGlass, contentColor) {
                    playback.toggleTrack(
                        currentTrackUrl.orEmpty(),
                        title = playbackState.title,
                        artist = playbackState.artist,
                    )
                }

                Text(
                    modifier = Modifier.weight(1f),
                    text = playbackState.title ?: "Music track",
                    style = if (liquidGlass) dinoTextStyle() else MaterialTheme.typography.bodyMedium,
                    color = if (liquidGlass) dinoSettings.text else contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                NowPlayingAction(AppIcons.Close, "Close music player", liquidGlass, contentColor) {
                    playback.stop()
                }
            }
        }
    }
}


@Composable
private fun NowPlayingAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    liquidGlass: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    if (liquidGlass) {
        DinoGlassIconButton(
            label = label,
            onClick = onClick,
            glass = Modifier.dinoControlGlass(
                null, LocalDinoBackdropMode.current, dinoSettings, LocalDinoGlassRim.current,
            ),
            liquidPress = true,
        ) { DinoIcon(icon, tint = tint) }
    } else {
        IconButton(onClick = onClick) {
            Icon(icon, label, modifier = if (icon == AppIcons.Close) Modifier.size(20.dp) else Modifier, tint = tint)
        }
    }
}
