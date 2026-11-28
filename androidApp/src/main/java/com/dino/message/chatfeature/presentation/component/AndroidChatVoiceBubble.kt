package com.dino.message.chatfeature.presentation.component

import android.media.MediaPlayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.threadfeature.presentation.music.MusicPlaybackManager
import kotlinx.coroutines.delay

@Composable
fun AndroidChatVoiceBubble(
    attachmentUrl: String?,
    sent: Boolean
) {
    if (attachmentUrl.isNullOrBlank()) return

    var isPlaying by remember(attachmentUrl) { mutableStateOf(false) }
    var progress by remember(attachmentUrl) { mutableFloatStateOf(0f) }
    var durationMs by remember(attachmentUrl) { mutableStateOf(0) }
    var currentMs by remember(attachmentUrl) { mutableStateOf(0) }
    val mediaPlayer = remember(attachmentUrl) { MediaPlayer() }
    var isPrepared by remember(attachmentUrl) { mutableStateOf(false) }
    var hasError by remember(attachmentUrl) { mutableStateOf(false) }

    DisposableEffect(attachmentUrl) {
        try {
            mediaPlayer.reset()
            mediaPlayer.setDataSource(attachmentUrl)
            mediaPlayer.setOnPreparedListener {
                durationMs = it.duration
                isPrepared = true
            }
            mediaPlayer.setOnCompletionListener {
                isPlaying = false
                progress = 0f
                currentMs = 0
            }
            mediaPlayer.setOnErrorListener { _, _, _ ->
                hasError = true
                isPlaying = false
                true
            }
            mediaPlayer.prepareAsync()
        } catch (_: Exception) {
            hasError = true
        }
        onDispose {
            try {
                mediaPlayer.release()
            } catch (_: Exception) { }
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying && isPrepared) {
            try {
                currentMs = mediaPlayer.currentPosition
                progress = if (durationMs > 0) currentMs.toFloat() / durationMs else 0f
            } catch (_: Exception) { }
            delay(100)
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        label = "voice_progress"
    )

    val totalSec = durationMs / 1000
    val curSec = currentMs / 1000
    val displaySec = if (isPlaying) curSec else totalSec
    val timeLabel = "%d:%02d".format(displaySec / 60, displaySec % 60)

    val accentColor = if (sent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(min = 190.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                color = accentColor.copy(alpha = 0.08f),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 6.dp, vertical = 5.dp)
    ) {
        IconButton(
            onClick = {
                if (hasError || !isPrepared) return@IconButton
                if (isPlaying) {
                    mediaPlayer.pause()
                    isPlaying = false
                } else {
                    MusicPlaybackManager.pauseForCompetingAudio()
                    mediaPlayer.start()
                    isPlaying = true
                }
            },
            modifier = Modifier.size(38.dp),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = accentColor
            )
        ) {
            Icon(
                imageVector = if (isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = accentColor,
                trackColor = accentColor.copy(alpha = 0.2f),
                drawStopIndicator = {}
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (hasError) "Error" else timeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f)
            )
        }
    }
}
