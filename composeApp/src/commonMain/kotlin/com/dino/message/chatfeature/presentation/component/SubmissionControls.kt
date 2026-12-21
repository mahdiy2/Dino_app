package com.dino.message.chatfeature.presentation.component

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.data.socket.PendingSubmission
import kotlinx.coroutines.flow.Flow

@Composable
fun SubmissionControls(
    submissions: Flow<List<PendingSubmission>>,
    resolve: (PendingSubmission, Boolean) -> Unit,
    review: (suspend (PendingSubmission) -> String?)? = null,
) {
    val items by submissions.collectAsState(emptyList())
    val item = items.firstOrNull { it.failure != null } ?: items.firstOrNull() ?: return
    var confirm by remember(submissions, item.queueId, item.failure) { mutableStateOf(false) }
    if (confirm) ConfirmDiscardSubmission(
        dismiss = { confirm = false },
        discard = { confirm = false; resolve(item, true) },
    )
    var reviewing by remember(submissions, item) { mutableStateOf(false) }
    val canReview = review != null && item.failure in setOf("recipient_changed", "recipient_unverified")
    if (reviewing && canReview) {
        var text by remember(submissions, item) { mutableStateOf<String?>(null) }
        var loading by remember(submissions, item) { mutableStateOf(true) }
        LaunchedEffect(submissions, item) {
            text = review?.invoke(item)
            loading = false
        }
        AlertDialog(
            onDismissRequest = { reviewing = false },
            title = { Text("Saved text") },
            text = {
                androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Check the recipient before reusing this text. The original send may have completed.")
                    val body = text
                    if (body != null) SelectionContainer { Text(body, Modifier.padding(top = 12.dp)) }
                    else Text(if (loading) "Opening…" else "No recoverable text with this account and key.")
                }
            },
            confirmButton = { TextButton(onClick = { reviewing = false }) { Text("Close") } },
        )
    }
    val description = when (item.failure) {
        "delete_not_found" -> "Message unavailable for deletion"
        "delete_forbidden" -> "Deletion not allowed"
        "recipient_changed" -> "Recipient account changed. Saved for the original account."
        "recipient_unverified" -> "Recipient unverified. Only a previous send can be confirmed."
        "blocked" -> "Messaging blocked"
        "not_group_member" -> "Group membership required"
        "stale_sender_key" -> "Original messaging key required"
        null -> when {
            items.size > 1 -> "${items.size} changes pending"
            item.clientId.startsWith("private-delete:") || item.clientId.startsWith("group-delete:") -> "Deletion pending"
            else -> "Waiting for confirmation"
        }
        else -> "Message rejected"
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(description, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        if (canReview) TextButton(onClick = { reviewing = true }) { Text("Review") }
        if (item.failure != null) TextButton(onClick = { resolve(item, false) }) { Text("Retry") }
        TextButton(onClick = { confirm = true }) { Text("Discard") }
    }
}

@Composable
internal fun ConfirmDiscardSubmission(dismiss: () -> Unit, discard: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Discard saved operation?") },
        text = { Text("This removes the saved copy from this device. A request already sent may still complete.") },
        confirmButton = { TextButton(onClick = discard) { Text("Discard") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Keep") } },
    )
}
