package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.corefeature.data.upload.MediaUploadProgress
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import com.dino.message.corefeature.data.socket.TextSubmission
import com.dino.message.chatfeature.domain.model.ReceiverPublicKey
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
    private val currentLogin: () -> Boolean,
    private val account: String = "",
    val submissions: kotlinx.coroutines.flow.Flow<List<com.dino.message.corefeature.data.socket.PendingSubmission>>? = null,
    private val verifyRecipient: (suspend () -> Resource<ReceiverPublicKey>)?,
    private val cachedRecipient: String? = null,
    private val recordRecipient: (String?) -> Unit = {},
    private val readCache: (suspend (String) -> Page?)? = null,
    private val writeCache: (suspend (String, Page) -> Unit)? = null,
    private val receipts: ConversationReceipts? = null,
    private val gateway: SharedRealtimeGateway? = null,
    private val attachmentStage: ConversationAttachmentStage? = null,
    private val sendMessage: (suspend (String, String, String, ReadableMediaFile?, String?) -> SharedRealtimeGateway.SendResult)? = null,
) : ScopedStateHolder() {
    val pendingPreviews = PendingPreviews()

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
    data class Page(val rows: List<Row>, val nextCursor: String?, val recipientBinding: String? = null)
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
        val recipientVerified: Boolean = false,
        val attachmentName: String? = null,
        val sending: Boolean = false,
        val uploadProgress: Float? = null,
        val sendStatus: String? = null,
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    suspend fun reviewHeld(peer: String, item: com.dino.message.corefeature.data.socket.PendingSubmission) =
        if (disposed || !currentLogin()) null
        else gateway?.reviewHeld(account, peer, item)?.takeIf { !disposed && currentLogin() }

    fun resolveSubmission(item: com.dino.message.corefeature.data.socket.PendingSubmission, cancel: Boolean) {
        scope.launch {
            if (!disposed && currentLogin()) gateway?.resolveSubmission(account, item.queueId, cancel)
        }
    }

    val canSend = sendMessage != null
    private var attachment: ReadableMediaFile? = null
    private var stagedAttachment: StagedAttachment? = null
    // Pin the first verified peer for this screen. A refresh must never retarget an open composer.
    private var recipientBinding = TextSubmission.validBinding(cachedRecipient)
    // Revocation must also invalidate the in-memory proof for subsequent offline refreshes.
    private var offlineRecipient = recipientBinding
    private fun revokeRecipient() {
        offlineRecipient = null
        recordRecipient(null)
        mutableState.update { it.copy(rows = emptyList(), cursor = null, showingCachedHistory = false,
            delivery = emptyMap(), recipientVerified = false, sendStatus = "Cannot verify this conversation. Refresh or reopen it.") }
    }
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
            if (disposed || !currentLogin()) {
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

    internal fun composerActive() = !disposed && currentLogin()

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
        if (disposed || !currentLogin()) return
        val binding = if (pending == null) recipientBinding else pending.recipientBinding
        if (verifyRecipient != null && (!state.value.recipientVerified || binding == null || binding != recipientBinding)) {
            mutableState.update { it.copy(sendStatus = "Cannot verify the original recipient. Nothing was sent.") }
            return
        }
        val id = pending?.id ?: Uuid.random().toString()
        mutableState.update { it.copy(sending = true, sendStatus = null, uploadProgress = null) }
        sendJob = com.dino.message.corefeature.data.upload.AttachmentAdmission.start {
            try {
                val staged = file != null && attachmentStage != null
                if (pending == null && file != null && attachmentStage != null) {
                    attachmentStage.save(id, text, file, publicKey, binding)
                    if (!currentLogin()) return@start
                    if (!disposed) {
                        stagedAttachment = StagedAttachment(id, text, file, binding)
                        mutableState.update { it.copy(pendingAttachment = true) }
                        onAccepted()
                    }
                }
                if (staged && !disposed && !state.value.connected) {
                    mutableState.update { it.copy(sendStatus = "Attachment saved for retry when connected.") }
                    return@start
                }
                val result = withContext(MediaUploadProgress { progress ->
                    mutableState.update { it.copy(uploadProgress = progress) }
                }) { operation(id, text, publicKey, file, binding) }
                if (!currentLogin()) return@start
                val accepted = result in listOf(
                    SharedRealtimeGateway.SendResult.QUEUED, SharedRealtimeGateway.SendResult.SENT,
                    SharedRealtimeGateway.SendResult.ALREADY_QUEUED,
                )
                if (accepted && staged) runSafely { attachmentStage?.remove(id) }
                if (disposed || !currentLogin()) return@start
                if (accepted) {
                    submissions?.let { pendingPreviews.track(scope, it, id, text) }
                    stagedAttachment = null
                    releaseAttachment()
                    if (file == null || attachmentStage == null) onAccepted()
                }
                mutableState.update {
                    it.copy(
                        pendingAttachment = stagedAttachment != null,
                        sendStatus = if (accepted) null else "Could not queue message. Try again.",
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
        if (disposed || !currentLogin()) return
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
                suspend fun active(): Boolean {
                    currentCoroutineContext().ensureActive()
                    return !disposed && currentLogin()
                }
                var offline = false
                suspend fun verify(allowCached: Boolean = false): Boolean {
                    val lookup = verifyRecipient ?: return active()
                    val response = runSafely { lookup() }
                    val peer = TextSubmission.validBinding((response as? Resource.Success)?.data?.recipient_binding)
                    val offlineFailure = response == null || (response is Resource.Success && peer == null) ||
                        (response is Resource.Error &&
                        (response.httpStatus == null || response.httpStatus in setOf(408, 429) || response.httpStatus >= 500))
                    if (!active()) return false
                    if (offlineFailure && recipientBinding != null && recipientBinding == offlineRecipient) {
                        offline = true
                        mutableState.update { it.copy(recipientVerified = true) }
                        // A failed post-fetch check must never authorize the new page.
                        return allowCached
                    }
                    if (peer == null || (recipientBinding != null && recipientBinding != peer)) {
                        if (!offlineFailure) revokeRecipient()
                        else mutableState.update { it.copy(recipientVerified = false,
                            sendStatus = "Cannot verify this conversation. Refresh or reopen it.") }
                        return false
                    }
                    offlineRecipient = peer
                    recordRecipient(peer)
                    recipientBinding = peer
                    mutableState.update { it.copy(recipientVerified = true) }
                    return true
                }
                if (!verify(allowCached = restore)) return@launch
                val suffix = recipientBinding?.let { ":recipient:$it" }.orEmpty()
                var key: RsaPrivateKey? = null
                suspend fun display(rows: List<Row>): List<DisplayRow> {
                    if (privateKey != null && key == null) {
                        key = runSafely { crypto.decodePrivateKey(privateKey) }
                    }
                    return rows.map { row -> DisplayRow(row, decode(row, key)) }
                }

                if (restore && readCache != null) {
                    val cached = runSafely { readCache.invoke(suffix) }
                    if (cached != null && cached.rows.isNotEmpty()) {
                        val rows = display(cached.rows)
                        if (!active()) return@launch
                        mutableState.update {
                            it.copy(rows = rows, cursor = cached.nextCursor, showingCachedHistory = true)
                        }
                    }
                }
                if (offline || !active()) return@launch
                val result = fetch(previous.cursor.takeIf { older })
                if (!active()) return@launch
                when (result) {
                    is Resource.Success -> {
                        if (verifyRecipient != null && result.data.recipientBinding != null &&
                            result.data.recipientBinding != recipientBinding) {
                            revokeRecipient()
                            return@launch
                        }
                        // Only cache a page bracketed by the same verified identity.
                        if (!verify()) return@launch
                        val rows = display(result.data.rows)
                        if (!active()) return@launch
                        val merged = (if (older) rows + previous.rows else rows).distinctBy { it.row.id ?: it.row }
                        val nextCursor = result.data.nextCursor
                        mutableState.update {
                            it.copy(rows = merged, cursor = nextCursor, showingCachedHistory = false)
                        }
                        if (writeCache != null) runSafely {
                            writeCache.invoke(suffix, Page(merged.map { it.row }, nextCursor))
                        }
                    }
                    is Resource.Error -> {
                        if (verifyRecipient != null && result.httpStatus in setOf(401, 403, 404)) revokeRecipient()
                        mutableState.update { it.copy(error = result.message) }
                    }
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
