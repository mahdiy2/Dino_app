package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.corefeature.data.upload.MediaUploadProgress
import kotlinx.coroutines.withContext
import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import com.dino.message.chatfeature.domain.model.MessageReaction
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.crypto.RsaPrivateKey
import com.dino.message.corefeature.domain.model.StringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.util.UIEvent
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

internal class ConversationHistoryStateHolder(
    private val fetch: suspend (String?) -> Resource<Page>,
    private val crypto: MessageCrypto,
    private val events: UiEventBus,
    private val readCache: (suspend () -> Page?)? = null,
    private val writeCache: (suspend (Page) -> Unit)? = null,
    private val receipts: ConversationReceipts? = null,
    private val gateway: SharedRealtimeGateway? = null,
    private val attachmentStage: ConversationAttachmentStage? = null,
    private val sendMessage: (suspend (String, String, String, ReadableMediaFile?) -> SharedRealtimeGateway.SendResult)? = null,
) : ScopedStateHolder() {
    @Serializable
    data class Row(
        val id: String?,
        val sender: String,
        val timestamp: String,
        val body: String?,
        val encryptedKey: String?,
        val plaintext: Boolean,
        val attachment: MessageAttachment?,
        val type: String = "text",
        val reactions: List<MessageReaction> = emptyList(),
    )

    @Serializable
    data class Page(val rows: List<Row>, val nextCursor: String?)
    data class DisplayRow(val row: Row, val text: String?)
    data class State(
        val rows: List<DisplayRow> = emptyList(),
        val cursor: String? = null,
        val loading: Boolean = false,
        val error: StringResourceContent? = null,
        val showingCachedHistory: Boolean = false,
        val pickingAttachment: Boolean = false,
        val connected: Boolean = false,
        val delivery: Map<String, MessageDeliveryStatus> = emptyMap(),
        val pendingAttachment: Boolean = false,
        val attachmentName: String? = null,
        val sending: Boolean = false,
        val uploadProgress: Float? = null,
        val sendStatus: String? = null,
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    val canSend = sendMessage != null
    private var attachment: ReadableMediaFile? = null
    private var stagedAttachment: StagedAttachment? = null
    private var disposed = false
    private var historyLoad: Job? = null
    private var historyKey: String? = null
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val messageChanges = changes.asSharedFlow()

    @OptIn(ExperimentalUuidApi::class)
    suspend fun observeMessages(route: AppRoute.Screen) {
        val connection = gateway ?: return
        val owner = Uuid.random().toString()
        val events = if (route is AppRoute.GroupChat) {
            listOf("new_group_message", "group_message_sent", "pending_group_messages")
        } else {
            listOf("new_message", "message_sent", "pending_messages")
        }
        try {
            for (event in events) {
                connection.registerListener(owner, event) { changes.tryEmit(Unit) }
            }
            receipts?.events?.forEach { event ->
                connection.registerListener(owner, event) { arguments ->
                    val (status, ids) = receipts.decode(event, arguments.firstOrNull())
                        ?: return@registerListener
                    mutableState.update { current ->
                        val updates = ids.filter { current.delivery[it] != MessageDeliveryStatus.SEEN }
                        current.copy(delivery = current.delivery + updates.associateWith { status })
                    }
                }
            }
            connection.connectionState.collect { state ->
                val connected = state == SharedRealtimeGateway.State.CONNECTED
                if (!connected) receipts?.resetConnection()
                mutableState.update { it.copy(connected = connected) }
                if (connected) {
                    if (route is AppRoute.GroupChat) {
                        connection.send("join_group", kotlinx.serialization.json.buildJsonObject {
                            put("group_id", kotlinx.serialization.json.JsonPrimitive(route.groupId))
                        })
                    }
                    changes.tryEmit(Unit)
                }
            }
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                connection.unregisterOwner(owner)
            }
        }
    }

    suspend fun synchronizeReceipts(visibleIds: Set<String>, readable: Boolean) {
        if (!state.value.connected || visibleIds.isEmpty()) return
        receipts?.synchronize(state.value.rows.map { it.row }.filter { it.id in visibleIds }, readable)
    }

    fun pickAttachment(picker: UploadMediaPicker, category: UploadMediaCategory) {
        if (disposed || state.value.sending || state.value.pickingAttachment || state.value.pendingAttachment) return
        mutableState.update { it.copy(pickingAttachment = true, sendStatus = null) }
        picker.pick(setOf(category)) { result ->
            result.onSuccess { picked ->
                if (disposed) picked?.release()
                else if (picked != null) {
                    releaseAttachment()
                    attachment = picked
                    mutableState.update { it.copy(attachmentName = picked.handle.displayName) }
                }
            }.onFailure {
                if (!disposed) mutableState.update { it.copy(sendStatus = "Could not open the attachment.") }
            }
            if (!disposed) mutableState.update { it.copy(pickingAttachment = false) }
        }
    }

    fun removeAttachment() {
        if (state.value.sending) return
        val staged = stagedAttachment
        if (staged == null) {
            releaseAttachment()
            return
        }
        mutableState.update { it.copy(sending = true) }
        scope.launch {
            try {
                if (runSafely { attachmentStage?.remove(staged.id); true } == true) {
                    stagedAttachment = null
                    releaseAttachment()
                    mutableState.update { it.copy(pendingAttachment = false, sendStatus = null) }
                } else {
                    mutableState.update { it.copy(sendStatus = "Could not remove the queued attachment.") }
                }
            } finally {
                mutableState.update { it.copy(sending = false) }
            }
        }
    }

    private fun releaseAttachment() {
        attachment?.release()
        attachment = null
        mutableState.update { it.copy(attachmentName = null) }
    }

    suspend fun restoreAttachment(privateKey: String) {
        val storage = attachmentStage ?: return
        if (disposed || state.value.sending || state.value.pickingAttachment || attachment != null) return
        mutableState.update { it.copy(pickingAttachment = true) }
        try {
            val saved = runSafely { storage.restore(privateKey) } ?: return
            if (disposed) {
                saved.file.release()
                return
            }
            stagedAttachment = saved
            attachment = saved.file
            mutableState.update {
                it.copy(pendingAttachment = true, attachmentName = saved.file.handle.displayName)
            }
        } finally {
            mutableState.update { it.copy(pickingAttachment = false) }
        }
    }

    private var sendJob: Job? = null

    fun cancelAttachmentUpload() {
        if (attachment != null) sendJob?.cancel()
    }

    @OptIn(ExperimentalUuidApi::class)
    fun send(body: String, publicKey: String, onAccepted: () -> Unit) {
        val operation = sendMessage ?: return
        val pending = stagedAttachment
        val text = pending?.caption ?: body.trim()
        val file = attachment
        if ((text.isEmpty() && file == null) || state.value.sending || state.value.pickingAttachment) return
        val id = pending?.id ?: Uuid.random().toString()
        mutableState.update { it.copy(sending = true, sendStatus = null, uploadProgress = null) }
        sendJob = scope.launch {
            try {
                if (pending == null && file != null && attachmentStage != null) {
                    attachmentStage.save(id, text, file, publicKey)
                    stagedAttachment = StagedAttachment(id, text, file)
                    mutableState.update { it.copy(pendingAttachment = true) }
                    onAccepted()
                }
                if (stagedAttachment != null && !state.value.connected) {
                    mutableState.update { it.copy(sendStatus = "Attachment saved for retry when connected.") }
                    return@launch
                }
                val result = withContext(MediaUploadProgress { progress ->
                    mutableState.update { it.copy(uploadProgress = progress) }
                }) { operation(id, text, publicKey, file) }
                val accepted = result in listOf(
                    SharedRealtimeGateway.SendResult.QUEUED, SharedRealtimeGateway.SendResult.SENT,
                    SharedRealtimeGateway.SendResult.ALREADY_QUEUED,
                )
                if (accepted) {
                    if (stagedAttachment != null) runSafely { attachmentStage?.remove(id) }
                    stagedAttachment = null
                    releaseAttachment()
                    onAccepted()
                }
                mutableState.update {
                    it.copy(
                        pendingAttachment = stagedAttachment != null,
                        sendStatus = if (accepted) "Message queued for delivery." else "Could not queue message. Try again.",
                    )
                }
            } catch (cancelled: CancellationException) {
                if (!disposed && file != null) mutableState.update {
                    it.copy(sendStatus = "Upload canceled. Send again to retry.")
                }
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(sendStatus = "Could not send the message. Check the connection and try again.") }
            } finally {
                mutableState.update { it.copy(sending = false) }
            }
        }
    }

    suspend fun refreshFromRealtime(privateKey: String?) {
        state.first { !it.loading }
        load(privateKey)
    }

    override fun clear() {
        disposed = true
        super.clear()
        historyKey = null
        historyLoad = null
        stagedAttachment = null
        val file = attachment
        attachment = null
        val job = sendJob
        if (job == null) file?.release()
        else job.invokeOnCompletion { file?.release() }
        mutableState.value = State()
    }

    fun load(privateKey: String?, older: Boolean = false, restore: Boolean = false) {
        val previous = state.value
        val keyChanged = historyKey != privateKey
        if ((previous.loading && !keyChanged) || (older && previous.cursor == null)) return
        historyKey = privateKey
        historyLoad?.cancel()
        mutableState.value = previous.copy(
            loading = true, error = null,
            rows = if (keyChanged && privateKey == null) emptyList() else previous.rows,
        )
        historyLoad = scope.launch {
            try {
                var key: RsaPrivateKey? = null
                suspend fun display(rows: List<Row>): List<DisplayRow> {
                    if (privateKey != null && key == null) {
                        key = runSafely { crypto.decodePrivateKey(privateKey) }
                    }
                    return rows.map { row -> DisplayRow(row, decode(row, key)) }
                }

                if (restore && readCache != null) {
                    val cached = runSafely { readCache.invoke() }
                    if (cached != null && cached.rows.isNotEmpty()) {
                        val rows = display(cached.rows)
                        mutableState.update {
                            it.copy(rows = rows, cursor = cached.nextCursor, showingCachedHistory = true)
                        }
                    }
                }
                when (val result = fetch(previous.cursor.takeIf { older })) {
                    is Resource.Success -> {
                        val rows = display(result.data.rows)
                        val merged = (if (older) rows + previous.rows else rows).distinctBy { it.row.id ?: it.row }
                        val nextCursor = result.data.nextCursor
                        mutableState.update {
                            it.copy(rows = merged, cursor = nextCursor, showingCachedHistory = false)
                        }
                        if (writeCache != null) runSafely {
                            writeCache.invoke(Page(merged.map { it.row }, nextCursor))
                        }
                    }
                    is Resource.Error -> mutableState.update { it.copy(error = result.message) }
                    is Resource.Loading -> Unit
                }
            } finally {
                if (currentCoroutineContext().isActive) {
                    mutableState.update { it.copy(loading = false) }
                }
            }
        }
    }

    private suspend fun decode(row: Row, key: RsaPrivateKey?): String? {
        val body = row.body?.takeIf { it.isNotBlank() } ?: return null
        if (row.plaintext) return body
        val wrappedKey = row.encryptedKey?.takeIf { it.isNotBlank() }
        if (key == null || wrappedKey == null) return "Encrypted message"
        return try {
            crypto.decryptMessage(body, wrappedKey, key)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Browser cryptography can throw a JavaScript error for a rejected ciphertext.
            "Unable to decrypt message"
        }
    }

    private suspend fun <T> runSafely(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun open(route: AppRoute.Screen) {
        scope.launch { events.mutableUIEventFlow.emit(UIEvent.Navigate(route)) }
    }
}
