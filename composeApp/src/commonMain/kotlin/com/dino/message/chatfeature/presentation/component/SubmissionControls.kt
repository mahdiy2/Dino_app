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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.key
import androidx.compose.material3.IconButton
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import kotlinx.coroutines.flow.Flow

@Composable
fun SubmissionControls(
    submissions: Flow<List<PendingSubmission>>,
    resolve: (PendingSubmission, Boolean) -> Unit,
    previews: Map<String, String> = emptyMap(),
    review: (suspend (PendingSubmission) -> String?)? = null,
) {
    val items by submissions.collectAsState(emptyList())
    SubmissionControls(items, resolve, previews, review)
}

internal fun PendingSubmission.isDeletion() =
    clientId.startsWith("private-delete:") || clientId.startsWith("group-delete:")

@Composable
internal fun SubmissionControls(
    items: List<PendingSubmission>,
    resolve: (PendingSubmission, Boolean) -> Unit,
    previews: Map<String, String> = emptyMap(),
    review: (suspend (PendingSubmission) -> String?)? = null,
) {
    if (items.isEmpty()) return
    val pending = items.filter { it.failure == null && !it.isDeletion() }
    if (pending.isNotEmpty()) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState(), reverseScrolling = true)
                .padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.End,
        ) {
            pending.forEach { operation ->
                key(operation.queueId) {
                    var discard by remember { mutableStateOf(false) }
                    val text = previews[operation.clientId]
                    if (text.isNullOrBlank()) {
                        // Restored and media-only submissions may have no safe local preview.
                        IconButton(onClick = { discard = true }) {
                            DeliveryStatusIcon(MessageDeliveryStatus.PENDING)
                        }
                    } else {
                        ChatContainer(
                            text = text, deliveryStatus = MessageDeliveryStatus.PENDING,
                            onClick = { _, _ -> discard = true },
                        )
                    }
                    if (discard) ConfirmDiscardSubmission(
                        dismiss = { discard = false },
                        discard = { discard = false; resolve(operation, true) },
                    )
                }
            }
        }
    }
    val item = items.firstOrNull { it.failure != null } ?: items.firstOrNull { it.isDeletion() } ?: return
    var confirm by remember(item.queueId, item.failure) { mutableStateOf(false) }
    if (confirm) ConfirmDiscardSubmission(
        dismiss = { confirm = false },
        discard = { confirm = false; resolve(item, true) },
    )
    var reviewing by remember(item) { mutableStateOf(false) }
    val canReview = review != null && item.failure in setOf("recipient_changed", "recipient_unverified")
    if (reviewing && canReview) {
        var text by remember(item) { mutableStateOf<String?>(null) }
        var loading by remember(item) { mutableStateOf(true) }
        LaunchedEffect(item) {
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
        null -> "Deletion pending"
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
