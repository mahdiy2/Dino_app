package com.dino.message.chatfeature.presentation.component

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
) {
    val items by submissions.collectAsState(emptyList())
    val item = items.firstOrNull { it.failure != null } ?: items.firstOrNull() ?: return
    val description = when (item.failure) {
        "delete_not_found" -> "Message unavailable for deletion"
        "delete_forbidden" -> "Deletion not allowed"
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
        if (item.failure != null) TextButton(onClick = { resolve(item, false) }) { Text("Retry") }
        TextButton(onClick = { resolve(item, true) }) { Text(if (item.failure == null) "Stop retrying" else "Dismiss") }
    }
}
