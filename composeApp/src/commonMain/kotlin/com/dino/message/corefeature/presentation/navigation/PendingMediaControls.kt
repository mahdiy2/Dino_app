package com.dino.message.corefeature.presentation.navigation

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.dino.message.corefeature.data.upload.MediaUploadProgress
import com.dino.message.corefeature.data.upload.PendingFeatureMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PendingMediaControls(features: SignedInFeatures, onCompleted: () -> Unit) {
    val storage = features.pendingMedia ?: return
    val scope = rememberCoroutineScope()
    var pending by remember(storage) { mutableStateOf(emptyMap<PendingFeatureMedia.Slot, String>()) }
    var error by remember(storage) { mutableStateOf<String?>(null) }
    var active by remember(storage) { mutableStateOf<PendingFeatureMedia.Slot?>(null) }
    var progress by remember(storage) { mutableStateOf<Float?>(null) }
    var job by remember(storage) { mutableStateOf<Job?>(null) }

    LaunchedEffect(storage) {
        try {
            pending = PendingFeatureMedia.Slot.entries.mapNotNull { slot ->
                storage.read(slot)?.let { slot to it.id }
            }.toMap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Could not load pending uploads."
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    pending.forEach { (slot, id) ->
        Text("${slot.label} upload pending")
        if (active == slot) {
            val fraction = progress
            if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        }
        Row {
            if (active == slot) {
                TextButton(onClick = { job?.cancel() }) { Text("Cancel retry") }
            } else {
                TextButton(
                    enabled = active == null,
                    onClick = {
                        active = slot
                        error = null
                        progress = null
                        job = scope.launch {
                            try {
                                val entry = storage.read(slot)?.takeIf { it.id == id }
                                if (entry != null) {
                                    error = withContext(MediaUploadProgress { progress = it }) {
                                        features.resumeMedia(entry)
                                    }
                                    if (error == null) {
                                        storage.remove(slot, id)
                                        onCompleted()
                                    }
                                }
                                if (error == null) pending = pending - slot
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                error = "Could not retry the pending upload."
                            } finally {
                                active = null
                            }
                        }
                    },
                ) { Text("Retry upload") }
                TextButton(
                    enabled = active == null,
                    onClick = {
                        active = slot
                        job = scope.launch {
                            try {
                                storage.remove(slot, id)
                                pending = pending - slot
                                error = null
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                error = "Could not discard the pending upload."
                            } finally {
                                active = null
                            }
                        }
                    },
                ) { Text("Discard upload") }
            }
        }
    }
}
