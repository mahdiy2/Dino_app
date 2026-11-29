package com.dino.message.threadfeature.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.dino.message.chatfeature.presentation.component.LocalPlatformAudioRecorderFactory
import com.dino.message.chatfeature.presentation.component.LocalMicrophonePermission
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.post_music_record
import com.dino.message.composeapp.generated.resources.post_music_use_recording
import com.dino.message.composeapp.generated.resources.post_music_discard_recording
import com.dino.message.composeapp.generated.resources.post_music_record_failed
import com.dino.message.composeapp.generated.resources.post_music_save_recording_failed
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PostAudioRecorder(enabled: Boolean, onRecorded: (ReadableMediaFile) -> Unit) {
    val factory = requireNotNull(LocalPlatformAudioRecorderFactory.current)
    val permission = LocalMicrophonePermission.current
    val recorder = remember(factory) { factory.createRecorder() }
    val scope = rememberCoroutineScope()
    val recordingFailed = stringResource(Res.string.post_music_record_failed)
    val savingFailed = stringResource(Res.string.post_music_save_recording_failed)
    var recording by remember(recorder) { mutableStateOf(false) }
    var busy by remember(recorder) { mutableStateOf(false) }
    var error by remember(recorder) { mutableStateOf<String?>(null) }

    DisposableEffect(recorder) { onDispose(recorder::release) }

    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = enabled && !busy, onClick = {
                error = null
                busy = true
                if (recording) {
                    scope.launch {
                        try {
                            val file = recorder.stopRecording()?.file
                            recording = false
                            if (file == null) error = savingFailed else onRecorded(file)
                        } finally {
                            busy = false
                        }
                    }
                } else {
                    permission.request { granted ->
                        if (!granted) {
                            error = recordingFailed
                            busy = false
                        } else {
                            scope.launch {
                                try {
                                    recording = recorder.startRecording()
                                    if (!recording) error = recordingFailed
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                }
            }) {
                Text(stringResource(if (recording) Res.string.post_music_use_recording else Res.string.post_music_record))
            }
            if (recording) {
                TextButton(enabled = enabled && !busy, onClick = {
                    recorder.cancelRecording()
                    recording = false
                }) { Text(stringResource(Res.string.post_music_discard_recording)) }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
