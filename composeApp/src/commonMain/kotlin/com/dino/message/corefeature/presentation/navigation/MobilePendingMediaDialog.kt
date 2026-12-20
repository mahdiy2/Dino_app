package com.dino.message.corefeature.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.corefeature.data.upload.MediaUploadProgress
import com.dino.message.corefeature.data.upload.PendingFeatureMedia
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.profilefeature.presentation.screen.MediaSubmissionEntry
import com.dino.message.profilefeature.presentation.screen.MediaSubmissionsDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MobilePendingMediaDialog(features: SignedInFeatures, onDismiss: () -> Unit) {
    val storage = requireNotNull(features.pendingMedia) { "Mobile upload recovery requires staging storage" }
    val uiEffect = LocalPlatformUiEffect.current
    val scope = rememberCoroutineScope()
    val rows = remember(storage) { mutableStateMapOf<String, MediaSubmissionEntry>() }
    val slots = remember(storage) { mutableMapOf<String, PendingFeatureMedia.Slot>() }
    val operations = remember(storage) { mutableMapOf<String, Job>() }
    val progress = remember(storage) { mutableStateMapOf<String, Float?>() }
    var removing by remember(storage) { mutableStateOf<String?>(null) }

    LaunchedEffect(storage) {
        try {
            for (slot in PendingFeatureMedia.Slot.entries) {
                for (id in storage.listIds(slot)) {
                    val entry = storage.read(slot, id) ?: continue
                    slots[id] = slot
                    val destination = if ((entry.submission.command as? MediaSubmissionCommand.Post)?.music == true) {
                        "Music post"
                    } else slot.label
                    rows[id] = MediaSubmissionEntry(id, destination, "retryable",
                        uploaded = storage.uploaded(slot, id) != null)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            uiEffect.showToast("Could not load media submissions.")
        }
    }

    MediaSubmissionsDialog(
        entries = rows.values.sortedBy { it.destination },
        progress = progress,
        onRetry = retry@{ id ->
            val slot = slots[id] ?: return@retry
            val row = rows[id] ?: return@retry
            if (row.state != "retryable" || removing != null) return@retry
            rows[id] = row.copy(state = "pending", failure = null)
            progress[id] = null
            operations[id] = scope.launch {
                try {
                    val error = withContext(MediaUploadProgress { progress[id] = it }) {
                        features.retryMedia(slot, id)
                    }
                    if (error == null) {
                        rows[id] = row.copy(state = "complete", failure = null)
                    } else {
                        rows[id] = row.copy(state = "retryable", failure = error)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    rows[id] = row.copy(state = "retryable", failure = "Could not retry the upload.")
                } finally {
                    progress.remove(id)
                    operations.remove(id)
                }
            }
        },
        onRemove = remove@{ id ->
            val slot = slots[id] ?: return@remove
            if (removing != null) return@remove
            removing = id
            scope.launch {
                try {
                    operations[id]?.cancelAndJoin()
                    features.discardMedia(slot, id)
                    rows.remove(id)
                    slots.remove(id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    rows[id]?.let { row -> rows[id] = row.copy(state = "retryable", failure = "Could not remove the upload.") }
                } finally {
                    removing = null
                }
            }
        },
        onDismiss = onDismiss,
    )
}
