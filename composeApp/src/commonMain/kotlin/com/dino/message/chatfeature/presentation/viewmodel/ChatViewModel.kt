@file:OptIn(kotlin.time.ExperimentalTime::class, kotlin.uuid.ExperimentalUuidApi::class)

package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.corefeature.data.upload.AttachmentAdmission
import com.dino.message.corefeature.domain.session.visibleWhileLoggedIn
import kotlinx.coroutines.flow.stateIn
import com.dino.message.chatfeature.data.remote.dto.PrivateHistoryMessageDto
import com.dino.message.chatfeature.data.remote.dto.toDomain
import com.dino.message.corefeature.data.socket.projectInbox

import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.corefeature.data.upload.MediaSubmissionOutbox
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.chatfeature.data.socket.toSocketAttachment
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import androidx.compose.runtime.mutableStateOf
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import com.dino.message.chatfeature.domain.model.MessageEntity
import com.dino.message.chatfeature.domain.model.MessageReaction
import com.dino.message.chatfeature.domain.usecase.ClearMessageFromDBUseCase
import com.dino.message.chatfeature.domain.usecase.GetMessageFromDBUseCase
import com.dino.message.chatfeature.domain.usecase.GetReceiverPublicKeyUseCase
import com.dino.message.chatfeature.domain.usecase.SaveMessageInDbUseCase
import com.dino.message.chatfeature.domain.usecase.UploadAttachmentUseCase
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.crypto.RsaPublicKey
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.notification.AppNotificationController
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.profilefeature.domain.usecase.FollowUserUseCase
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.session.ActiveChatState
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.data.socket.SocketRetryPolicy
import com.dino.message.corefeature.domain.socket.RealtimeSocketEvents
import com.dino.message.corefeature.domain.socket.RealtimeSocketGateway
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.corefeature.domain.util.LocalHistoryPaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.dino.message.corefeature.domain.socket.RealtimeSocketPayloadReader
import com.dino.message.chatfeature.domain.audio.MessageSoundPlayer
import com.dino.message.chatfeature.domain.model.PrivateHistoryMessage
import com.dino.message.chatfeature.presentation.component.PlatformAudioRecorder
import com.dino.message.chatfeature.presentation.component.PlatformAudioRecorderFactory
import kotlin.uuid.Uuid
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.Duration.Companion.milliseconds
import io.ktor.http.Url
import io.ktor.http.encodedPath
import io.ktor.http.decodeURLPart
import com.dino.message.chatfeature.domain.util.MessageDeduplicator
import com.dino.message.chatfeature.domain.util.decodeMessageReactions
import com.dino.message.chatfeature.domain.util.encodeMessageReactions
import com.dino.message.chatfeature.data.socket.parseMessageReactionsFromPayload
import com.dino.message.chatfeature.data.socket.optString
import com.dino.message.chatfeature.data.socket.optInt
import com.dino.message.chatfeature.data.socket.optLong
import com.dino.message.chatfeature.data.socket.optBoolean
import com.dino.message.chatfeature.data.socket.optJsonObject
import com.dino.message.chatfeature.data.socket.optJsonArray
import com.dino.message.chatfeature.domain.repository.ChatRepository
import com.dino.message.threadfeature.domain.usecase.IsTrackInPlaylistUseCase
import com.dino.message.corefeature.presentation.navigation.AppRoute

