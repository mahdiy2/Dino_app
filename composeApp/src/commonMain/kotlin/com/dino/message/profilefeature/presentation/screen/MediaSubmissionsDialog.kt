package com.dino.message.profilefeature.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.media_submission_title
import com.dino.message.composeapp.generated.resources.media_submission_empty
import com.dino.message.composeapp.generated.resources.media_submission_private
import com.dino.message.composeapp.generated.resources.media_submission_group
import com.dino.message.composeapp.generated.resources.media_submission_profile
import com.dino.message.composeapp.generated.resources.media_submission_music
import com.dino.message.composeapp.generated.resources.media_submission_story
import com.dino.message.composeapp.generated.resources.media_submission_post
import com.dino.message.composeapp.generated.resources.media_submission_pending
import com.dino.message.composeapp.generated.resources.media_submission_handed_off
import com.dino.message.composeapp.generated.resources.media_submission_complete
import com.dino.message.composeapp.generated.resources.media_submission_failed
import com.dino.message.composeapp.generated.resources.media_submission_retry
import com.dino.message.composeapp.generated.resources.cancel
import com.dino.message.composeapp.generated.resources.media_submission_dismiss
import com.dino.message.composeapp.generated.resources.media_submission_close

data class MediaSubmissionEntry(
    val id: String,
    val destination: String,
    val state: String,
    val failure: String? = null,
)

@Composable
fun MediaSubmissionsDialog(
    entries: List<MediaSubmissionEntry>,
    progress: Map<String, Float?>,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.media_submission_title)) },
        text = {
            if (entries.isEmpty()) {
                Text(stringResource(Res.string.media_submission_empty))
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(entries, key = { it.id }) { row ->
                        val title = when (row.destination) {
                            "Private chat" -> Res.string.media_submission_private
                            "Group chat" -> Res.string.media_submission_group
                            "Profile" -> Res.string.media_submission_profile
                            "Music post" -> Res.string.media_submission_music
                            "Story" -> Res.string.media_submission_story
                            else -> Res.string.media_submission_post
                        }
                        val status = when (row.state) {
                            "pending" -> Res.string.media_submission_pending
                            "complete" -> if (row.destination.endsWith("chat")) {
                                Res.string.media_submission_handed_off
                            } else {
                                Res.string.media_submission_complete
                            }
                            else -> Res.string.media_submission_failed
                        }
                        Column {
                            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(status))
                            if (row.state == "pending" && row.id in progress) {
                                val fraction = progress[row.id]
                                if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                            }
                            row.failure?.let {
                                Text(it)
                            }
                            Row {
                                if (row.state == "retryable") {
                                    TextButton(onClick = { onRetry(row.id) }) {
                                        Text(stringResource(Res.string.media_submission_retry))
                                    }
                                }
                                TextButton(onClick = { onRemove(row.id) }) {
                                    Text(stringResource(
                                        if (row.state == "pending") Res.string.cancel
                                        else Res.string.media_submission_dismiss
                                    ))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.media_submission_close)) }
        },
    )
}
