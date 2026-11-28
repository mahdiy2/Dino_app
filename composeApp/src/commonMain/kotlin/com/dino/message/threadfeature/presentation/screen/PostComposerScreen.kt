package com.dino.message.threadfeature.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dino.message.chatfeature.presentation.component.LocalPlatformAudioRecorderFactory
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.threadfeature.presentation.viewmodel.PostComposerStateHolder
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun PostComposerScreen(
    quotedPostId: Long,
    editPostId: Long,
    audio: Boolean,
    picker: UploadMediaPicker,
    goBack: () -> Unit,
) {
    val holder = rememberStateHolder(
        PostComposerStateHolder::class,
        quotedPostId, editPostId, audio,
        parameters = listOf(quotedPostId.takeIf { it > 0 }, editPostId.takeIf { it > 0 }, audio),
    )
    val recorderFactory = LocalPlatformAudioRecorderFactory.current
    val recorder = remember(audio, recorderFactory) { if (audio) recorderFactory?.createRecorder() else null }
    val scope = rememberCoroutineScope()
    var recording by remember(recorder) { mutableStateOf(false) }
    var recordingBusy by remember(recorder) { mutableStateOf(false) }
    var recordingError by remember(recorder) { mutableStateOf<String?>(null) }
    DisposableEffect(recorder) { onDispose { recorder?.release() } }
    LaunchedEffect(holder) { holder.load() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = goBack, enabled = !holder.submitting) { Text("Back") }
            Text(
                when {
                    holder.editPostId != null -> "Edit post"
                    audio -> "New audio post"
                    else -> "New post"
                },
                style = MaterialTheme.typography.titleLarge,
            )
        }
        recordingError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        holder.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (holder.loading || holder.submitting) {
            val progress = holder.uploadProgress
            if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
        if (!holder.ready) {
            if (!holder.loading) TextButton(onClick = holder::load) { Text("Retry") }
            return@Column
        }
        OutlinedTextField(
            value = holder.text,
            onValueChange = { holder.text = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = !holder.submitting,
            label = { Text("Post text") },
        )
        if (holder.editPostId == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(holder.followersOnly, { holder.followersOnly = it }, enabled = !holder.submitting)
                Text("Followers only")
            }
        }
        holder.existing.forEach { media ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(media.title ?: media.display_name ?: media.mime_type, Modifier.weight(1f))
                TextButton(onClick = { holder.remove(media) }, enabled = !holder.submitting) { Text("Remove") }
            }
        }
        holder.files.forEach { media ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(media.fileName, Modifier.weight(1f))
                TextButton(onClick = { holder.remove(media) }, enabled = !holder.submitting) { Text("Remove") }
            }
            if (audio) {
                OutlinedTextField(
                    value = media.trackTitle.orEmpty(),
                    onValueChange = { holder.updateTrack(media.file, it, media.trackArtist) },
                    enabled = !holder.submitting,
                    label = { Text("Track title") },
                )
                OutlinedTextField(
                    value = media.trackArtist.orEmpty(),
                    onValueChange = { holder.updateTrack(media.file, media.trackTitle, it) },
                    enabled = !holder.submitting,
                    label = { Text("Artist") },
                )
            }
        }
        val fileCount = holder.files.size + holder.existing.size
        TextButton(
            enabled = !holder.submitting && !recording && !recordingBusy && fileCount < if (audio) 1 else 8,
            onClick = {
                val categories = if (audio) setOf(UploadMediaCategory.Audio)
                else setOf(UploadMediaCategory.Image, UploadMediaCategory.Video)
                picker.pick(categories, holder::picked)
            },
        ) { Text(if (audio) "Choose audio" else "Add image or video") }
        if (recorder != null && fileCount == 0 && !holder.submitting) {
            Row {
                TextButton(
                    enabled = !recordingBusy,
                    onClick = {
                        recordingError = null
                        recordingBusy = true
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                if (recording) {
                                    val audioFile = recorder.stopRecording()
                                    recording = false
                                    if (audioFile == null) recordingError = "Could not save the recording."
                                    else holder.picked(Result.success(audioFile.file))
                                } else {
                                    recording = recorder.startRecording()
                                    if (!recording) recordingError =
                                        "Microphone unavailable. Check permissions or choose an audio file."
                                }
                            } finally {
                                recordingBusy = false
                            }
                        }
                    },
                ) { Text(if (recording) "Use recording" else "Record audio") }
                if (recording) TextButton(
                    enabled = !recordingBusy,
                    onClick = {
                        recorder.cancelRecording()
                        recording = false
                    },
                ) { Text("Discard recording") }
            }
        }
        if (holder.submitting) {
            TextButton(onClick = holder::cancelSubmission) { Text("Cancel upload") }
        } else {
            Button(onClick = { holder.submit(goBack) }, enabled = holder.canSubmit) {
                Text(if (holder.editPostId == null) "Publish" else "Save")
            }
        }
    }
}