class ChatViewModel constructor(
    uiEventBus: UiEventBus,
    private val spref: AuthSessionStore,
    private val getReceiverPublicKeyUseCase: GetReceiverPublicKeyUseCase,
    private val getMessageFromDBUseCase: GetMessageFromDBUseCase,
    private val saveMessageInDbUseCase: SaveMessageInDbUseCase,
    private val clearMessageFromDBUseCase: ClearMessageFromDBUseCase,
    private val mediaOutbox: MediaSubmissionOutbox,
    private val payloadReader: RealtimeSocketPayloadReader,
    private val uploadAttachmentUseCase: UploadAttachmentUseCase,
    private val followUserUseCase: FollowUserUseCase,
    private val chatRepository: ChatRepository,
    private val isTrackInPlaylistUseCase: IsTrackInPlaylistUseCase,
    appSocketManager: RealtimeSocketGateway,
    private val appNotificationController: AppNotificationController,
    private val stringResolver: StringResolver,
    private val appLogger: AppLogger,
    private val activeChatState: ActiveChatState,
    private val audioRecorderFactory: PlatformAudioRecorderFactory,
    private val messageCrypto: MessageCrypto,
    private val deduplicator: MessageDeduplicator,
    private val messageSoundPlayer: MessageSoundPlayer,
    private val chatId: String,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    companion object {
        private const val TAG = "ChatViewModel"
        private const val HISTORY_PAGE_SIZE = 50
        private const val LOCAL_DB_PAGE_SIZE = 100
        private val HISTORY_STALE_AFTER = 2.minutes
        private const val PRIVATE_DECRYPTION_FALLBACK = "This message can’t be opened on this device."
        private const val SENT_MESSAGE_PLACEHOLDER = "Sent message"
    }

    private data class PendingSentResolution(
        val clientMessageId: String,
        val message: MessageEntity,
    )

    private var recipientBinding: String? = null
    private var keyRequest = 0L
    private var historyWindow: PrivateHistoryWindow? = null
    private val receiverPublicKey = mutableStateOf<String?>(null)
    private var receiverEncryptionPublicKey: RsaPublicKey? = null

    private val login = spref.loginIdentity()
    private val partition = spref.messagingAccount().orEmpty()
    internal fun composerActive() = currentPartition() == partition
    private fun currentPartition() = spref.messagingAccount()?.takeIf { login === spref.loginIdentity() }
    private val appSocketManager = com.dino.message.corefeature.domain.socket.ConversationGateway(appSocketManager) {
        currentPartition() == partition
    }
    val submissions by lazy {
        spref.visibleWhileLoggedIn(login, partition, appSocketManager.submissions(partition, "private:$chatId"))
    }

    suspend fun reviewHeld(item: com.dino.message.corefeature.data.socket.PendingSubmission) =
        appSocketManager.reviewHeld(partition, chatId, item)

    fun resolveSubmission(item: com.dino.message.corefeature.data.socket.PendingSubmission, cancel: Boolean) {
        viewModelScope.launch {
            if (currentPartition() == partition) appSocketManager.resolveSubmission(partition, item.queueId, cancel)
            if (cancel) {
                consumePendingSentMessage(item.clientId)
                removePendingVisibleMessage(item.clientId)
            }
        }
    }

    private val _messages = MutableStateFlow<List<MessageEntity>>(emptyList())
    val messages: StateFlow<List<MessageEntity>> = spref.visibleWhileLoggedIn(login, partition, _messages)
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

    private val _messageDeliveryStatuses = MutableStateFlow<Map<String, MessageDeliveryStatus>>(emptyMap())
    val messageDeliveryStatuses: StateFlow<Map<String, MessageDeliveryStatus>> = _messageDeliveryStatuses.asStateFlow()

    private val _socketDebugEvents = MutableStateFlow<List<String>>(emptyList())
    val socketDebugEvents: StateFlow<List<String>> = _socketDebugEvents.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _isLoadingOlderHistory = MutableStateFlow(false)
    val isLoadingOlderHistory: StateFlow<Boolean> = _isLoadingOlderHistory.asStateFlow()

    private val _canLoadOlderHistory = MutableStateFlow(false)
    val canLoadOlderHistory: StateFlow<Boolean> = _canLoadOlderHistory.asStateFlow()

    private val _isPeerOnline = MutableStateFlow(false)
    val isPeerOnline: StateFlow<Boolean> = _isPeerOnline.asStateFlow()

    private val _isUploading = MutableStateFlow(false)
    val isUploading: StateFlow<Boolean> = _isUploading.asStateFlow()

    private val _uploadError = MutableStateFlow<String?>(null)
    val uploadError: StateFlow<String?> = _uploadError.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingDurationMs = MutableStateFlow(0L)
    val recordingDurationMs: StateFlow<Long> = _recordingDurationMs.asStateFlow()

    private var voiceRecorder: PlatformAudioRecorder? = null
    private var recordingTimerJob: kotlinx.coroutines.Job? = null

    private val _isPublicKeyLoading = MutableStateFlow(true)
    val isPublicKeyLoading: StateFlow<Boolean> = _isPublicKeyLoading.asStateFlow()

    private val _publicKeyError = MutableStateFlow<String?>(null)
    val publicKeyError: StateFlow<String?> = _publicKeyError.asStateFlow()

    private val _isPublicKeyReady = MutableStateFlow(false)
    val isPublicKeyReady: StateFlow<Boolean> = _isPublicKeyReady.asStateFlow()

    private val _showFollowRequired = MutableStateFlow(false)
    val showFollowRequired: StateFlow<Boolean> = _showFollowRequired.asStateFlow()

    private val _isFollowLoading = MutableStateFlow(false)
    val isFollowLoading: StateFlow<Boolean> = _isFollowLoading.asStateFlow()

    private val _decryptionError = MutableStateFlow<String?>(null)
    val decryptionError: StateFlow<String?> = _decryptionError.asStateFlow()

    private val _socketError = MutableStateFlow<String?>(null)
    val socketError: StateFlow<String?> = _socketError.asStateFlow()

    private val _showBlockedDialog = MutableStateFlow(false)
    val showBlockedDialog: StateFlow<Boolean> = _showBlockedDialog.asStateFlow()

    private val _blockedDialogMessage = MutableStateFlow<String?>(null)
    val blockedDialogMessage: StateFlow<String?> = _blockedDialogMessage.asStateFlow()

    private val _replyingTo = MutableStateFlow<MessageEntity?>(null)
    val replyingTo: StateFlow<MessageEntity?> = _replyingTo.asStateFlow()

    private var getPublicKey = false
    private var isSocketConnecting = false
    private val socketOwner = "ChatViewModel-$chatId-${com.dino.message.corefeature.data.remote.util.CommonUuid.randomUuidString()}"
    private val currentUsername: String = spref.getUsername().orEmpty().ifBlank { "self" }
    private val pendingSentMessagesByClientId = linkedMapOf<String, MessageEntity>()
    private val pendingSentMessageOrder = ArrayDeque<String>()
    private val pendingVisibleMessagesByClientId = linkedMapOf<String, MessageEntity>()
    private var latestDbMessages: List<MessageEntity> = emptyList()
    private val epoch = Instant.fromEpochSeconds(0)
    private var lastPendingMessageTimestamp: Instant = epoch

    private val messagesMutex = Mutex()
    private val historyMutex = Mutex()
    private var privateHistoryCursorInitialized = false
    private var privateHistoryHasMore = false
    private var privateHistoryNextBefore: String? = null
    private var loadedLocalMessageCount = 0
    private var totalLocalMessageCount = 0

    private fun observeInbox() = viewModelScope.launch {
        val projection = appSocketManager.inboxProjection ?: return@launch
        projection.projectInbox(partition, "private:$chatId", ::currentPartition, { loadMessages() }) { row, json ->
            if (row.ciphertext.isEmpty()) {
                chatRepository.deleteMessageByMessageId(row.id)
                clearMessageStatus(row.id)
            } else {
                val snapshot = json.parseToJsonElement(row.ciphertext) as JsonObject
                val history = json.decodeFromJsonElement(PrivateHistoryMessageDto.serializer(), snapshot).toDomain()
                check(history.messageId == row.id)
                val entity = withContext(Dispatchers.Default) { mapHistoryMessageToEntity(history) } ?: return@projectInbox false
                if (currentPartition() != partition || entity.content == PRIVATE_DECRYPTION_FALLBACK || entity.content == SENT_MESSAGE_PLACEHOLDER) return@projectInbox false
                chatRepository.upsertMessagesByMessageId(listOf(entity.copy(peerBinding = snapshot.peerProof())))
                resolvePendingMessagesFromHistory(listOf(history))
                if (entity.senderOrReceiver == currentUsername) {
                    val status = snapshot
                    when {
                        status["read"] == JsonPrimitive(true) -> markMessageAsSeen(row.id)
                        status["delivered"] == JsonPrimitive(true) -> markMessageAsDelivered(row.id)
                        else -> markMessageAsSent(row.id)
                    }
                }
            }
            true
        }
    }

    init {
        recipientBinding = spref.verifiedPeers?.read(partition, chatId)
        recipientBinding?.let {
            historyWindow = PrivateHistoryWindow(it, null, cachedOnly = true)
            loadMessages(resetPaging = true)
        }
        observeInbox()
        prepareEncryptionSession()
        activeChatState.setActiveChat(chatId)
        appNotificationController.clearPrivateChat(chatId)
    }

    private fun pushSocketDebugLog(message: String) {
        val now = Clock.System.now().toString()
        val updated = (_socketDebugEvents.value + "[$now] $message").takeLast(40)
        _socketDebugEvents.value = updated
    }

    private fun prepareEncryptionSession() = viewModelScope.launch {
        pushSocketDebugLog("HTTP get public key")
        val publicKeyLoaded = getReceiverPublicKey()
        if (publicKeyLoaded || (recipientBinding != null && historyWindow != null)) {
            connectSocketIfNeeded()
        }
    }

    private suspend fun getReceiverPublicKey(): Boolean {
        val request = ++keyRequest
        var isPublicKeyLoaded = false

        getReceiverPublicKeyUseCase.execute(chatId).collect { res ->
            if (request != keyRequest || currentPartition() != partition) return@collect
            when (res) {
                is Resource.Success -> {
                    val binding = com.dino.message.corefeature.data.socket.TextSubmission.validBinding(res.data.recipient_binding)
                    if (recipientBinding != null && binding == null) {
                        // An older key endpoint is not proof of account replacement.
                        // Never re-enable a window that was already revoked.
                        if (historyWindow != null) {
                            historyWindow = PrivateHistoryWindow(recipientBinding, null, cachedOnly = true)
                            latestDbMessages = latestDbMessages.filter { it.peerBinding == recipientBinding }
                            refreshVisibleMessages()
                            _socketError.value = "Waiting for recipient verification."
                        } else {
                            _publicKeyError.value = "Cannot verify this conversation. Refresh or reopen it."
                        }
                        receiverPublicKey.value = null
                        receiverEncryptionPublicKey = null
                        _isPublicKeyReady.value = false
                        _isPublicKeyLoading.value = false
                        getPublicKey = false
                        showRefreshing()
                        return@collect
                    }
                    if (recipientBinding != null && binding != recipientBinding) {
                        spref.verifiedPeers?.record(partition, chatId, null)
                        historyWindow = null
                        latestDbMessages = emptyList()
                        _messages.value = emptyList()
                        _replyingTo.value = null
                        _publicKeyError.value = "Recipient account changed. Reopen this chat to verify the recipient."
                        _isPublicKeyReady.value = false
                        _isPublicKeyLoading.value = false
                        getPublicKey = false
                        showRefreshing()
                        return@collect
                    }
                    val publicKey = res.data.public_key
                    if (publicKey.isNullOrBlank()) {
                        appLogger.error(TAG, "getReceiverPublicKey: empty public key")
                        _publicKeyError.value = "Received empty public key"
                        _isPublicKeyLoading.value = false
                        getPublicKey = false
                        showRefreshing()
                        return@collect
                    }
                    val resolvedPublicKey = messageCrypto.decodePublicKeyOrNull(publicKey)
                    if (resolvedPublicKey == null) {
                        appLogger.warning(
                            TAG,
                            "getReceiverPublicKey: unsupported public key format for chatId=$chatId"
                        )
                        receiverPublicKey.value = null
                        receiverEncryptionPublicKey = null
                        _isPublicKeyReady.value = false
                        _publicKeyError.value = "This user's encryption key is invalid. Ask them to reset their key."
                        _isPublicKeyLoading.value = false
                        getPublicKey = false
                        showRefreshing()
                        return@collect
                    }

                    if (binding != null) spref.verifiedPeers?.record(partition, chatId, binding)
                    recipientBinding = binding
                    val window = PrivateHistoryWindow(binding, res.data.history_floor)
                    historyWindow = window
                    latestDbMessages = latestDbMessages.filter { window.visible(it.messageId, it.timestamp, it.peerBinding) }
                    refreshVisibleMessages()
                    loadMessages(resetPaging = true)
                    viewModelScope.launch { syncHistoryOnOpen() }
                    receiverPublicKey.value = publicKey
                    receiverEncryptionPublicKey = resolvedPublicKey
                    _isPublicKeyReady.value = true
                    _publicKeyError.value = null
                    _isPublicKeyLoading.value = false
                    pushSocketDebugLog("HTTP public key loaded")
                    appLogger.debug(TAG, "getReceiverPublicKey: public key loaded")
                    getPublicKey = false
                    showRefreshing()
                    isPublicKeyLoaded = true
                }

                is Resource.Loading -> {
                    _isPublicKeyLoading.value = historyWindow == null
                    _publicKeyError.value = null
                    getPublicKey = true
                    showRefreshing()
                }

                is Resource.Error -> {
                    val errorMessage = res.message.resolveWith(stringResolver)
                    val denied = res.httpStatus in setOf(401, 403, 404) ||
                        errorMessage.contains("Not in your contacts", ignoreCase = true)
                    if (denied) {
                        if (res.httpStatus != 401) spref.verifiedPeers?.record(partition, chatId, null)
                        historyWindow = null
                        latestDbMessages = emptyList()
                        _messages.value = emptyList()
                        _replyingTo.value = null
                        _isPublicKeyReady.value = false
                    }
                    if (!denied && recipientBinding != null && historyWindow != null) {
                        // Keep the exact peer's cached rows usable during a network failure.
                        _isPublicKeyLoading.value = false
                        _publicKeyError.value = null
                        _socketError.value = errorMessage
                    } else if (errorMessage.contains("Not in your contacts", ignoreCase = true)) {
                        _showFollowRequired.value = true
                        _publicKeyError.value = null
                        _isPublicKeyLoading.value = false
                    } else {
                        _publicKeyError.value = errorMessage
                        _isPublicKeyLoading.value = false
                    }
                    pushSocketDebugLog("HTTP public key failed")
                    appLogger.error(TAG, "getReceiverPublicKey: failed")
                    getPublicKey = false
                    showRefreshing()
                }
            }
        }

        return isPublicKeyLoaded
    }

    private suspend fun resolveReceiverEncryptionPublicKey(): RsaPublicKey? {
        receiverEncryptionPublicKey?.let { return it }
        val rawKey = receiverPublicKey.value.orEmpty()
        if (rawKey.isBlank()) return null
        val decoded = messageCrypto.decodePublicKeyOrNull(rawKey) ?: run {
            appLogger.warning(
                TAG,
                "resolveReceiverEncryptionPublicKey: unsupported key format for chatId=$chatId"
            )
            receiverPublicKey.value = null
            _isPublicKeyReady.value = false
            _publicKeyError.value = "This user's encryption key is invalid. Ask them to reset their key."
            return null
        }
        receiverEncryptionPublicKey = decoded
        return decoded
    }

    fun loadMessages(resetPaging: Boolean = false) = viewModelScope.launch {
        messagesMutex.withLock {
            val dbMessages = loadMessagesFromDb(resetPaging = resetPaging)
            onMessagesLoaded(dbMessages)
        }
    }

    private suspend fun saveMessageToDb(message: MessageEntity) {
        appLogger.debug(TAG, "Saving message")
        saveMessageInDbUseCase.execute(message).collect { }
    }

    fun saveMessage(message: MessageEntity) = viewModelScope.launch {
        saveMessageToDb(message)
        messagesMutex.withLock {
            val dbMessages = loadMessagesFromDb(resetPaging = false)
            onMessagesLoaded(dbMessages)
        }
    }

    fun clearMessages() = viewModelScope.launch {
        clearMessageFromDBUseCase.execute(chatId).collect {
            latestDbMessages = emptyList()
            pendingVisibleMessagesByClientId.clear()
            lastPendingMessageTimestamp = epoch
            _messageDeliveryStatuses.value = emptyMap()
            _messages.value = emptyList()
            privateHistoryCursorInitialized = false
            privateHistoryNextBefore = null
            privateHistoryHasMore = false
            loadedLocalMessageCount = 0
            totalLocalMessageCount = 0
            updateCanLoadOlderHistoryFlag()
        }
    }

    fun loadOlderHistoryIfNeeded() = viewModelScope.launch {
        historyMutex.withLock {
            if (_isLoadingOlderHistory.value) {
                return@withLock
            }

            if (loadOlderMessagesFromLocalIfAvailable()) {
                return@withLock
            }

            if (!privateHistoryHasMore) {
                updateCanLoadOlderHistoryFlag()
                return@withLock
            }

            val beforeCursor = privateHistoryNextBefore
                ?: oldestTimestampFromMessages(_messages.value)
                ?: run {
                    privateHistoryHasMore = false
                    updateCanLoadOlderHistoryFlag()
                    return@withLock
                }

            _isLoadingOlderHistory.value = true
            fetchPrivateHistoryPage(before = beforeCursor)
            _isLoadingOlderHistory.value = false
        }
    }

    private suspend fun syncHistoryOnOpen() {
        historyMutex.withLock {
            // Always merge the latest page on open to self-heal stale local cache entries.
            fetchPrivateHistoryPage(before = null)
        }
    }

    private suspend fun fetchPrivateHistoryPage(before: String?) {
        val window = historyWindow ?: return
        if (window.cachedOnly) return
        when (
            val result = chatRepository.getPrivateHistory(
                chatId = chatId,
                limit = HISTORY_PAGE_SIZE,
                before = before,
            )
        ) {
            is Resource.Success -> {
                val page = result.data
                if (window !== historyWindow || currentPartition() != partition || page.chatId != chatId) return
                if (page.recipientBinding != null && page.recipientBinding != recipientBinding) {
                    // A replacement may occur between key lookup and history fetch.
                    historyWindow = null
                    latestDbMessages = emptyList()
                    _messages.value = emptyList()
                    _replyingTo.value = null
                    _isPublicKeyReady.value = false
                    spref.verifiedPeers?.record(partition, chatId, null)
                    _publicKeyError.value = "Recipient account changed. Reopen this chat to verify the recipient."
                    return
                }
                window.confirm(page.messages.mapNotNull { it.messageId })
                resolvePendingMessagesFromHistory(page.messages)
                val mappedMessages = page.messages.mapNotNull { historyMessage ->
                    mapHistoryMessageToEntity(historyMessage)?.copy(peerBinding = page.recipientBinding)
                }
                if (window !== historyWindow || currentPartition() != partition) return
                if (mappedMessages.isNotEmpty()) {
                    chatRepository.upsertMessagesByMessageId(mappedMessages)
                }
                if (window !== historyWindow || currentPartition() != partition) return
                updatePrivateHistoryCursor(page.hasMore, page.nextBefore, mappedMessages)
                loadMessages()
            }
            is Resource.Error -> {
                if (window !== historyWindow || currentPartition() != partition) return
                if (result.httpStatus in setOf(401, 403, 404)) {
                    if (result.httpStatus != 401) spref.verifiedPeers?.record(partition, chatId, null)
                    historyWindow = null
                    latestDbMessages = emptyList()
                    _messages.value = emptyList()
                    _replyingTo.value = null
                    _isPublicKeyReady.value = false
                    _publicKeyError.value = "Cannot verify this conversation. Refresh or reopen it."
                }
                pushSocketDebugLog("History fetch failed")
            }
            is Resource.Loading -> Unit
        }
    }

    private fun seedPrivateHistoryCursorFromLocal(localMessages: List<MessageEntity>) {
        val oldestTimestamp = oldestTimestampFromMessages(localMessages)
        if (!privateHistoryCursorInitialized) {
            privateHistoryHasMore = !oldestTimestamp.isNullOrBlank()
            privateHistoryCursorInitialized = true
        }
        if (privateHistoryNextBefore == null && !oldestTimestamp.isNullOrBlank()) {
            privateHistoryNextBefore = oldestTimestamp
        }
        if (privateHistoryHasMore && privateHistoryNextBefore.isNullOrBlank()) {
            privateHistoryHasMore = false
        }
        updateCanLoadOlderHistoryFlag()
    }

    private fun shouldRefreshLatestHistory(localMessages: List<MessageEntity>): Boolean {
        val newestTimestamp = newestTimestampFromMessages(localMessages) ?: return true
        val newestInstant = runCatching { Instant.parse(newestTimestamp) }.getOrNull() ?: return true
        val age = Clock.System.now() - newestInstant
        return age > HISTORY_STALE_AFTER
    }

    private fun updatePrivateHistoryCursor(
        hasMore: Boolean,
        nextBefore: String?,
        mergedMessages: List<MessageEntity>,
    ) {
        privateHistoryCursorInitialized = true
        privateHistoryHasMore = hasMore
        privateHistoryNextBefore = nextBefore?.takeIf { it.isNotBlank() }
            ?: oldestTimestampFromMessages(mergedMessages)
            ?: privateHistoryNextBefore

        if (privateHistoryHasMore && privateHistoryNextBefore.isNullOrBlank()) {
            privateHistoryHasMore = false
        }
        updateCanLoadOlderHistoryFlag()
    }

    private suspend fun loadMessagesFromDb(resetPaging: Boolean): List<MessageEntity> {
        val window = historyWindow ?: return emptyList()
        val previouslyLoadedCount = loadedLocalMessageCount
        val previousTotalCount = totalLocalMessageCount
        totalLocalMessageCount = chatRepository.getMessageCount(chatId)
        val queryLimit = LocalHistoryPaging.resolveQueryLimit(
            resetPaging = resetPaging,
            previouslyLoadedCount = previouslyLoadedCount,
            previousTotalCount = previousTotalCount,
            currentTotalCount = totalLocalMessageCount,
            pageSize = LOCAL_DB_PAGE_SIZE,
        )
        var dbMessages: List<MessageEntity> = emptyList()
        if (queryLimit > 0) {
            getMessageFromDBUseCase.execute(chatId = chatId, limit = queryLimit, offset = 0).collect { loaded ->
                dbMessages = loaded.filter { window.visible(it.messageId, it.timestamp, it.peerBinding) }
            }
        }
        if (window !== historyWindow || currentPartition() != partition) return emptyList()
        loadedLocalMessageCount = queryLimit
        latestDbMessages = dbMessages
        resolvePendingVisibleMessagesFromDb(dbMessages)
        _messages.value = mergeDbAndPendingMessages(dbMessages)
        seedPrivateHistoryCursorFromLocal(dbMessages)
        return dbMessages
    }

    private suspend fun loadOlderMessagesFromLocalIfAvailable(): Boolean {
        if (loadedLocalMessageCount >= totalLocalMessageCount) {
            return false
        }
        loadedLocalMessageCount = (loadedLocalMessageCount + LOCAL_DB_PAGE_SIZE).coerceAtMost(totalLocalMessageCount)
        val dbMessages = loadMessagesFromDb(resetPaging = false)
        onMessagesLoaded(dbMessages)
        return true
    }

    private fun onMessagesLoaded(dbMessages: List<MessageEntity>) {
        syncOutgoingStatuses(dbMessages)
        requestDeliveredStatuses(dbMessages)
        requestSeenStatuses(dbMessages)
        requestDeletedStatuses(dbMessages)
    }

    private fun updateCanLoadOlderHistoryFlag() {
        val hasMoreLocal = loadedLocalMessageCount < totalLocalMessageCount
        _canLoadOlderHistory.value = hasMoreLocal || privateHistoryHasMore
    }

    private fun newestTimestampFromMessages(messages: List<MessageEntity>): String? {
        return messages.firstOrNull { !it.messageId.isNullOrBlank() && it.timestamp.isNotBlank() }?.timestamp
    }

    private fun oldestTimestampFromMessages(messages: List<MessageEntity>): String? {
        return messages.lastOrNull { !it.messageId.isNullOrBlank() && it.timestamp.isNotBlank() }?.timestamp
    }

    private suspend fun mapHistoryMessageToEntity(historyMessage: PrivateHistoryMessage): MessageEntity? {
        val sender = historyMessage.from.trim()
        if (sender.isBlank()) return null

        val messageContent = decryptHistoryMessageText(historyMessage)
        val replyPreview = decryptHistoryReplyPreview(historyMessage)
        val attachmentMeta = resolveAttachmentMetadata(historyMessage.attachment)

        return MessageEntity(
            messageId = historyMessage.messageId,
            chatId = chatId,
            senderOrReceiver = sender,
            content = messageContent,
            timestamp = historyMessage.timestamp,
            messageType = historyMessage.type,
            attachmentType = attachmentMeta.type,
            attachmentUrl = attachmentMeta.url,
            attachmentMimeType = attachmentMeta.mimeType,
            attachmentFileName = attachmentMeta.fileName,
            attachmentSizeBytes = attachmentMeta.sizeBytes,
            replyToMessageId = historyMessage.replyToMessageId,
            replyToSender = historyMessage.replyToSender,
            replyPreview = replyPreview,
            reactionsJson = encodeMessageReactions(historyMessage.reactions) ?: "[]",
        )
    }

    private suspend fun decryptHistoryMessageText(historyMessage: PrivateHistoryMessage): String {
        val encryptedMessage = historyMessage.message.orEmpty()
        val encryptedKey = historyMessage.encryptedKey.orEmpty()
        if (encryptedMessage.isBlank()) {
            return ""
        }
        if (isServerPlaintextStoryMessage(historyMessage.attachment?.type, encryptedKey)) {
            return encryptedMessage
        }
        if (encryptedKey.isBlank()) {
            return ""
        }
        return runCatching {
            messageCrypto.decryptMessage(
                encryptedMessage = encryptedMessage,
                encryptedAesKey = encryptedKey,
                privateKey = messageCrypto.decodePrivateKey(spref.getPrivateKey() ?: ""),
            )
        }.getOrElse {
            if (historyMessage.from == currentUsername) {
                SENT_MESSAGE_PLACEHOLDER
            } else {
                PRIVATE_DECRYPTION_FALLBACK
            }
        }
    }

    private suspend fun decryptHistoryReplyPreview(historyMessage: PrivateHistoryMessage): String? {
        val encryptedPreview = historyMessage.encryptedReplyPreview ?: return null
        val decryptKey = historyMessage.encryptedReplyKey ?: historyMessage.encryptedKey ?: return null
        return runCatching {
            messageCrypto.decryptMessage(
                encryptedMessage = encryptedPreview,
                encryptedAesKey = decryptKey,
                privateKey = messageCrypto.decodePrivateKey(spref.getPrivateKey() ?: ""),
            )
        }.getOrNull()
    }

    private fun isServerPlaintextStoryMessage(
        attachmentType: String?,
        encryptedKey: String?
    ): Boolean {
        val normalizedAttachmentType = attachmentType?.trim()?.lowercase()
        if (normalizedAttachmentType == "story_reply" || normalizedAttachmentType == "story_mention") {
            return true
        }
        val normalizedKey = encryptedKey?.trim()?.lowercase()
        return normalizedKey == "story_reply" || normalizedKey == "story_mention"
    }

    private data class AttachmentMetadata(
        val type: String? = null,
        val url: String? = null,
        val mimeType: String? = null,
        val fileName: String? = null,
        val sizeBytes: Long? = null
    )

    private fun resolveAttachmentMetadata(
        attachment: com.dino.message.chatfeature.domain.model.MessageAttachment?
    ): AttachmentMetadata {
        if (attachment == null) return AttachmentMetadata()
        val normalizedType = attachment.type.trim().lowercase()
        if (normalizedType == "story_reply" || normalizedType == "story_mention") {
            return AttachmentMetadata(
                type = attachment.type,
                url = attachment.storyMediaUrl
                    ?: attachment.storyReferencePreview?.mediaUrl
                    ?: attachment.url,
                mimeType = attachment.storyMediaType ?: attachment.mimeType,
                fileName = attachment.storyLink
                    ?: attachment.storyId?.toString()
                    ?: attachment.storyReferencePreview?.storyId?.toString()
                    ?: attachment.fileName,
                sizeBytes = attachment.sizeBytes
            )
        }
        return AttachmentMetadata(
            type = attachment.type,
            url = attachment.url,
            mimeType = attachment.mimeType,
            fileName = attachment.fileName,
            sizeBytes = attachment.sizeBytes
        )
    }

    private fun syncOutgoingStatuses(dbMessages: List<MessageEntity>) {
        if (dbMessages.isEmpty()) return
        val updated = _messageDeliveryStatuses.value.toMutableMap()
        dbMessages.forEach { message ->
            val messageId = message.messageId
            if (!messageId.isNullOrBlank() && message.senderOrReceiver != chatId) {
                val existingStatus = updated[messageId]
                updated[messageId] = when {
                    message.isSeen || existingStatus == MessageDeliveryStatus.SEEN -> MessageDeliveryStatus.SEEN
                    existingStatus == MessageDeliveryStatus.DELIVERED -> MessageDeliveryStatus.DELIVERED
                    else -> MessageDeliveryStatus.SENT
                }
            }
        }
        _messageDeliveryStatuses.value = updated
    }

    private fun markMessageAsSent(messageId: String?) {
        if (messageId.isNullOrBlank()) return
        val updated = _messageDeliveryStatuses.value.toMutableMap()
        when (updated[messageId]) {
            MessageDeliveryStatus.DELIVERED,
            MessageDeliveryStatus.SEEN -> return
            else -> {
                updated[messageId] = MessageDeliveryStatus.SENT
                _messageDeliveryStatuses.value = updated
            }
        }
    }

    private suspend fun markMessageAsSeen(messageId: String?) {
        if (messageId.isNullOrBlank()) return
        chatRepository.markMessageSeenByMessageId(messageId)
        val updated = _messageDeliveryStatuses.value.toMutableMap()
        updated[messageId] = MessageDeliveryStatus.SEEN
        _messageDeliveryStatuses.value = updated
    }

    private fun markMessageAsDelivered(messageId: String?) {
        if (messageId.isNullOrBlank()) return
        val updated = _messageDeliveryStatuses.value.toMutableMap()
        if (updated[messageId] != MessageDeliveryStatus.SEEN) {
            updated[messageId] = MessageDeliveryStatus.DELIVERED
            _messageDeliveryStatuses.value = updated
        }
    }

    private fun clearMessageStatus(messageId: String?) {
        if (messageId.isNullOrBlank()) return
        val updated = _messageDeliveryStatuses.value.toMutableMap()
        updated.remove(messageId)
        _messageDeliveryStatuses.value = updated
    }

    private fun requestDeliveredStatuses(messages: List<MessageEntity> = latestDbMessages) {
        if (!appSocketManager.isConnected()) return

        val outgoingIds = messages
            .asSequence()
            .filter { it.senderOrReceiver != chatId }
            .mapNotNull { it.messageId?.takeIf { id -> id.isNotBlank() } }
            .distinct()
            .toList()
        if (outgoingIds.isEmpty()) return

        appSocketManager.emit(
            "get_delivered_messages",
            buildJsonObject {
                put("chat_id", chatId)
                put("message_ids", JsonArray(outgoingIds.map(::JsonPrimitive)))
            }
        )
    }

    private fun requestSeenStatuses(messages: List<MessageEntity> = latestDbMessages) {
        if (!appSocketManager.isConnected()) return

        val pendingIds = messages
            .asSequence()
            .filter { it.senderOrReceiver != chatId }
            .filter { !it.isSeen }
            .mapNotNull { it.messageId?.takeIf { id -> id.isNotBlank() } }
            .distinct()
            .toList()
        if (pendingIds.isEmpty()) return

        appSocketManager.emit(
            "get_seen_messages",
            buildJsonObject {
                put("chat_id", chatId)
                put("message_ids", JsonArray(pendingIds.map(::JsonPrimitive)))
            }
        )
    }

    private fun requestDeletedStatuses(messages: List<MessageEntity> = latestDbMessages) {
        if (!appSocketManager.isConnected()) return

        val existingIds = messages
            .mapNotNull { it.messageId?.takeIf { id -> id.isNotBlank() } }
            .distinct()
        if (existingIds.isEmpty()) return

        appSocketManager.emit(
            "get_deleted_messages",
            buildJsonObject {
                put("chat_id", chatId)
                put("message_ids", JsonArray(existingIds.map(::JsonPrimitive)))
            }
        )
    }

    fun navigateUp() {
        navigateUp(viewModelScope)
    }

    fun openPrivateKeyResetDialog() {
        navigateToDestination(AppRoute.PrivateKeyResetDialog, viewModelScope)
    }

    fun openSharedPost(postId: Long) {
        navigateToDestination(
            AppRoute.SharedPostDetails(postId = postId),
            viewModelScope
        )
    }

    fun openPeerProfile() {
        navigateToDestination(
            AppRoute.Profile(username = chatId),
            viewModelScope
        )
    }

    fun openPlaylistBottomSheet() {
        navigateToDestination(AppRoute.PlaylistSheet, viewModelScope)
    }

    fun openStoryFromAttachment(message: MessageEntity): Boolean {
        val normalizedType = message.attachmentType?.trim()?.lowercase() ?: return false
        if (normalizedType != "story_reply" && normalizedType != "story_mention") return false

        val storyId = extractStoryIdFromAttachment(message) ?: return false
        navigateToDestination(
            AppRoute.ThreadWithStory(initialStoryId = storyId),
            viewModelScope
        )
        return true
    }

    fun openPlaylistBottomSheetIfTrackExists(trackUrl: String) = viewModelScope.launch {
        val normalizedUrl = trackUrl.trim()
        if (normalizedUrl.isBlank()) return@launch

        isTrackInPlaylistUseCase.execute(trackUrl = normalizedUrl).collect { res ->
            if (res is Resource.Success) {
                if (res.data) {
                    openPlaylistBottomSheet()
                }
            }
        }
    }

    fun retryLoadPublicKey() {
        _publicKeyError.value = null
        _isPublicKeyLoading.value = true
        prepareEncryptionSession()
    }

    fun followAndRetry() {
        viewModelScope.launch {
            _isFollowLoading.value = true
            followUserUseCase.execute(chatId).collect { res ->
                when (res) {
                    is Resource.Success -> {
                        _showFollowRequired.value = false
                        _isFollowLoading.value = false
                        _isPublicKeyLoading.value = true
                        prepareEncryptionSession()
                    }
                    is Resource.Loading -> {
                        _isFollowLoading.value = true
                    }
                    is Resource.Error -> {
                        _isFollowLoading.value = false
                        _showFollowRequired.value = false
                        _publicKeyError.value = res.message.resolveWith(stringResolver)
                    }
                }
            }
        }
    }

    fun dismissFollowRequired() {
        _showFollowRequired.value = false
        navigateUp(viewModelScope)
    }

    fun startVoiceRecording() {
        viewModelScope.launch {
            if (voiceRecorder != null) return@launch
            val recorder = audioRecorderFactory.createRecorder()
            if (recorder.startRecording()) {
                voiceRecorder = recorder
                _isRecording.value = true
                _recordingDurationMs.value = 0L
                recordingTimerJob = viewModelScope.launch {
                    while (_isRecording.value) {
                        _recordingDurationMs.value = recorder.currentDurationMs
                        kotlinx.coroutines.delay(200)
                    }
                }
            }
        }
    }

    fun stopVoiceRecording() {
        val recorder = voiceRecorder ?: return
        recordingTimerJob?.cancel()
        _isRecording.value = false
        voiceRecorder = null
        admitAttachment(null) { recorder.stopRecording()?.file }
    }

    fun cancelVoiceRecording() {
        val recorder = voiceRecorder ?: return
        recordingTimerJob?.cancel()
        _isRecording.value = false
        recorder.cancelRecording()
        voiceRecorder = null
    }

    fun dismissUploadError() {
        _uploadError.value = null
    }

    fun dismissDecryptionError() {
        _decryptionError.value = null
    }

    fun dismissSocketError() {
        _socketError.value = null
    }

    fun acknowledgeBlockedDialogAndExit() {
        _showBlockedDialog.value = false
        _blockedDialogMessage.value = null
        navigateUp(viewModelScope)
    }

    fun setReplyingTo(message: MessageEntity) {
        _replyingTo.value = message
    }

    fun clearReplyingTo() {
        _replyingTo.value = null
    }

    private suspend fun deleteMessageLocally(message: MessageEntity) {
        val messageId = message.messageId
        if (!messageId.isNullOrBlank()) {
            chatRepository.deleteMessageByMessageId(messageId)
            clearMessageStatus(messageId)
        } else {
            chatRepository.deleteMessageByLocalId(message.id)
        }
        loadMessages()
    }

    fun deleteMessageOnlyForMe(message: MessageEntity) = viewModelScope.launch {
        if (currentPartition() != partition) return@launch

        val messageId = message.messageId
        if (messageId.isNullOrBlank()) return@launch deleteMessageLocally(message)

        val emitted = appSocketManager.queueWithRetry(
            "delete_message_for_me",
            buildJsonObject {
                put("chat_id", chatId)
                put("message_id", messageId)
            }
        ).accepted
        if (emitted) {
            deleteMessageLocally(message)
        } else {
            _socketError.value = "Unable to sync message deletion while offline."
        }
    }

    fun deleteMessageForEveryone(message: MessageEntity) = viewModelScope.launch {
        if (currentPartition() != partition) return@launch

        val messageId = message.messageId
        if (messageId.isNullOrBlank()) {
            return@launch deleteMessageLocally(message)
        }

        val emitted = appSocketManager.queueWithRetry(
            event = "delete_message",
            payload = buildJsonObject {
                put("chat_id", chatId)
                put("message_id", messageId)
            },
        ).accepted
        if (emitted) {
            deleteMessageLocally(message)
            pushSocketDebugLog("Deletion queued")
        } else {
            _socketError.value = "Unable to delete for everyone right now."
            pushSocketDebugLog("Deletion could not be queued")
        }
    }

    fun reactToMessage(message: MessageEntity, emoji: String) = viewModelScope.launch {
        if (currentPartition() != partition) return@launch
        val messageId = message.messageId?.trim().orEmpty()
        if (messageId.isBlank()) return@launch
        val emitted = appSocketManager.emit(
            "react_to_message",
            buildJsonObject {
                put("message_id", messageId)
                put("emoji", emoji)
            }
        )
        if (!emitted) {
            when (chatRepository.reactToMessage(messageId = messageId, emoji = emoji)) {
                is Resource.Success -> Unit
                is Resource.Error -> {
                    _socketError.value = "Unable to react right now."
                }
                is Resource.Loading -> Unit
            }
        }
    }

    fun retrySocketConnection() {
        _socketError.value = null
        connectSocketIfNeeded(forceReconnect = true)
    }

    private fun showRefreshing() {
        _isRefreshing.value = getPublicKey || isSocketConnecting
    }

    private fun triggerBlockedDialog(message: String?) {
        if (_showBlockedDialog.value) {
            return
        }
        _blockedDialogMessage.value = message ?: "You have been blocked and can no longer chat with this user."
        _showBlockedDialog.value = true
    }

    fun sendMessage(message: String, onSaved: (Boolean) -> Unit = {}) {
        if (currentPartition() != partition || !spref.canSendEncryptedMessages()) return onSaved(false)
        val trimmedMessage = message.trim()
        if (trimmedMessage.isEmpty()) {
            pushSocketDebugLog("Ignoring empty message")
            return onSaved(false)
        }
        val clientMessageId = generateClientMessageId()
        val replyTo = _replyingTo.value
        viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            withContext(kotlinx.coroutines.NonCancellable) {
                var saved = false
                try {
                    saved = emitEncryptedMessage(trimmedMessage, replyTo, clientMessageId)
                } catch (_: Exception) {
                    _socketError.value = "Could not safely save the message. Please retry."
                } finally {
                    onSaved(saved)
                }
            }
        }
    }

    fun sendAttachment(media: ReadableMediaFile, caption: String? = null) {
        admitAttachment(caption) { media }
    }

    private fun admitAttachment(caption: String? = null, open: suspend () -> ReadableMediaFile?) {
        val replyTo = _replyingTo.value
        val binding = recipientBinding
        AttachmentAdmission.start {
            val file = try {
                open()
            } catch (_: Exception) {
                _uploadError.value = "Could not finish the recording. Please retry."
                null
            } ?: return@start
            uploadAttachment(file, caption, replyTo, binding)
        }
    }

    private suspend fun uploadAttachment(
        uploadFile: ReadableMediaFile,
        caption: String? = null,
        replyTo: MessageEntity?,
        binding: String?,
    ) {
        try {
            if (currentPartition() != partition || !spref.canSendEncryptedMessages()) return
            _isUploading.value = true
            _uploadError.value = null
            pushSocketDebugLog("Uploading attachment...")

            val clientMessageId = generateClientMessageId()
            val prepared = withContext(Dispatchers.Default) {
                com.dino.message.corefeature.data.socket.TextSubmission.stage(
                    messageCrypto, spref, currentUsername, clientMessageId, chatId, null, caption.orEmpty(),
                    replyTo?.messageId, replyTo?.senderOrReceiver, replyTo?.content, recipientBinding = binding, attachment = true,
                )
            }
            var queued = false
            if (currentPartition() != partition) return
            mediaOutbox.submit(
                command = MediaSubmissionCommand.PrivateAttachment(chatId, prepared.toString()),
                media = listOf(CreatePostMedia(uploadFile)),
                serializer = MessageAttachment.serializer(),
                operationId = clientMessageId,
                onQueued = {
                    queued = true
                    if (_replyingTo.value == replyTo) _replyingTo.value = null
                },
            ).collect { result ->
                when (result) {
                    is Resource.Loading -> {
                        _isUploading.value = true
                    }

                    is Resource.Success -> {
                        _isUploading.value = false
                        val attachment = result.data
                        pushSocketDebugLog("Attachment uploaded")

                        if (queued) {
                            schedulePendingHistoryReconcile(clientMessageId)
                        } else {
                            emitAttachmentMessage(attachment, caption, replyTo, clientMessageId, prepared)
                        }
                    }

                    is Resource.Error -> {
                        _isUploading.value = false
                        val errorMsg = result.message.resolveWith(stringResolver)
                        _uploadError.value = errorMsg
                        pushSocketDebugLog("Upload failed")
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _uploadError.value = "Could not safely prepare the attachment. Please retry."
        } finally {
            _isUploading.value = false
            uploadFile.release()
        }
    }

    private suspend fun emitAttachmentMessage(
        attachment: MessageAttachment,
        caption: String?,
        replyTo: MessageEntity?,
        clientMessageId: String,
        prepared: JsonObject,
    ) {
        try {
            val payload = buildJsonObject {
                prepared.forEach { (key, value) -> put(key, value) }
                put("type", attachment.type)
                put("attachment", attachment.toSocketAttachment())
                put("client_message_id", clientMessageId)
            }

            pushSocketDebugLog("Queueing attachment")
            trackPendingSentMessage(
                clientMessageId = clientMessageId,
                pendingMessage = MessageEntity(
                    senderOrReceiver = currentUsername,
                    chatId = chatId,
                    peerBinding = prepared.optString("_local_recipient", "").ifBlank { null },
                    content = caption ?: "",
                    timestamp = "",
                    messageType = attachment.type,
                    attachmentType = attachment.type,
                    attachmentUrl = attachment.url,
                    attachmentMimeType = attachment.mimeType,
                    attachmentFileName = attachment.fileName,
                    attachmentSizeBytes = attachment.sizeBytes,
                    replyToMessageId = replyTo?.messageId,
                    replyToSender = replyTo?.senderOrReceiver,
                    replyPreview = replyTo?.content?.take(100)
                )
            )
            addPendingVisibleMessage(
                clientMessageId = clientMessageId,
                pendingMessage = MessageEntity(
                    messageId = "pending:$clientMessageId",
                    senderOrReceiver = currentUsername,
                    chatId = chatId,
                    peerBinding = prepared.optString("_local_recipient", "").ifBlank { null },
                    content = caption ?: "",
                    timestamp = nextPendingMessageTimestamp().toString(),
                    messageType = attachment.type,
                    attachmentType = attachment.type,
                    attachmentUrl = attachment.url,
                    attachmentMimeType = attachment.mimeType,
                    attachmentFileName = attachment.fileName,
                    attachmentSizeBytes = attachment.sizeBytes,
                    replyToMessageId = replyTo?.messageId,
                    replyToSender = replyTo?.senderOrReceiver,
                    replyPreview = replyTo?.content?.take(100)
                )
            )
            schedulePendingHistoryReconcile(clientMessageId)
            emitPrivateMessageWithRetry(
                payload = payload,
                clientMessageId = clientMessageId,
            )
            _replyingTo.value = null
        } catch (e: Exception) {
            pushSocketDebugLog("Attachment send failed")
            appLogger.error(TAG, "emitAttachmentMessage: failed", e)
        }
    }

    private suspend fun emitEncryptedMessage(
        message: String,
        replyTo: MessageEntity? = _replyingTo.value,
        clientMessageId: String = generateClientMessageId(),
    ): Boolean {
        try {
            val binding = recipientBinding
            val payload = withContext(Dispatchers.Default) {
                com.dino.message.corefeature.data.socket.TextSubmission.stage(
                    messageCrypto, spref, currentUsername, clientMessageId, chatId, null, message,
                    replyTo?.messageId, replyTo?.senderOrReceiver, replyTo?.content, recipientBinding = binding,
                )
            }
            trackPendingSentMessage(
                clientMessageId = clientMessageId,
                pendingMessage = MessageEntity(
                    senderOrReceiver = currentUsername,
                    chatId = chatId,
                    peerBinding = binding,
                    content = message,
                    timestamp = "",
                    messageType = "text",
                    replyToMessageId = replyTo?.messageId,
                    replyToSender = replyTo?.senderOrReceiver,
                    replyPreview = replyTo?.content?.take(100)
                )
            )
            addPendingVisibleMessage(
                clientMessageId = clientMessageId,
                pendingMessage = MessageEntity(
                    messageId = "pending:$clientMessageId",
                    senderOrReceiver = currentUsername,
                    chatId = chatId,
                    peerBinding = binding,
                    content = message,
                    timestamp = nextPendingMessageTimestamp().toString(),
                    messageType = "text",
                    replyToMessageId = replyTo?.messageId,
                    replyToSender = replyTo?.senderOrReceiver,
                    replyPreview = replyTo?.content?.take(100)
                )
            )
            if (!emitPrivateMessageWithRetry(payload, clientMessageId)) {
                removePendingVisibleMessage(clientMessageId)
                return false
            }
            if (_replyingTo.value == replyTo) _replyingTo.value = null
            schedulePendingHistoryReconcile(clientMessageId)
            return true
        } catch (_: Exception) {
            markPendingMessageFailed(clientMessageId)
            removePendingVisibleMessage(clientMessageId)
            _socketError.value = "Could not safely save the message. Please retry."
            return false
        }
    }

    private suspend fun emitPrivateMessageWithRetry(
        payload: JsonObject,
        clientMessageId: String,
    ): Boolean {
        when (
            appSocketManager.queueWithRetry(
                event = "send_message",
                payload = payload,
                dedupeKey = "private:$chatId:$clientMessageId",
            )
        ) {
            RealtimeSocketGateway.EmitWithRetryResult.EMITTED -> Unit
            RealtimeSocketGateway.EmitWithRetryResult.QUEUED,
            RealtimeSocketGateway.EmitWithRetryResult.ALREADY_QUEUED -> {
                if (!appSocketManager.isConnected()) {
                    _socketError.value = "Disconnected. Message queued and will retry automatically."
                }
            }
            RealtimeSocketGateway.EmitWithRetryResult.QUEUE_FULL -> {
                _socketError.value = "Send queue is full. Please retry in a moment."
                markPendingMessageFailed(clientMessageId)
                return false
            }
            RealtimeSocketGateway.EmitWithRetryResult.FAILED -> {
                _socketError.value = "Could not queue the message. Please retry."
                markPendingMessageFailed(clientMessageId)
                return false
            }
        }
        return true
    }

    private fun connectSocketIfNeeded(forceReconnect: Boolean = false) {
        val connectPlan = ChatSocketConnectPlanner.plan(
            forceReconnect = forceReconnect,
            isConnected = appSocketManager.isConnected(),
            isSocketConnecting = isSocketConnecting,
        )

        if (connectPlan.shouldRegisterListeners) {
            // The app-wide notification manager may connect first, so always
            // attach chat listeners before making connect/return decisions.
            registerSocketListeners()
        }

        if (connectPlan.shouldRunConnectedSync) {
            isSocketConnecting = false
            showRefreshing()
            pushSocketDebugLog("Socket already connected; chat listeners ready")
            requestPeerStatus()
            requestDeliveredStatuses()
            requestSeenStatuses()
            requestDeletedStatuses()
            return
        }

        if (!connectPlan.shouldConnectSocket) {
            return
        }

        val connectStarted = appSocketManager.connect(forceReconnect = forceReconnect)
        if (!connectStarted) {
            pushSocketDebugLog("Socket token is missing")
            isSocketConnecting = false
            showRefreshing()
            return
        }
        isSocketConnecting = !appSocketManager.isConnected()
        showRefreshing()
        pushSocketDebugLog("Socket connect requested")
    }

    private fun sendAck(messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        if (!activeChatState.isChattingWith(chatId)) {
            pushSocketDebugLog("Skipping ack for inactive chat")
            return
        }
        val payload = buildJsonObject {
            put("chat_id", chatId)
            put("message_ids", JsonArray(messageIds.map(::JsonPrimitive)))
        }
        appSocketManager.emit("ack_messages", payload)
        pushSocketDebugLog("Sent ack for ${messageIds.size} message(s)")
    }

    fun sendRead(messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        if (!activeChatState.isChattingWith(chatId)) {
            pushSocketDebugLog("Skipping read for inactive chat")
            return
        }
        val payload = buildJsonObject {
            put("chat_id", chatId)
            put("message_ids", JsonArray(messageIds.map(::JsonPrimitive)))
        }
        appSocketManager.emit("mark_read_messages", payload)
        pushSocketDebugLog("Sent read for ${messageIds.size} message(s)")
    }

    private fun registerSocketListeners() {
        appSocketManager.registerListener(socketOwner, RealtimeSocketEvents.CONNECT) {
            viewModelScope.launch {
                isSocketConnecting = false
                _socketError.value = null
                showRefreshing()
                pushSocketDebugLog("Socket connected")
                requestPeerStatus()
                requestDeliveredStatuses()
                requestSeenStatuses()
                requestDeletedStatuses()
            }
        }

        appSocketManager.registerListener(socketOwner, RealtimeSocketEvents.CONNECT_ERROR) { args ->
            viewModelScope.launch {
                isSocketConnecting = false
                showRefreshing()
                pushSocketDebugLog("Socket connection failed")
                _socketError.value = "Connection error. Please check your network."
            }
        }

        appSocketManager.registerListener(socketOwner, RealtimeSocketEvents.DISCONNECT) { args ->
            viewModelScope.launch {
                isSocketConnecting = false
                showRefreshing()
                _isPeerOnline.value = false
                pushSocketDebugLog("Socket disconnected")
                _socketError.value = "Disconnected from chat server."
            }
        }

        appSocketManager.registerListener(socketOwner, "connected") { args ->
            viewModelScope.launch {
                pushSocketDebugLog("Socket authenticated")
                if (!getPublicKey && recipientBinding != null) getReceiverPublicKey()
            }
        }

        appSocketManager.registerListener(socketOwner, "private_chat_state_synced") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                if (payload.optString("chat_id", "") != chatId) return@launch
                pushSocketDebugLog(
                    "Private read sync done: delivered=${payload.optInt("marked_delivered", 0)} seen=${payload.optInt("marked_seen", 0)}"
                )
            }
        }

        appSocketManager.registerListener(socketOwner, "pending_messages") { args ->
            viewModelScope.launch {
                val raw = payloadReader.decode(args)
                val messages = when (raw) {
                    is JsonObject -> raw.optJsonArray("messages")
                    is JsonArray -> raw
                    else -> null
                }
                if (messages == null) {
                    appLogger.warning(TAG, "pending_messages: could not extract messages array")
                    return@launch
                }
                pushSocketDebugLog("Received ${messages.size} pending message(s)")
                val ackedIds = withContext(Dispatchers.Default) {
                    val processedIds = mutableListOf<String>()
                    repeat(messages.size) { index ->
                        val item = messages.optJsonObject(index) ?: return@repeat
                        val msgId = item.optString("message_id", "")
                        val ackableMessageId = PrivateAckScope.ackableMessageId(
                            sender = item.optString("from", ""),
                            messageId = msgId,
                            chatId = chatId,
                            currentlyActiveChatId = activeChatState.activeChatId.value,
                        )
                        if (msgId.isBlank() || !handleIncomingMessage(item)) return@repeat
                        if (ackableMessageId != null) {
                            processedIds.add(ackableMessageId)
                        }
                    }
                    processedIds
                }
                historyWindow?.confirm(ackedIds)
                loadMessages()
                if (ackedIds.isNotEmpty()) {
                    sendAck(ackedIds)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "new_message") { args ->
            if (!spref.canSendEncryptedMessages()) return@registerListener
            viewModelScope.launch {
                val payload = payloadReader.read(args)
                if (payload == null) {
                    appLogger.warning(TAG, "new_message: could not read payload")
                    return@launch
                }
                val msgId = payload.optString("message_id", "")
                val ackableMessageId = PrivateAckScope.ackableMessageId(
                    sender = payload.optString("from", ""),
                    messageId = msgId,
                    chatId = chatId,
                    currentlyActiveChatId = activeChatState.activeChatId.value,
                )
                if (msgId.isBlank() || !withContext(Dispatchers.Default) { handleIncomingMessage(payload) }) return@launch
                if (ackableMessageId != null) historyWindow?.confirm(listOf(ackableMessageId))
                loadMessages()
                val messageFrom = payload.optString("from", "")
                if (messageFrom != currentUsername && activeChatState.isChattingWith(chatId)) {
                    messageSoundPlayer.playReceived()
                }
                if (ackableMessageId != null) {
                    sendAck(listOf(ackableMessageId))
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "message_sent") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                val to = payload.optString("to", "")
                val serverTimestamp = payload.optString("timestamp", "")
                val serverMessageId = payload.optString("message_id", "")
                val clientMessageId = payload.optString("client_message_id", "").ifBlank { null }

                if (serverMessageId.isBlank()) return@launch
                if (to.isNotBlank() && to != chatId) return@launch

                historyWindow?.confirm(listOf(serverMessageId))
                val pending = consumePendingSentMessage(clientMessageId)

                if (pending != null) {
                    val message = MessageEntity(
                        messageId = serverMessageId,
                        peerBinding = pending.message.peerBinding,
                        senderOrReceiver = pending.message.senderOrReceiver,
                        chatId = pending.message.chatId,
                        content = pending.message.content,
                        timestamp = serverTimestamp,
                        messageType = pending.message.messageType,
                        attachmentType = pending.message.attachmentType,
                        attachmentUrl = pending.message.attachmentUrl,
                        attachmentMimeType = pending.message.attachmentMimeType,
                        attachmentFileName = pending.message.attachmentFileName,
                        attachmentSizeBytes = pending.message.attachmentSizeBytes,
                        replyToMessageId = pending.message.replyToMessageId,
                        replyToSender = pending.message.replyToSender,
                        replyPreview = pending.message.replyPreview,
                        reactionsJson = pending.message.reactionsJson,
                    )
                    saveMessageToDb(message)
                    loadMessages()
                    markMessageAsSent(serverMessageId)
                    if (activeChatState.isChattingWith(chatId)) {
                        messageSoundPlayer.playSent()
                    }
                    pushSocketDebugLog("Saved sent message")
                } else {
                    clientMessageId?.let { removePendingVisibleMessage(it) }
                    pushSocketDebugLog(
                        "message_sent could not resolve pending message (client_message_id=${clientMessageId ?: "none"})"
                    )
                    // Recover from missed in-memory correlation by re-syncing latest server history.
                    fetchPrivateHistoryPage(before = null)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "message_seen") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                val targetChat = payload.optString("chat_id", "")
                val messageId = payload.optString("message_id", "")
                if (targetChat != chatId || messageId.isBlank()) return@launch

                markMessageAsSeen(messageId)
                pushSocketDebugLog("Message viewed")
            }
        }

        appSocketManager.registerListener(socketOwner, "message_delivered") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                val targetChat = payload.optString("chat_id", "")
                val messageId = payload.optString("message_id", "")
                if (targetChat != chatId || messageId.isBlank()) return@launch

                markMessageAsDelivered(messageId)
                pushSocketDebugLog("Message delivered")
            }
        }

        appSocketManager.registerListener(socketOwner, "delivered_messages_status") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                if (payload.optString("chat_id", "") != chatId) return@launch
                val messageIds = payload.optJsonArray("message_ids") ?: return@launch
                for (index in 0 until messageIds.size) {
                    val messageId = messageIds.optString(index, "").trim()
                    if (messageId.isNotBlank()) {
                        markMessageAsDelivered(messageId)
                    }
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "seen_messages_status") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                if (payload.optString("chat_id", "") != chatId) return@launch
                val messageIds = payload.optJsonArray("message_ids") ?: return@launch
                for (index in 0 until messageIds.size) {
                    val messageId = messageIds.optString(index, "").trim()
                    if (messageId.isNotBlank()) {
                        markMessageAsSeen(messageId)
                    }
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "message_error") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args)
                if (payload?.optInt("group_id", -1)?.let { it > 0 } == true) return@launch
                val destination = payload?.optString("to", "").orEmpty()
                    .ifBlank { payload?.optString("chat_id", "").orEmpty() }
                if (destination.isNotBlank() && destination != chatId) return@launch
                pushSocketDebugLog("Message error received")
                val errorText = payload?.optString("error", "").orEmpty()
                val errorCode = payload?.optString("code", "").orEmpty()
                val clientMessageId = payload?.optString("client_message_id", "").orEmpty().ifBlank { null }
                if (errorCode in setOf("database_unavailable", "stale_recipient_key")) return@launch
                val isBlocked = errorCode.equals("blocked", ignoreCase = true) ||
                    errorText.contains("blocked", ignoreCase = true)

                if (isBlocked) {
                    triggerBlockedDialog(
                        message = errorText.ifBlank {
                            "You have been blocked and can no longer chat with this user."
                        }
                    )
                } else if (errorText.isNotBlank()) {
                    if (clientMessageId != null && payload != null && SocketRetryPolicy.definitivePrivateFailure(payload)) {
                        markPendingMessageFailed(clientMessageId)
                    }
                    _socketError.value = if (errorCode == "bound_messaging_unavailable") {
                        "Message saved. Delivery will retry when the server supports recipient verification."
                    } else errorText
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "chat_blocked") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                val blockedBy = payload.optString("blocked_by", "")
                val targetChat = payload.optString("chat_id", "")
                if (blockedBy == chatId || targetChat == chatId) {
                    triggerBlockedDialog(
                        payload.optString(
                            "message",
                            "You have been blocked by $chatId."
                        )
                    )
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "message_deleted") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                val messageId = payload.optString("message_id", "").ifBlank { return@launch }
                chatRepository.deleteMessageByMessageId(messageId)
                clearMessageStatus(messageId)
                loadMessages()
                pushSocketDebugLog("Message deleted")
            }
        }

        appSocketManager.registerListener(socketOwner, "message_deleted_for_me") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                if (payload.optString("chat_id", "") != chatId) return@launch
                val messageId = payload.optString("message_id", "").ifBlank { return@launch }
                chatRepository.deleteMessageByMessageId(messageId)
                clearMessageStatus(messageId)
                loadMessages()
                pushSocketDebugLog("Message deleted locally")
            }
        }

        appSocketManager.registerListener(socketOwner, "message_reaction_updated") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                if (payload.optString("scope", "private") != "private") return@launch
                val payloadChatId = payload.optString("chat_id", "").trim()
                if (payloadChatId != chatId) return@launch
                val messageId = payload.optString("message_id", "").trim()
                if (messageId.isBlank()) return@launch
                val reactionsJson = encodeMessageReactions(parseMessageReactionsFromPayload(payload))
                chatRepository.updateMessageReactionsByMessageId(messageId, reactionsJson)
                loadMessages()
            }
        }

        appSocketManager.registerListener(socketOwner, "deleted_messages_status") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                if (payload.optString("chat_id", "") != chatId) return@launch
                val messageIds = payload.optJsonArray("message_ids") ?: return@launch
                for (index in 0 until messageIds.size) {
                    val messageId = messageIds.optString(index, "").trim()
                    if (messageId.isNotBlank()) {
                        chatRepository.deleteMessageByMessageId(messageId)
                        clearMessageStatus(messageId)
                    }
                }
                loadMessages()
            }
        }

        appSocketManager.registerListener(socketOwner, "user_status") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                val username = payload.optString("username")
                if (username == chatId) {
                    val online = payload.optBoolean("online", false)
                    _isPeerOnline.value = online
                    pushSocketDebugLog("Peer status updated")
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "user_public_key_updated") { args ->
            viewModelScope.launch {
                val payload = payloadReader.read(args) ?: return@launch
                val updatedUsername = payload.optString("username", "")
                if (updatedUsername != chatId) return@launch

                pushSocketDebugLog("Peer key updated. Refreshing public key...")
                getReceiverPublicKey()
            }
        }
    }

    private fun JsonObject.peerProof() =
        com.dino.message.corefeature.data.socket.TextSubmission.validBinding(optString("peer_binding", ""))

    private suspend fun handleIncomingMessage(payload: JsonObject): Boolean {
        val sender = payload.optString("from")
        val messageId = payload.optString("message_id", "").ifBlank { null }

        if (sender.isBlank() || messageId == null) return false
        val encryptedMessage = payload.optString("message")
        val encryptedKey = payload.optString("encrypted_key")
        val timestamp = payload.optString("timestamp", "")
        val type = payload.optString("type", "text")
        val attachmentObj = payload.optJsonObject("attachment")
        val replyToMessageId = payload.optString("reply_to_message_id", "").ifBlank { null }
        val replyToSender = payload.optString("reply_to_sender", "").ifBlank { null }
       val encryptedReplyPreview = payload.optString("encrypted_reply_preview", "").ifBlank { null }
        val encryptedReplyKey = payload.optString("encrypted_reply_key", "").ifBlank { null }

        val replyDecryptKey = encryptedReplyKey ?: encryptedKey
        val reactionsJson = encodeMessageReactions(parseMessageReactionsFromPayload(payload))
        val decryptedReplyPreview = if (encryptedReplyPreview != null && replyDecryptKey.isNotBlank()) {
           try {
               val privateKey = spref.getPrivateKey() ?: ""
                messageCrypto.decryptMessage(
                    encryptedMessage = encryptedReplyPreview,
                    encryptedAesKey = replyDecryptKey,
                    privateKey = messageCrypto.decodePrivateKey(privateKey),
                )
           } catch (e: Exception) { null }
        } else null

        val targetChatId = sender

        if (attachmentObj != null) {
            val attachmentType = attachmentObj.optString("type", "")
            val isPlaintextStoryMessage = isServerPlaintextStoryMessage(attachmentType, encryptedKey)
            val storyMediaUrl = attachmentObj.optString("story_media_url", "").ifBlank { null }
            val storyMediaType = attachmentObj.optString("story_media_type", "").ifBlank { null }
            val storyLink = attachmentObj.optString("story_link", "").ifBlank { null }
            val storyReferencePreview = attachmentObj.optJsonObject("story_reference_preview")
            val fallbackStoryMediaUrl = storyReferencePreview
                ?.optString("media_url", "")
                ?.ifBlank { null }
            val fallbackStoryId = storyReferencePreview
                ?.optLong("story_id")
                ?.takeIf { it > 0L }
            val storyId = attachmentObj.optLong("story_id").takeIf { it > 0L } ?: fallbackStoryId
            val resolvedAttachmentUrl = if (isPlaintextStoryMessage) {
                storyMediaUrl
                    ?: fallbackStoryMediaUrl
                    ?: attachmentObj.optString("url", "").ifBlank { null }
            } else {
                attachmentObj.optString("url", "").ifBlank { null }
            }
            val resolvedAttachmentMimeType = if (isPlaintextStoryMessage) {
                storyMediaType ?: attachmentObj.optString("mime_type", "").ifBlank { null }
            } else {
                attachmentObj.optString("mime_type", "").ifBlank { null }
            }
            val resolvedAttachmentFileName = if (isPlaintextStoryMessage) {
                storyLink ?: storyId?.toString() ?: attachmentObj.optString("file_name", "").ifBlank { null }
            } else {
                attachmentObj.optString("file_name", "").ifBlank { null }
            }
            val decryptedCaption = if (encryptedMessage.isNotBlank() && encryptedKey.isNotBlank()) {
                try {
                    val privateKey = spref.getPrivateKey() ?: ""
                    messageCrypto.decryptMessage(
                        encryptedMessage = encryptedMessage,
                        encryptedAesKey = encryptedKey,
                        privateKey = messageCrypto.decodePrivateKey(privateKey),
                    )
                } catch (e: Exception) {
                    if (isPlaintextStoryMessage) encryptedMessage else return false
                }
            } else if (isPlaintextStoryMessage) {
                encryptedMessage
            } else {
                ""
            }

            saveMessageToDb(
                MessageEntity(
                    messageId = messageId,
                    peerBinding = payload.peerProof(),
                    senderOrReceiver = sender,
                    chatId = targetChatId,
                    content = decryptedCaption,
                    timestamp = timestamp,
                    messageType = type,
                    attachmentType = attachmentType.ifBlank { null },
                    attachmentUrl = resolvedAttachmentUrl,
                    attachmentMimeType = resolvedAttachmentMimeType,
                    attachmentFileName = resolvedAttachmentFileName,
                    attachmentSizeBytes = attachmentObj.optLong("size_bytes", 0),
                    replyToMessageId = replyToMessageId,
                    replyToSender = replyToSender,
                    replyPreview = decryptedReplyPreview,
                    reactionsJson = reactionsJson,
                )
            )
        } else {
            if (encryptedMessage.isBlank() || encryptedKey.isBlank()) {
                pushSocketDebugLog("Incoming message payload missing fields")
                return false
            }
            return decryptAndSaveMessage(
                messageId = messageId,
                sender = sender,
                peerBinding = payload.peerProof(),
                encryptedMessage = encryptedMessage,
                encryptedKey = encryptedKey,
                timestamp = timestamp,
                targetChatId = targetChatId,
                messageType = type,
                replyToMessageId = replyToMessageId,
                replyToSender = replyToSender,
                replyPreview = decryptedReplyPreview,
                reactionsJson = reactionsJson,
            )
        }
        return true
    }

    private fun requestPeerStatus() {
        appSocketManager.emit(
            "get_user_status",
            buildJsonObject {
                put("username", chatId)
            }
        )
        pushSocketDebugLog("Requested status")
    }

    private fun generateClientMessageId(): String = Uuid.random().toString()

    private fun trackPendingSentMessage(clientMessageId: String, pendingMessage: MessageEntity) {
        if (!pendingSentMessagesByClientId.containsKey(clientMessageId)) {
            pendingSentMessageOrder.addLast(clientMessageId)
        }
        pendingSentMessagesByClientId[clientMessageId] = pendingMessage
    }

    private fun addPendingVisibleMessage(clientMessageId: String, pendingMessage: MessageEntity) {
        pendingVisibleMessagesByClientId[clientMessageId] = pendingMessage
        pendingMessage.messageId?.let { id ->
            _messageDeliveryStatuses.value = _messageDeliveryStatuses.value + (id to MessageDeliveryStatus.PENDING)
        }
        refreshVisibleMessages()
    }

    private fun removePendingVisibleMessage(clientMessageId: String) {
        val removed = pendingVisibleMessagesByClientId.remove(clientMessageId)
        removed?.messageId?.let { clearMessageStatus(it) }
        if (removed != null) {
            refreshVisibleMessages()
        }
    }

    private fun markPendingMessageFailed(clientMessageId: String) {
        pendingSentMessagesByClientId.remove(clientMessageId)
        pendingSentMessageOrder.remove(clientMessageId)

        val pendingVisible = pendingVisibleMessagesByClientId[clientMessageId] ?: return
        val pendingMessageId = pendingVisible.messageId ?: return
        val updated = _messageDeliveryStatuses.value.toMutableMap()
        updated[pendingMessageId] = MessageDeliveryStatus.FAILED
        _messageDeliveryStatuses.value = updated
        refreshVisibleMessages()
    }

    private fun refreshVisibleMessages() {
        _messages.value = mergeDbAndPendingMessages(latestDbMessages)
    }

    private fun mergeDbAndPendingMessages(dbMessages: List<MessageEntity>): List<MessageEntity> {
        val window = historyWindow ?: return emptyList()
        if (currentPartition() != partition) return emptyList()
        if (pendingVisibleMessagesByClientId.isEmpty()) {
            return dbMessages
        }
        return (dbMessages + pendingVisibleMessagesByClientId.values.filter { window.acceptsPending(it.peerBinding) })
            .sortedWith(
                compareByDescending<MessageEntity> { parseMessageTimestamp(it.timestamp) }
                    .thenByDescending { it.messageId.orEmpty() }
                    .thenByDescending { it.id }
            )
    }

    private fun parseMessageTimestamp(value: String): Instant {
        if (value.isBlank()) return epoch
        return try {
            Instant.parse(value)
        } catch (_: IllegalArgumentException) {
            epoch
        }
    }

    private fun nextPendingMessageTimestamp(): Instant {
        val latestKnownInstant = (
            latestDbMessages.asSequence().map { parseMessageTimestamp(it.timestamp) } +
                pendingVisibleMessagesByClientId.values.asSequence().map { parseMessageTimestamp(it.timestamp) }
            )
            .maxOrNull()
            ?: epoch

        val now = Clock.System.now()
        var candidate = if (latestKnownInstant > now) {
            latestKnownInstant + 1.milliseconds
        } else {
            now
        }
        if (candidate <= lastPendingMessageTimestamp) {
            candidate = lastPendingMessageTimestamp + 1.milliseconds
        }
        lastPendingMessageTimestamp = candidate
        return candidate
    }

    private fun resolvePendingMessagesFromHistory(historyMessages: List<PrivateHistoryMessage>) {
        if (pendingVisibleMessagesByClientId.isEmpty()) return

        val correlations = HistoryPendingCorrelationResolver.resolve(
            historyMessages = historyMessages,
            currentUsername = currentUsername,
        )
        if (correlations.isEmpty()) return

        var hasPendingChanges = false
        correlations.forEach { correlation ->
            val pendingVisible = pendingVisibleMessagesByClientId[correlation.clientMessageId] ?: return@forEach
            if (pendingVisible.chatId != chatId) return@forEach

            pendingSentMessagesByClientId.remove(correlation.clientMessageId)
            pendingSentMessageOrder.remove(correlation.clientMessageId)
            pendingVisibleMessagesByClientId.remove(correlation.clientMessageId)?.messageId?.let {
                clearMessageStatus(it)
            }
            markMessageAsSent(correlation.messageId)
            hasPendingChanges = true
        }

        if (hasPendingChanges) {
            refreshVisibleMessages()
        }
    }

    private fun timestampsAreClose(first: Instant, second: Instant): Boolean {
        if (first == epoch || second == epoch) return false
        return (second - first).absoluteValue.inWholeSeconds <= 180
    }

    private fun resolvePendingVisibleMessagesFromDb(dbMessages: List<MessageEntity>) {
        if (pendingVisibleMessagesByClientId.isEmpty()) return

        val pendingCandidates = pendingVisibleMessagesByClientId.toMap()
        val unmatchedOutgoingMessages = dbMessages
            .filter { message ->
                !message.messageId.isNullOrBlank() &&
                    message.senderOrReceiver == currentUsername &&
                    message.chatId == chatId
            }
            .toMutableList()

        val resolvedClientIds = mutableListOf<String>()

        pendingCandidates.forEach { (clientMessageId, pendingMessage) ->
            val pendingTimestamp = parseMessageTimestamp(pendingMessage.timestamp)
            val matchIndex = unmatchedOutgoingMessages.indexOfFirst { dbMessage ->
                dbMessage.messageType == pendingMessage.messageType &&
                    dbMessage.content == pendingMessage.content &&
                    dbMessage.attachmentType == pendingMessage.attachmentType &&
                    dbMessage.attachmentUrl == pendingMessage.attachmentUrl &&
                    timestampsAreClose(
                        parseMessageTimestamp(dbMessage.timestamp),
                        pendingTimestamp
                    )
            }
            if (matchIndex < 0) return@forEach

            val matchedMessage = unmatchedOutgoingMessages.removeAt(matchIndex)
            resolvedClientIds.add(clientMessageId)
            pendingSentMessagesByClientId.remove(clientMessageId)
            pendingSentMessageOrder.remove(clientMessageId)
            matchedMessage.messageId?.let { markMessageAsSent(it) }
        }

        if (resolvedClientIds.isEmpty()) return

        resolvedClientIds.forEach { clientMessageId ->
            pendingVisibleMessagesByClientId[clientMessageId]?.messageId?.let { clearMessageStatus(it) }
            pendingVisibleMessagesByClientId.remove(clientMessageId)
        }
    }

    private fun schedulePendingHistoryReconcile(clientMessageId: String) {
        viewModelScope.launch {
            kotlinx.coroutines.delay(1500)
            if (!pendingVisibleMessagesByClientId.containsKey(clientMessageId)) {
                return@launch
            }
            if (!appSocketManager.isConnected()) {
                return@launch
            }
            historyMutex.withLock {
                if (!pendingVisibleMessagesByClientId.containsKey(clientMessageId)) {
                    return@withLock
                }
                pushSocketDebugLog("Reconciling pending message via history sync")
                fetchPrivateHistoryPage(before = null)
            }
        }
    }

    private fun consumePendingSentMessage(clientMessageId: String?): PendingSentResolution? {
        val resolved = ClientMessageCorrelationResolver.consumePending(
            pendingByClientId = pendingSentMessagesByClientId,
            pendingOrder = pendingSentMessageOrder,
            clientMessageId = clientMessageId,
        ) ?: return null
        return PendingSentResolution(
            clientMessageId = resolved.clientMessageId,
            message = resolved.item,
        )
    }

    private fun disconnectSocket() {
        appSocketManager.unregisterOwner(socketOwner)
    }

    private suspend fun decryptAndSaveMessage(
        messageId: String?,
        sender: String,
        peerBinding: String?,
        encryptedMessage: String,
        encryptedKey: String,
        timestamp: String,
        targetChatId: String = chatId,
        messageType: String = "text",
        replyToMessageId: String? = null,
        replyToSender: String? = null,
        replyPreview: String? = null,
        reactionsJson: String? = null,
    ): Boolean {
        try {
            val privateKey = spref.getPrivateKey() ?: return false
            val decryptedMsg = messageCrypto.decryptMessage(
                encryptedMessage = encryptedMessage,
                encryptedAesKey = encryptedKey,
                privateKey = messageCrypto.decodePrivateKey(privateKey)
            )
            appLogger.debug(TAG, "Message decrypted")

            saveMessageToDb(
                MessageEntity(
                    messageId = messageId,
                    peerBinding = peerBinding,
                    senderOrReceiver = sender,
                    chatId = targetChatId,
                    content = decryptedMsg,
                    timestamp = timestamp,
                    messageType = messageType,
                    replyToMessageId = replyToMessageId,
                    replyToSender = replyToSender,
                    replyPreview = replyPreview,
                    reactionsJson = reactionsJson,
                )
            )
            return true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            appLogger.warning(TAG, "Incoming message could not be decrypted or persisted")
            _decryptionError.value = PRIVATE_DECRYPTION_FALLBACK
            return false
        }
    }

    private fun extractStoryIdFromAttachment(message: MessageEntity): Long? {
        val directId = message.attachmentFileName
            ?.trim()
            ?.toLongOrNull()
            ?.takeIf { it > 0L }
        if (directId != null) return directId

        val storyLink = message.attachmentFileName
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: return null

        return runCatching {
            Url(storyLink).encodedPath.decodeURLPart()
                .split('/')
                .filter { it.isNotBlank() }
                .lastOrNull()
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
        }.getOrNull()
    }

    override fun clear() {
        activeChatState.clearActiveChat()
        pendingVisibleMessagesByClientId.clear()
        voiceRecorder?.release()
        disconnectSocket()
        super.clear()
    }
}
