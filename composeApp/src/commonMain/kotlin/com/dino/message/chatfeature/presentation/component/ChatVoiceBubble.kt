package com.dino.message.chatfeature.presentation.component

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import com.dino.message.threadfeature.presentation.music.MediaPlaybackEngine
import com.dino.message.threadfeature.presentation.music.PlaybackEngineEvent

@Composable
fun ChatVoiceBubble(
    attachmentUrl: String?,
    sent: Boolean,
    createEngine: () -> MediaPlaybackEngine,
) {
    if (attachmentUrl.isNullOrBlank()) return

    var isPlaying by remember(attachmentUrl) { mutableStateOf(false) }
    var durationMs by remember(attachmentUrl) { mutableLongStateOf(0) }
    var currentMs by remember(attachmentUrl) { mutableLongStateOf(0) }
    var hasError by remember(attachmentUrl) { mutableStateOf(false) }
    val engine = remember(attachmentUrl) { createEngine() }
    val music = LocalMediaPlaybackController.current

    DisposableEffect(engine) {
        engine.load(attachmentUrl) { event ->
            when (event) {
                is PlaybackEngineEvent.Progress -> {
                    durationMs = event.durationMs
                    currentMs = event.positionMs
                }
                is PlaybackEngineEvent.Status -> isPlaying = event.playing
                is PlaybackEngineEvent.Failure -> {
                    hasError = true
                    isPlaying = false
                }
                PlaybackEngineEvent.Ended -> {
                    engine.seekTo(0)
                    isPlaying = false
                    currentMs = 0
                }
            }
        }
        onDispose { engine.close() }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = if (durationMs > 0) (currentMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
        label = "voice_progress",
    )
    val displaySec = (if (isPlaying) currentMs else durationMs) / 1000
    val timeLabel = "${displaySec / 60}:${(displaySec % 60).toString().padStart(2, '0')}"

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
                if (isPlaying) {
                    engine.pause()
                } else {
                    music?.pauseForCompetingAudio()
                    engine.play()
                }
            },
            enabled = !hasError && durationMs > 0,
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
