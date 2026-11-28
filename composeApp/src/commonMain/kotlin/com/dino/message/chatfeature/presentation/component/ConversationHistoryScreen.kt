package com.dino.message.chatfeature.presentation.component

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.resource.asComposeString
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder

@Composable
internal fun ConversationHistoryScreen(
    route: AppRoute.Screen,
    title: String,
    username: String,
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

    val listState = rememberLazyListState()
    LaunchedEffect(holder, state.connected, privateKey != null) {
        if (!state.connected) return@LaunchedEffect
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull {
                (it.key as? String)?.takeIf { key -> key.startsWith("message:") }?.removePrefix("message:")
            }.toSet()
        }.collect { ids ->
            holder.synchronizeReceipts(ids, privateKey != null || (route as? AppRoute.GroupChat)?.isPublicRoom == true)
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), state = listState) {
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
        itemsIndexed(state.rows, key = { index, message -> message.row.id?.let { "message:$it" } ?: "local:$index" }) { _, message ->
            Text("@${message.row.sender}", style = MaterialTheme.typography.labelMedium)
            val attachment = message.row.attachment
            val url = attachment?.url
            val sent = message.row.sender == username
            val openAttachment: (() -> Unit)? = when {
                attachment == null || url == null -> null
                attachment.type == "image" -> ({ preview = attachment })
                attachment.type == "video" &&
                    (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)) ->
                    ({ uriHandler.openUri(url) })
                else -> null
            }
            ChatContainer(
                text = message.text.orEmpty(),
                sent = sent,
                messageType = attachment?.type ?: "text",
                attachmentType = attachment?.type,
                attachmentUrl = url,
                attachmentMimeType = attachment?.mimeType,
                attachmentFileName = attachment?.fileName,
                deliveryStatus = if (sent) state.delivery[message.row.id] ?: MessageDeliveryStatus.SENT else null,
                onAttachmentClick = openAttachment,
                onPostShareClick = { postId -> holder.open(AppRoute.SharedPostDetails(postId)) },
            )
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
                state.attachmentName?.let { name ->
                    Text(name)
                    TextButton(onClick = holder::removeAttachment, enabled = !state.sending) {
                        Text("Remove attachment")
                    }
                }
                ChatScreenBottomAppBar(
                    draftText = draft,
                    onInputTextChanged = { draft = it },
                    onSendClicked = { text -> holder.send(text, publicKey) { draft = "" } },
                    onPickImage = { holder.pickAttachment(picker, UploadMediaCategory.Image) },
                    onPickVideo = { holder.pickAttachment(picker, UploadMediaCategory.Video) },
                    onPickAudio = { holder.pickAttachment(picker, UploadMediaCategory.Audio) },
                    attachmentReady = state.attachmentName != null,
                    showVoiceControl = false,
                    enabled = !state.sending && !state.pickingAttachment,
                )
                state.sendStatus?.let { Text(it) }
            }
        }
    }
    preview?.let { attachment ->
        ChatMediaViewerDialog(attachment.url.orEmpty(), isVideo = false, onDismiss = { preview = null })
    }
}
