package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.composeunstyled.UnstyledProgress
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.ui.dino.*
import org.jetbrains.compose.resources.stringResource

data class MediaSubmissionEntry(
    val id: String,
    val destination: String,
    val state: String,
    val failure: String? = null,
    val uploaded: Boolean = false,
)

@Composable
fun MediaSubmissionsDialog(
    entries: List<MediaSubmissionEntry>,
    progress: Map<String, Float?>,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var discard by remember { mutableStateOf<MediaSubmissionEntry?>(null) }
    entries.firstOrNull { it == discard }?.let { target ->
        AlertDialog(
            onDismissRequest = { discard = null },
            title = { Text(stringResource(Res.string.media_submission_confirm_title)) },
            text = { Text(stringResource(Res.string.media_submission_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    discard = null
                    onRemove(target.id)
                }) { Text(stringResource(Res.string.media_submission_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { discard = null }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
    DinoSettingsSheet(
        title = stringResource(Res.string.media_submission_title),
        closeLabel = stringResource(Res.string.media_submission_close),
        onDismiss = onDismiss,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (entries.isEmpty()) {
                item("empty") { DinoStatus(stringResource(Res.string.media_submission_empty)) }
            }
            itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
                DinoGroupedItem(index == 0, index == entries.lastIndex) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        MediaSubmissionRow(
                            entry = entry,
                            hasProgress = entry.state == "pending" && entry.id in progress,
                            progress = progress[entry.id],
                            onRetry = { onRetry(entry.id) },
                            onRemove = {
                                if (entry.state == "complete") onRemove(entry.id) else discard = entry
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaSubmissionRow(
    entry: MediaSubmissionEntry,
    hasProgress: Boolean,
    progress: Float?,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val title = when (entry.destination) {
        "Private chat" -> Res.string.media_submission_private
        "Group chat" -> Res.string.media_submission_group
        "Profile" -> Res.string.media_submission_profile
        "Music post" -> Res.string.media_submission_music
        "Story" -> Res.string.media_submission_story
        else -> Res.string.media_submission_post
    }
    val status = when (entry.state) {
        "pending" -> if (entry.uploaded) Res.string.media_submission_waiting_send
            else Res.string.media_submission_pending
        "complete" -> if (entry.destination.endsWith("chat")) Res.string.media_submission_handed_off
            else Res.string.media_submission_complete
        else -> if (entry.uploaded) Res.string.media_submission_waiting_send
            else Res.string.media_submission_failed
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DinoText(stringResource(title), style = DinoTextStyle.Label)
        DinoStatus(stringResource(status))
        if (hasProgress) {
            if (progress == null) {
                DinoProgress(Modifier.size(18.dp))
            } else {
                val fraction = progress.coerceIn(0f, 1f)
                UnstyledProgress(
                    progress = fraction,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(dinoSettings.divider),
                ) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(dinoSettings.accent))
                }
            }
        }
        entry.failure?.let { DinoStatus(it, error = true) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (entry.state == "retryable") {
                DinoButton(stringResource(Res.string.media_submission_retry), onRetry)
            }
            DinoButton(
                stringResource(if (entry.state == "complete") Res.string.media_submission_dismiss else Res.string.media_submission_discard),
                onRemove,
            )
        }
    }
}
