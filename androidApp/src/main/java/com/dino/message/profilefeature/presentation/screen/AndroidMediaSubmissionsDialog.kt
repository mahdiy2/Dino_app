package com.dino.message.profilefeature.presentation.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.dino.message.corefeature.data.upload.AndroidMediaOutbox
import com.dino.message.corefeature.domain.model.StringResourceContent
import com.dino.message.corefeature.domain.resource.StringResolver
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.koin.compose.koinInject

@Composable
internal fun AndroidMediaSubmissionsDialog(onDismiss: () -> Unit) {
    val outbox: AndroidMediaOutbox = koinInject()
    val resolver: StringResolver = koinInject()
    val login = remember(outbox) { outbox.controlLogin() }
    val entries = remember(outbox) { outbox.observeCurrentSubmissions() }.collectAsState(emptyList()).value
    val progress by outbox.progress.collectAsState()
    val scope = rememberCoroutineScope()
    val rows = remember(entries, resolver) {
        entries.map { row ->
            MediaSubmissionEntry(
                row.id, row.destination, row.state,
                row.failure?.let { failure ->
                    runCatching { Json.decodeFromString<StringResourceContent>(failure).resolveWith(resolver) }
                        .getOrNull()
                },
                uploaded = row.result != null && row.destination.endsWith("chat"),
            )
        }
    }
    // A confirmation belongs to the displayed snapshot, even if an operation ID is reused.
    key(entries) {
        MediaSubmissionsDialog(
            rows, progress,
            onRetry = { id -> entries.firstOrNull { it.id == id }?.let { row ->
                scope.launch { outbox.retry(row, login) }
            } },
            onRemove = { id -> entries.firstOrNull { it.id == id }?.let { row ->
                scope.launch { outbox.remove(row, login) }
            } },
            onDismiss = onDismiss,
        )
    }
}
