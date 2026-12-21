package com.dino.message.chatfeature.presentation.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dino.message.chatfeature.domain.model.MessageEntity
import com.dino.message.chatfeature.domain.util.encodeMessageReactions
import com.dino.message.groupfeature.domain.model.GroupMessageEntity
import com.dino.message.groupfeature.presentation.component.GroupChatSurface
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
    val holder = rememberStateHolder(ConversationHistoryStateHolder::class, route, parameters = listOf(route))
    val state by holder.state.collectAsState()
    var preview by remember(holder) { mutableStateOf<ConversationMediaPreview?>(null) }
    val draft = rememberConversationDraft(holder, route, holder::composerActive)
    LaunchedEffect(holder, privateKey) { holder.load(privateKey, restore = true) }
    LaunchedEffect(holder) { holder.observeMessages(route) }
    LaunchedEffect(holder, privateKey) { holder.messageChanges.collect { holder.refreshFromRealtime(privateKey) } }

    LaunchedEffect(holder, privateKey) {
        if (privateKey != null) holder.restoreAttachment(privateKey)
    }
    LaunchedEffect(holder, state.connected, state.pendingAttachment, state.recipientVerified, publicKey) {
        if ((route !is AppRoute.Chat || state.recipientVerified) && state.connected && state.pendingAttachment && publicKey != null && !state.sending) {
            holder.send("", publicKey) {}
        }
    }

    val listState = rememberLazyListState()
    val idsByKey = remember(state.rows, route) {
        state.rows.mapNotNull { message ->
            message.row.id?.let { id -> (if (route is AppRoute.Chat) "msg:$id" else id) to id }
        }.toMap()
    }
    val currentKeys by rememberUpdatedState(idsByKey)
    LaunchedEffect(holder, state.connected, privateKey != null) {
        if (!state.connected) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { currentKeys[it.key] }.toSet() }
            .collect { ids ->
                holder.synchronizeReceipts(ids, privateKey != null || (route as? AppRoute.GroupChat)?.isPublicRoom == true)
            }
    }

    fun openAttachment(type: String?, url: String?) {
        if (url == null) return
        if (type == "image" || type == "video") {
            preview = ConversationMediaPreview(url, isVideo = type == "video")
        }
    }
    val rows = remember(state.rows) { state.rows.sortedByDescending { it.row.timestamp } }
    val statuses = remember(rows, username, state.delivery) {
        rows.filter { it.row.sender == username }.mapNotNull { it.row.id }
            .associateWith { state.delivery[it] ?: MessageDeliveryStatus.SENT }
    }
    val loadOlder = if (state.cursor == null) null else ({ holder.load(privateKey, older = true) })
    val openPost: (Long) -> Unit = { holder.open(AppRoute.SharedPostDetails(it)) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Row {
            TextButton(onClick = onBack) { Text("Back") }
            if (route is AppRoute.GroupChat) {
                TextButton(
                    onClick = { holder.open(AppRoute.GroupMembers(route.groupId, route.groupName)) },
                    modifier = Modifier.testTag("group_members_${route.groupId}"),
                ) {
                    Text("Members")
                }
            }
            TextButton(onClick = { holder.load(privateKey) }, enabled = !state.loading) { Text("Refresh") }
            if (loadOlder != null) {
                TextButton(onClick = loadOlder, enabled = !state.loading) { Text("Load older messages") }
            }
        }
        if (privateKey == null) unlock()
        if (state.loading) CircularProgressIndicator()
        if (state.showingCachedHistory) Text("Showing saved messages")
        state.error?.let { Text(it.asComposeString(), color = MaterialTheme.colorScheme.error) }
        if (!state.loading && state.error == null && state.rows.isEmpty()) Text("No messages")
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (route) {
                is AppRoute.Chat -> ChatSurface(
                    state = listState,
                    items = remember(rows, route, username) {
                        rows.mapIndexed { index, message ->
                            val row = message.row
                            MessageEntity(
                                id = index + 1, messageId = row.id, chatId = route.chatId,
                                senderOrReceiver = if (row.sender == username) username else route.chatId,
                                content = message.text.orEmpty(), timestamp = row.timestamp, messageType = row.type,
                                attachmentType = row.attachment?.type, attachmentUrl = row.attachment?.url,
                                attachmentMimeType = row.attachment?.mimeType, attachmentFileName = row.attachment?.fileName,
                                reactionsJson = encodeMessageReactions(row.reactions),
                            )
                        }
                    },
                    sender = route.chatId,
                    messageDeliveryStatuses = statuses,
                    onAttachmentClick = { openAttachment(it.attachmentType, it.attachmentUrl) },
                    onPostShareClick = openPost,
                )
                is AppRoute.GroupChat -> GroupChatSurface(
                    state = listState,
                    items = remember(rows, route) {
                        rows.mapIndexed { index, message ->
                            val row = message.row
                            GroupMessageEntity(
                                id = index + 1, messageId = row.id.orEmpty(), groupId = route.groupId,
                                sender = row.sender, content = message.text.orEmpty(), timestamp = row.timestamp,
                                messageType = row.type, attachmentType = row.attachment?.type, attachmentUrl = row.attachment?.url,
                                attachmentMimeType = row.attachment?.mimeType, attachmentFileName = row.attachment?.fileName,
                                reactionsJson = encodeMessageReactions(row.reactions),
                            )
                        }
                    },
                    currentUsername = username,
                    messageDeliveryStatuses = statuses,
                    onAttachmentClick = { openAttachment(it.attachmentType, it.attachmentUrl) },
                    onPostShareClick = openPost,
                )
                else -> Unit
            }
        }
        holder.submissions?.let { submissions ->
            if (route is AppRoute.Chat) SubmissionControls(submissions, holder::resolveSubmission, holder.pendingPreviews.values) {
                holder.reviewHeld(route.chatId, it)
            } else SubmissionControls(submissions, holder::resolveSubmission, holder.pendingPreviews.values)
        }
        if (holder.canSend && publicKey != null) {
            state.attachmentName?.let { name ->
                Text(name)
                if (state.sending) {
                    val progress = state.uploadProgress
                    if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = holder::cancelAttachmentUpload) { Text("Cancel upload") }
                }
                var confirm by remember(holder, state.pendingAttachment) { mutableStateOf(false) }
                TextButton(onClick = {
                    if (state.pendingAttachment) confirm = true else holder.removeAttachment()
                }, enabled = !state.sending) { Text("Remove attachment") }
                if (confirm) ConfirmDiscardSubmission(
                    dismiss = { confirm = false },
                    discard = { confirm = false; holder.removeAttachment() },
                )
            }
            ChatScreenBottomAppBar(
                draftText = draft.text,
                onInputTextChanged = { draft.edit(it) },
                onSendClicked = {
                    draft.submitCurrent { text, accepted -> holder.send(text, publicKey, accepted) }
                },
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
    preview?.let { media ->
        ChatMediaViewerDialog(media.url, isVideo = media.isVideo, onDismiss = { preview = null })
    }
}

private data class ConversationMediaPreview(val url: String, val isVideo: Boolean)
