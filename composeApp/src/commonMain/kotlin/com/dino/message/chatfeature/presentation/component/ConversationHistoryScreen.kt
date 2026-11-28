package com.dino.message.chatfeature.presentation.component

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.resource.asComposeString
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder

@Composable
internal fun ConversationHistoryScreen(
    route: AppRoute.Screen,
    title: String,
    privateKey: String?,
    publicKey: String?,
    picker: UploadMediaPicker,
    onBack: () -> Unit,
    unlock: @Composable () -> Unit,
) {
    val holder = rememberStateHolder(ConversationHistoryStateHolder::class, route, privateKey, parameters = listOf(route))
    val state by holder.state.collectAsState()
    val uriHandler = LocalUriHandler.current
    var preview by remember(holder) { mutableStateOf<MessageAttachment?>(null) }
    var draft by remember(holder) { mutableStateOf("") }
    LaunchedEffect(holder) { holder.load(privateKey, restore = true) }
    LaunchedEffect(holder) { holder.observeMessages(route) }
    LaunchedEffect(holder) { holder.messageChanges.collect { holder.refreshFromRealtime(privateKey) } }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
        item {
            TextButton(onClick = onBack) { Text("Back") }
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (route is AppRoute.GroupChat) {
                TextButton(onClick = { holder.open(AppRoute.GroupMembers(route.groupId, route.groupName)) }) {
                    Text("Members")
                }
            }
            if (privateKey == null) unlock()
            TextButton(onClick = { holder.load(privateKey) }, enabled = !state.loading) { Text("Refresh") }
            if (state.loading) CircularProgressIndicator()
            if (state.showingCachedHistory) Text("Showing saved messages")
            state.error?.let { Text(it.asComposeString(), color = MaterialTheme.colorScheme.error) }
            if (!state.loading && state.error == null && state.rows.isEmpty()) Text("No messages")
        }
        items(state.rows) { message ->
            Text("@${message.row.sender}", style = MaterialTheme.typography.labelMedium)
            message.text?.let { Text(it) }
            message.row.attachment?.let { attachment ->
                val url = attachment.url
                if (url != null && attachment.type == "image") {
                    TextButton(onClick = { preview = attachment }) { Text("View image") }
                } else if (url != null && attachment.type in setOf("voice", "video") &&
                    (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true))
                ) {
                    TextButton(onClick = { uriHandler.openUri(url) }) { Text(if (attachment.type == "voice") "Open audio" else "Open video") }
                }
            }
        }
        if (state.cursor != null) {
            item {
                TextButton(onClick = { holder.load(privateKey, older = true) }, enabled = !state.loading) {
                    Text("Load older messages")
                }
            }
        }
        if (holder.canSend && publicKey != null) {
            item {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.sending,
                    label = { Text("Message") },
                )
                TextButton(
                    onClick = { holder.pickAttachment(picker) },
                    enabled = !state.sending && !state.pickingAttachment,
                ) { Text("Attach file") }
                state.attachmentName?.let { name ->
                    Text(name)
                    TextButton(onClick = holder::removeAttachment, enabled = !state.sending) {
                        Text("Remove attachment")
                    }
                }
                TextButton(
                    onClick = { holder.send(draft, publicKey) { draft = "" } },
                    enabled = !state.sending && !state.pickingAttachment && (draft.isNotBlank() || state.attachmentName != null),
                ) { Text("Send") }
                state.sendStatus?.let { Text(it) }
            }
        }
    }
    preview?.let { attachment ->
        ChatMediaViewerDialog(attachment.url.orEmpty(), isVideo = false, onDismiss = { preview = null })
    }
}
