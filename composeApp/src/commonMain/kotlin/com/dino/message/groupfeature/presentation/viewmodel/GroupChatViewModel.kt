@file:OptIn(kotlin.time.ExperimentalTime::class, kotlin.uuid.ExperimentalUuidApi::class)

package com.dino.message.groupfeature.presentation.viewmodel

import com.dino.message.corefeature.data.upload.AttachmentAdmission
import com.dino.message.corefeature.domain.session.visibleWhileLoggedIn
import kotlinx.coroutines.flow.stateIn
import com.dino.message.groupfeature.data.remote.dto.GroupHistoryMessageDto
import com.dino.message.groupfeature.data.remote.dto.toDomain
import com.dino.message.corefeature.data.socket.projectInbox

import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.corefeature.data.upload.MediaSubmissionOutbox
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import com.dino.message.chatfeature.domain.util.encodeMessageReactions
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.config.AppConfig
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.crypto.RsaPublicKey
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.notification.AppNotificationController
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.session.ActiveGroupState
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.corefeature.domain.util.LocalHistoryPaging
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.socket.RealtimeSocketEvents
import com.dino.message.corefeature.domain.socket.RealtimeSocketGateway
import com.dino.message.corefeature.domain.socket.RealtimeSocketPayloadReader
import com.dino.message.chatfeature.data.socket.optString
import com.dino.message.chatfeature.data.socket.optInt
import com.dino.message.chatfeature.data.socket.optLong
import com.dino.message.chatfeature.data.socket.optBoolean
import com.dino.message.chatfeature.data.socket.optJsonObject
import com.dino.message.chatfeature.data.socket.optJsonArray
import com.dino.message.chatfeature.data.socket.parseMessageReactionsFromPayload
import com.dino.message.chatfeature.data.socket.toSocketAttachment
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.chatfeature.domain.audio.MessageSoundPlayer
import com.dino.message.chatfeature.presentation.component.PlatformAudioRecorder
import com.dino.message.chatfeature.presentation.component.PlatformAudioRecorderFactory
import com.dino.message.groupfeature.domain.model.GroupMessageEntity
import com.dino.message.groupfeature.domain.model.GroupHistoryMessage
import com.dino.message.groupfeature.domain.model.Group
import com.dino.message.groupfeature.domain.model.GroupOnlineUser
import com.dino.message.groupfeature.domain.repository.GroupRepository
import com.dino.message.groupfeature.domain.usecase.GetGroupDetailUseCase
import com.dino.message.groupfeature.domain.usecase.UploadGroupAttachmentUseCase
import com.dino.message.groupfeature.domain.usecase.SaveGroupMessageUseCase
import com.dino.message.groupfeature.domain.usecase.GetGroupMessagesFromDbUseCase
import com.dino.message.threadfeature.domain.usecase.IsTrackInPlaylistUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import com.dino.message.corefeature.presentation.navigation.AppRoute

class GroupChatViewModel constructor(
    uiEventBus: UiEventBus,
    private val spref: AuthSessionStore,
    private val getGroupDetailUseCase: GetGroupDetailUseCase,
    private val mediaOutbox: MediaSubmissionOutbox,
    private val payloadReader: RealtimeSocketPayloadReader,
    private val uploadGroupAttachmentUseCase: UploadGroupAttachmentUseCase,
    private val saveGroupMessageUseCase: SaveGroupMessageUseCase,
    private val getGroupMessagesFromDbUseCase: GetGroupMessagesFromDbUseCase,
    private val isTrackInPlaylistUseCase: IsTrackInPlaylistUseCase,
    private val groupRepository: GroupRepository,
    appSocketManager: RealtimeSocketGateway,
    private val appNotificationController: AppNotificationController,
    private val stringResolver: StringResolver,
    private val appConfig: AppConfig,
    private val appClock: AppClock,
    private val appLogger: AppLogger,
    private val activeGroupState: ActiveGroupState,
    private val audioRecorderFactory: PlatformAudioRecorderFactory,
    private val messageCrypto: MessageCrypto,
    private val messageSoundPlayer: MessageSoundPlayer,
    val groupId: Int,
    groupName: String?,
    val isPublicRoom: Boolean,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    companion object {
        private const val TAG = "GroupChatVM"
        private const val HISTORY_PAGE_SIZE = 50
        private const val LOCAL_DB_PAGE_SIZE = 100
        private val HISTORY_STALE_AFTER = 2.minutes
        private const val GROUP_DECRYPTION_FALLBACK = "This message can’t be opened on this device."
    }

    private data class MemberKeySnapshot(
        val decodedKeys: Map<String, RsaPublicKey>,
        val profileImages: Map<String, String?>,
        val profileImageShapes: Map<String, String?>,
        val memberBadges: Map<String, String?>,
        val memberIds: Map<String, Int>,
    )

    val groupName: String = groupName ?: "Group"

    private val currentUsername: String = spref.getUsername() ?: ""

    private val login = spref.loginIdentity()
    private val partition = spref.messagingAccount().orEmpty()
    internal fun composerActive() = currentPartition() == partition
    private fun currentPartition() = spref.messagingAccount()?.takeIf { login === spref.loginIdentity() }
    private val appSocketManager = com.dino.message.corefeature.domain.socket.ConversationGateway(appSocketManager) {
        currentPartition() == partition
    }
    internal val pendingPreviews = com.dino.message.chatfeature.presentation.viewmodel.PendingPreviews()
    val submissions by lazy {
        spref.visibleWhileLoggedIn(login, partition, appSocketManager.submissions(partition, "group:$groupId"))
    }

    fun resolveSubmission(item: com.dino.message.corefeature.data.socket.PendingSubmission, cancel: Boolean) {
        viewModelScope.launch {
            if (currentPartition() == partition) appSocketManager.resolveSubmission(partition, item.queueId, cancel)
        }
    }

    private val _messages = MutableStateFlow<List<GroupMessageEntity>>(emptyList())
    val messages: StateFlow<List<GroupMessageEntity>> = spref.visibleWhileLoggedIn(login, partition, _messages)
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

    private val _messageDeliveryStatuses = MutableStateFlow<Map<String, MessageDeliveryStatus>>(emptyMap())
    val messageDeliveryStatuses: StateFlow<Map<String, MessageDeliveryStatus>> = _messageDeliveryStatuses.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingOlderHistory = MutableStateFlow(false)
    val isLoadingOlderHistory: StateFlow<Boolean> = _isLoadingOlderHistory.asStateFlow()

    private val _canLoadOlderHistory = MutableStateFlow(false)
    val canLoadOlderHistory: StateFlow<Boolean> = _canLoadOlderHistory.asStateFlow()

    private val _isUploading = MutableStateFlow(false)
    val isUploading: StateFlow<Boolean> = _isUploading.asStateFlow()

    private val _uploadError = MutableStateFlow<String?>(null)
    val uploadError: StateFlow<String?> = _uploadError.asStateFlow()

    private val _socketError = MutableStateFlow<String?>(null)
    val socketError: StateFlow<String?> = _socketError.asStateFlow()

    private val _isLeavingGroup = MutableStateFlow(false)
    val isLeavingGroup: StateFlow<Boolean> = _isLeavingGroup.asStateFlow()

    private val _exitChatReason = MutableStateFlow<String?>(null)
    val exitChatReason: StateFlow<String?> = _exitChatReason.asStateFlow()

    private val _decryptionError = MutableStateFlow<String?>(null)
    val decryptionError: StateFlow<String?> = _decryptionError.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingDurationMs = MutableStateFlow(0L)
    val recordingDurationMs: StateFlow<Long> = _recordingDurationMs.asStateFlow()

    private val _replyingTo = MutableStateFlow<GroupMessageEntity?>(null)
    val replyingTo: StateFlow<GroupMessageEntity?> = _replyingTo.asStateFlow()

    private val _memberProfileImageUrls = MutableStateFlow<Map<String, String?>>(emptyMap())
    val memberProfileImageUrls: StateFlow<Map<String, String?>> = _memberProfileImageUrls.asStateFlow()
    private val _memberProfileImageShapes = MutableStateFlow<Map<String, String?>>(emptyMap())
    val memberProfileImageShapes: StateFlow<Map<String, String?>> = _memberProfileImageShapes.asStateFlow()
    private val _memberBadges = MutableStateFlow<Map<String, String?>>(emptyMap())
    val memberBadges: StateFlow<Map<String, String?>> = _memberBadges.asStateFlow()

    private val _onlineGroupUsers = MutableStateFlow<List<GroupOnlineUser>>(emptyList())
    val onlineGroupUsers: StateFlow<List<GroupOnlineUser>> = _onlineGroupUsers.asStateFlow()

    private val _typingGroupUsers = MutableStateFlow<List<GroupOnlineUser>>(emptyList())
    val typingGroupUsers: StateFlow<List<GroupOnlineUser>> = _typingGroupUsers.asStateFlow()

    private var voiceRecorder: PlatformAudioRecorder? = null
    private var recordingTimerJob: kotlinx.coroutines.Job? = null
    private var composerTypingStopJob: kotlinx.coroutines.Job? = null
    private var typingHeartbeatJob: kotlinx.coroutines.Job? = null
    private var mainThreadWatchdogJob: kotlinx.coroutines.Job? = null
    private var mainThreadHeartbeatJob: kotlinx.coroutines.Job? = null
    private var lastMainThreadHeartbeatMs: Long = 0L
    private var mainThreadStallReported = false

    private val socketOwner = "GroupChatViewModel-$groupId-${com.dino.message.corefeature.data.remote.util.CommonUuid.randomUuidString()}"
    private val messagesMutex = Mutex()
    private val historyMutex = Mutex()
    private var groupHistoryCursorInitialized = false
    private var groupHistoryHasMore = false
    private var groupHistoryNextBefore: String? = null
    private var loadedLocalMessageCount = 0
    private var totalLocalMessageCount = 0

    private var memberPublicKeys: Map<String, RsaPublicKey> = emptyMap()
    private var memberIdsByUsername: Map<String, Int> = emptyMap()
    private var hasLoggedMissingEncryptedGroupKey = false
    private var hasLoggedMissingPrivateKey = false
    private var lastGroupDecryptFailureSignature: String? = null
    private var isTypingEmitted = false
    private val typingUsersByUsername = mutableMapOf<String, GroupOnlineUser>()
    private val typingExpiryJobsByUsername = mutableMapOf<String, kotlinx.coroutines.Job>()

    private fun observeInbox() = viewModelScope.launch {
        val projection = appSocketManager.inboxProjection ?: return@launch
        projection.projectInbox(partition, "group:$groupId", ::currentPartition, { loadMessagesFromDb() }) { row, json ->
            if (row.ciphertext.isEmpty()) {
                groupRepository.deleteGroupMessageByMessageId(row.id)
                clearMessageStatus(row.id)
            } else {
                val history = json.decodeFromString<GroupHistoryMessageDto>(row.ciphertext).toDomain()
                check(history.messageId == row.id)
                val entity = withContext(Dispatchers.Default) { mapHistoryMessageToEntity(history) } ?: return@projectInbox false
                if (currentPartition() != partition || entity.content == GROUP_DECRYPTION_FALLBACK) return@projectInbox false
                groupRepository.upsertGroupMessagesByMessageId(listOf(entity))
                if (entity.sender == currentUsername) {
                    val status = json.parseToJsonElement(row.ciphertext) as JsonObject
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
        if (!isPublicRoom) observeInbox()
        activeGroupState.setActiveGroup(groupId)
        appNotificationController.clearGroupChat(groupId)
        startMainThreadWatchdogIfDebug()
        loadMessagesFromDb(resetPaging = true)
        viewModelScope.launch {
            syncHistoryOnOpen()
        }
        loadGroupDetailAndConnect()
    }

    fun getMyUsername(): String = currentUsername

    private fun loadMessagesFromDb(resetPaging: Boolean = false) = viewModelScope.launch {
        try {
            messagesMutex.withLock {
                val dbMessages = loadGroupMessagesFromDb(resetPaging = resetPaging)
                onGroupMessagesLoaded(dbMessages)
            }
        } catch (e: Exception) {
            appLogger.error(TAG, "Failed to load messages from DB", e)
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

            if (!groupHistoryHasMore) {
                updateCanLoadOlderHistoryFlag()
                return@withLock
            }

            val beforeCursor = groupHistoryNextBefore
                ?: oldestTimestampFromMessages(_messages.value)
                ?: run {
                    groupHistoryHasMore = false
                    updateCanLoadOlderHistoryFlag()
                    return@withLock
                }

            _isLoadingOlderHistory.value = true
            fetchGroupHistoryPage(before = beforeCursor)
            _isLoadingOlderHistory.value = false
        }
    }

    private suspend fun syncHistoryOnOpen() {
        historyMutex.withLock {
            val localMessages = groupRepository.getGroupMessagesFromDb(groupId = groupId, limit = 1, offset = 0)
            if (!shouldRefreshLatestHistory(localMessages)) {
                return
            }
            fetchGroupHistoryPage(before = null)
        }
    }

    private suspend fun fetchGroupHistoryPage(before: String?) {
        when (
            val result = groupRepository.getGroupHistory(
                groupId = groupId,
                limit = HISTORY_PAGE_SIZE,
                before = before,
            )
        ) {
            is Resource.Success -> {
                val page = result.data
                val mappedMessages = withContext(Dispatchers.Default) {
                    page.messages.mapNotNull { historyMessage ->
                        mapHistoryMessageToEntity(historyMessage)
                    }
                }
                if (currentPartition() != partition) return
                if (mappedMessages.isNotEmpty()) {
                    groupRepository.upsertGroupMessagesByMessageId(mappedMessages)
                }
                updateGroupHistoryCursor(page.hasMore, page.nextBefore, mappedMessages)
                loadMessagesFromDb()
            }
            is Resource.Error -> {
                val errorText = result.message.resolveWith(stringResolver)
                appLogger.warning(TAG, "History fetch failed")
            }
            is Resource.Loading -> Unit
        }
    }

    private fun seedGroupHistoryCursorFromLocal(localMessages: List<GroupMessageEntity>) {
        val oldestTimestamp = oldestTimestampFromMessages(localMessages)
        if (!groupHistoryCursorInitialized) {
            groupHistoryHasMore = !oldestTimestamp.isNullOrBlank()
            groupHistoryCursorInitialized = true
        }
        if (!oldestTimestamp.isNullOrBlank()) {
            groupHistoryNextBefore = oldestTimestamp
        }
        if (groupHistoryHasMore && groupHistoryNextBefore.isNullOrBlank()) {
            groupHistoryHasMore = false
        }
        updateCanLoadOlderHistoryFlag()
    }

    private fun shouldRefreshLatestHistory(localMessages: List<GroupMessageEntity>): Boolean {
        val newestTimestamp = newestTimestampFromMessages(localMessages) ?: return true
        val newestInstant = runCatching { Instant.parse(newestTimestamp) }.getOrNull() ?: return true
        val age = Clock.System.now() - newestInstant
        return age > HISTORY_STALE_AFTER
    }

    private fun updateGroupHistoryCursor(
        hasMore: Boolean,
        nextBefore: String?,
        mergedMessages: List<GroupMessageEntity>,
    ) {
        groupHistoryCursorInitialized = true
        groupHistoryHasMore = hasMore
        groupHistoryNextBefore = nextBefore?.takeIf { it.isNotBlank() }
            ?: oldestTimestampFromMessages(mergedMessages)
            ?: groupHistoryNextBefore
        if (groupHistoryHasMore && groupHistoryNextBefore.isNullOrBlank()) {
            groupHistoryHasMore = false
        }
        updateCanLoadOlderHistoryFlag()
    }

    private suspend fun loadGroupMessagesFromDb(resetPaging: Boolean): List<GroupMessageEntity> {
        val previouslyLoadedCount = loadedLocalMessageCount
        val previousTotalCount = totalLocalMessageCount
        totalLocalMessageCount = groupRepository.getGroupMessageCount(groupId)
        val queryLimit = LocalHistoryPaging.resolveQueryLimit(
            resetPaging = resetPaging,
            previouslyLoadedCount = previouslyLoadedCount,
            previousTotalCount = previousTotalCount,
            currentTotalCount = totalLocalMessageCount,
            pageSize = LOCAL_DB_PAGE_SIZE,
        )
        var dbMessages: List<GroupMessageEntity> = emptyList()
        if (queryLimit > 0) {
            getGroupMessagesFromDbUseCase.execute(groupId = groupId, limit = queryLimit, offset = 0).collect { loaded ->
                dbMessages = loaded
            }
        }
        loadedLocalMessageCount = queryLimit
        _messages.value = dbMessages
        seedGroupHistoryCursorFromLocal(dbMessages)
        return dbMessages
    }

    private suspend fun loadOlderMessagesFromLocalIfAvailable(): Boolean {
        if (loadedLocalMessageCount >= totalLocalMessageCount) {
            return false
        }
        loadedLocalMessageCount = (loadedLocalMessageCount + LOCAL_DB_PAGE_SIZE).coerceAtMost(totalLocalMessageCount)
        val dbMessages = loadGroupMessagesFromDb(resetPaging = false)
        onGroupMessagesLoaded(dbMessages)
        return true
    }

    private suspend fun onGroupMessagesLoaded(dbMessages: List<GroupMessageEntity>) {
        syncOutgoingStatuses(dbMessages)
        requestDeliveredStatuses(dbMessages)
        requestSeenStatuses(dbMessages)
        requestDeletedStatuses(dbMessages)
    }

    private fun updateCanLoadOlderHistoryFlag() {
        val hasMoreLocal = loadedLocalMessageCount < totalLocalMessageCount
        _canLoadOlderHistory.value = hasMoreLocal || groupHistoryHasMore
    }

    private fun newestTimestampFromMessages(messages: List<GroupMessageEntity>): String? {
        return messages.firstOrNull { it.messageId.isNotBlank() && it.timestamp.isNotBlank() }?.timestamp
    }

    private fun oldestTimestampFromMessages(messages: List<GroupMessageEntity>): String? {
        return messages.lastOrNull { it.messageId.isNotBlank() && it.timestamp.isNotBlank() }?.timestamp
    }

    private suspend fun mapHistoryMessageToEntity(
        historyMessage: GroupHistoryMessage,
    ): GroupMessageEntity? {
        val sender = historyMessage.from.trim()
        if (sender.isBlank()) return null

        val resolvedEncryptedKeys = resolveEncryptedKeys(
            encryptedKeys = historyMessage.encryptedKeys,
            encryptedKey = historyMessage.encryptedKey,
        )
        val decryptedContent = decryptGroupMessage(
            encryptedMessage = historyMessage.message,
            encryptedKeys = resolvedEncryptedKeys,
        )
        val decryptedReplyPreview = historyMessage.encryptedReplyPreview?.let { encryptedReply ->
            decryptGroupMessage(
                encryptedMessage = encryptedReply,
                encryptedKeys = resolvedEncryptedKeys,
            )
        }

        return GroupMessageEntity(
            messageId = historyMessage.messageId,
            groupId = groupId,
            sender = sender,
            content = decryptedContent,
            timestamp = historyMessage.timestamp,
            messageType = historyMessage.type,
            attachmentType = historyMessage.attachment?.type,
            attachmentUrl = historyMessage.attachment?.url,
            attachmentMimeType = historyMessage.attachment?.mimeType,
            attachmentFileName = historyMessage.attachment?.fileName,
            attachmentSizeBytes = historyMessage.attachment?.sizeBytes,
            replyToMessageId = historyMessage.replyToMessageId,
            replyToSender = historyMessage.replyToSender,
            replyPreview = decryptedReplyPreview,
            reactionsJson = encodeMessageReactions(historyMessage.reactions) ?: "[]",
        )
    }

    private fun syncOutgoingStatuses(dbMessages: List<GroupMessageEntity>) {
        if (dbMessages.isEmpty()) return
        val updated = _messageDeliveryStatuses.value.toMutableMap()
        dbMessages.forEach { message ->
            if (message.sender == currentUsername) {
                val existingStatus = updated[message.messageId]
                updated[message.messageId] = when {
                    message.isSeen || existingStatus == MessageDeliveryStatus.SEEN ->
                        MessageDeliveryStatus.SEEN
                    existingStatus == MessageDeliveryStatus.DELIVERED ->
                        MessageDeliveryStatus.DELIVERED
                    else ->
                        MessageDeliveryStatus.SENT
                }
            }
        }
        _messageDeliveryStatuses.value = updated
    }

    private fun markMessageAsSent(messageId: String?) {
        if (messageId.isNullOrBlank()) return
        val updated = _messageDeliveryStatuses.value.toMutableMap()
        updated.getOrPut(messageId) { MessageDeliveryStatus.SENT }
        _messageDeliveryStatuses.value = updated
    }

    private suspend fun markMessageAsSeen(messageId: String?) {
        if (messageId.isNullOrBlank()) return
        groupRepository.markGroupMessageSeenByMessageId(messageId)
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

    private fun requestDeliveredStatuses(messages: List<GroupMessageEntity> = _messages.value) {
        if (!appSocketManager.isConnected()) return

        val outgoingIds = messages
            .asSequence()
            .filter { it.sender == currentUsername }
            .map { it.messageId }
            .distinct()
            .toList()
        if (outgoingIds.isEmpty()) return

        appSocketManager.emit(
            "get_group_delivered_messages",
            buildJsonObject {
                put("group_id", groupId)
                put("message_ids", JsonArray(outgoingIds.map(::JsonPrimitive)))
            }
        )
    }

    private fun requestSeenStatuses(messages: List<GroupMessageEntity> = _messages.value) {
        if (!appSocketManager.isConnected()) return

        val pendingIds = messages
            .asSequence()
            .filter { it.sender == currentUsername }
            .filter { !it.isSeen }
            .map { it.messageId }
            .distinct()
            .toList()
        if (pendingIds.isEmpty()) return

        appSocketManager.emit(
            "get_group_seen_messages",
            buildJsonObject {
                put("group_id", groupId)
                put("message_ids", JsonArray(pendingIds.map(::JsonPrimitive)))
            }
        )
    }

    private fun requestDeletedStatuses(messages: List<GroupMessageEntity> = _messages.value) {
        if (!appSocketManager.isConnected()) return

        val existingIds = messages
            .map { it.messageId }
            .distinct()
        if (existingIds.isEmpty()) return

        appSocketManager.emit(
            "get_group_deleted_messages",
            buildJsonObject {
                put("group_id", groupId)
                put("message_ids", JsonArray(existingIds.map(::JsonPrimitive)))
            }
        )
    }

    private suspend fun saveMessageToDb(entity: GroupMessageEntity) {
        saveGroupMessageUseCase.execute(entity).collect { }
    }

    private fun loadGroupDetailAndConnect() = viewModelScope.launch {
        getGroupDetailUseCase.execute(groupId).collect { res ->
            when (res) {
                is Resource.Loading -> _isLoading.value = true
                is Resource.Success -> {
                    _isLoading.value = false
                    applyMemberPublicKeys(res.data)
                    refreshGroupOnlineUsersFromApi()
                    connectSocket()
                }
                is Resource.Error -> {
                    _isLoading.value = false
                    _socketError.value = res.message.resolveWith(stringResolver)
                }
            }
        }
    }

    private suspend fun applyMemberPublicKeys(group: Group) {
        val snapshot = withContext(Dispatchers.Default) {
            val keys = mutableMapOf<String, RsaPublicKey>()
            val profileImages = mutableMapOf<String, String?>()
            val profileImageShapes = mutableMapOf<String, String?>()
            val memberBadges = mutableMapOf<String, String?>()
            val memberIds = mutableMapOf<String, Int>()

            group.members?.forEach { member ->
                profileImages[member.username] = member.profileImageUrl
                profileImageShapes[member.username] = member.profileImageShape
                memberBadges[member.username] = member.badge
                memberIds[member.username] = member.id

                val pk = member.publicKey
                if (!pk.isNullOrBlank()) {
                    val decodedPublicKey = messageCrypto.decodePublicKeyOrNull(pk)
                    if (decodedPublicKey != null) {
                        keys[member.username] = decodedPublicKey
                    } else {
                        appLogger.warning(
                            TAG,
                            "Skipping unsupported public key format"
                        )
                    }
                }
            }

            MemberKeySnapshot(
                decodedKeys = keys,
                profileImages = profileImages,
                profileImageShapes = profileImageShapes,
                memberBadges = memberBadges,
                memberIds = memberIds,
            )
        }

        _memberProfileImageUrls.value = snapshot.profileImages
        _memberProfileImageShapes.value = snapshot.profileImageShapes
        _memberBadges.value = snapshot.memberBadges
        memberIdsByUsername = snapshot.memberIds
        memberPublicKeys = if (isPublicRoom) emptyMap() else snapshot.decodedKeys
        reconcileOnlineUsersWithKnownMembers(snapshot.profileImages, snapshot.memberIds)
        appLogger.debug(TAG, "Loaded ${snapshot.decodedKeys.size} member public keys for group $groupId")
    }

    private fun reconcileOnlineUsersWithKnownMembers(
        profileImagesByUsername: Map<String, String?> = _memberProfileImageUrls.value,
        memberIdsByUsernameSnapshot: Map<String, Int> = memberIdsByUsername,
    ) {
        val memberUsernames = profileImagesByUsername.keys
        if (memberUsernames.isEmpty()) {
            _onlineGroupUsers.value = emptyList()
            return
        }

        val normalized = _onlineGroupUsers.value
            .asSequence()
            .filter { memberUsernames.contains(it.username) }
            .map { onlineUser ->
                val fallbackId = memberIdsByUsernameSnapshot[onlineUser.username]?.toString().orEmpty()
                onlineUser.copy(
                    userId = onlineUser.userId.ifBlank { fallbackId },
                    profileImageUrl = onlineUser.profileImageUrl
                        ?: profileImagesByUsername[onlineUser.username],
                    profileImageShape = onlineUser.profileImageShape
                        ?: _memberProfileImageShapes.value[onlineUser.username],
                    badge = onlineUser.badge ?: _memberBadges.value[onlineUser.username],
                )
            }
            .distinctBy { it.username }
            .sortedBy { it.username }
            .toList()

        _onlineGroupUsers.value = normalized
    }

    private fun refreshMemberPublicKeysSilently() = viewModelScope.launch {
        getGroupDetailUseCase.execute(groupId).collect { res ->
            when (res) {
                is Resource.Success -> {
                    applyMemberPublicKeys(res.data)
                }
                is Resource.Error -> {
                    appLogger.warning(TAG, "Failed to refresh member keys")
                }
                is Resource.Loading -> Unit
            }
        }
    }

    private suspend fun decryptGroupMessage(
        encryptedMessage: String?,
        encryptedKeys: Map<String, String>?,
    ): String {
        if (encryptedMessage.isNullOrBlank()) return ""
        if (isPublicRoom) return encryptedMessage
        if (encryptedKeys.isNullOrEmpty()) return GROUP_DECRYPTION_FALLBACK

        val myEncryptedKey = encryptedKeys[currentUsername].orEmpty()
        if (myEncryptedKey.isBlank()) {
            if (!hasLoggedMissingEncryptedGroupKey) {
                appLogger.warning(TAG, "No encrypted key found")
                hasLoggedMissingEncryptedGroupKey = true
            }
            _decryptionError.value =
                GROUP_DECRYPTION_FALLBACK
            return GROUP_DECRYPTION_FALLBACK
        }

        return try {
            val privateKeyStr = spref.getPrivateKey() ?: run {
                if (!hasLoggedMissingPrivateKey) {
                    appLogger.warning(TAG, "Private key missing on device")
                    hasLoggedMissingPrivateKey = true
                }
                _decryptionError.value =
                    GROUP_DECRYPTION_FALLBACK
                return GROUP_DECRYPTION_FALLBACK
            }
            messageCrypto.decryptMessage(
                encryptedMessage = encryptedMessage,
                encryptedAesKey = myEncryptedKey,
                privateKey = messageCrypto.decodePrivateKey(privateKeyStr),
            )
        } catch (e: Exception) {
            val signature = "${e::class.simpleName}:${e.message.orEmpty()}"
            if (lastGroupDecryptFailureSignature != signature) {
                appLogger.error(TAG, "Failed to decrypt group message", e)
                lastGroupDecryptFailureSignature = signature
            }
            _decryptionError.value =
                GROUP_DECRYPTION_FALLBACK
            GROUP_DECRYPTION_FALLBACK
        }
    }

    private fun resolveEncryptedKeys(
        encryptedKeys: Map<String, String>?,
        encryptedKey: String?,
    ): Map<String, String>? {
        val resolvedMap = encryptedKeys
            ?.filterValues { it.isNotBlank() }
            ?.filterKeys { it.isNotBlank() }
            ?.takeIf { it.isNotEmpty() }
        if (resolvedMap != null) return resolvedMap

        val directKey = encryptedKey?.takeIf { it.isNotBlank() } ?: return null
        return mapOf(currentUsername to directKey)
    }

    private fun resolveEncryptedKeys(payload: JsonObject): Map<String, String>? {
        return resolveEncryptedKeys(
            encryptedKeys = payload.optJsonObject("encrypted_keys").toEncryptedKeysMap(),
            encryptedKey = payload.optString("encrypted_key", "").ifBlank { null },
        )
    }

    private fun connectSocket() {
        registerSocketListeners()
        val connectRequested = appSocketManager.connect()
        if (appSocketManager.isConnected()) {
            joinGroupAndRequestStatusSync()
        } else if (!connectRequested) {
            _socketError.value = "Unable to connect to chat server."
        }
    }

    private fun joinGroupAndRequestStatusSync() {
        if (!appSocketManager.isConnected()) return
        appSocketManager.emit("join_group", buildJsonObject { put("group_id", groupId) })
        requestGroupOnlineUsersFromSocket()
        requestDeliveredStatuses()
        requestSeenStatuses()
        requestDeletedStatuses()
    }

    private fun registerSocketListeners() {
        appSocketManager.registerListener(socketOwner, RealtimeSocketEvents.CONNECT) {
            appLogger.debug(TAG, "Socket connected, joining group room")
            joinGroupAndRequestStatusSync()
        }

        appSocketManager.registerListener(socketOwner, "group_joined") {
            appLogger.debug(TAG, "Joined group room $groupId")
            requestGroupOnlineUsersFromSocket()
        }

        appSocketManager.registerListener(socketOwner, "group_read_state_synced") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch
                if (payload.optInt("marked", 0) <= 0) return@launch
                historyMutex.withLock {
                    fetchGroupHistoryPage(before = null)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "group_online_users") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch
                applyOnlineUsersSnapshot(payload.optJsonArray("online_users"))
            }
        }

        appSocketManager.registerListener(socketOwner, "group_presence_changed") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch
                applyOnlinePresenceDelta(payload)
            }
        }

        appSocketManager.registerListener(socketOwner, "group_typing") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch
                handleIncomingGroupTyping(payload)
            }
        }

        appSocketManager.registerListener(socketOwner, "pending_group_messages") { args ->
            viewModelScope.launch {
                try {
                    val obj = parseSocketPayload(args) ?: return@launch

                    val pendingGroupId = obj.optInt("group_id", -1)
                    if (pendingGroupId != groupId) return@launch

                    val messagesArr: JsonArray = obj.optJsonArray("messages") ?: return@launch
                    appLogger.debug(TAG, "Received ${messagesArr.size} pending group messages for group $groupId")

                    val ackedIds = withContext(Dispatchers.Default) {
                        val processedIds = mutableListOf<String>()
                        repeat(messagesArr.size) { index ->
                            val item = messagesArr.optJsonObject(index) ?: return@repeat
                            val messageId = item.optString("message_id", "")
                            if (messageId.isBlank()) return@repeat
                            val sender = item.optString("from", "")
                            val encryptedMessage = item.optString("message", "")
                            val type = item.optString("type", "text")
                            val timestamp = item.optString("timestamp", "")
                            val resolvedEncryptedKeys = resolveEncryptedKeys(item)

                            val decryptedContent = decryptGroupMessage(
                                encryptedMessage = encryptedMessage,
                                encryptedKeys = resolvedEncryptedKeys,
                            )

                            val attachmentObj = item.optJsonObject("attachment")

                            val decryptedReplyPreview = run {
                                val encReply = item.optString("encrypted_reply_preview").ifBlank { null }
                                if (encReply != null) {
                                    decryptGroupMessage(
                                        encryptedMessage = encReply,
                                        encryptedKeys = resolvedEncryptedKeys,
                                    )
                                } else null
                            }

                            val entity = GroupMessageEntity(
                                messageId = messageId,
                                groupId = groupId,
                                sender = sender,
                                content = decryptedContent,
                                timestamp = timestamp,
                                messageType = type,
                                attachmentType = attachmentObj?.optString("type"),
                                attachmentUrl = attachmentObj?.optString("url"),
                                attachmentMimeType = attachmentObj?.optString("mime_type"),
                                attachmentFileName = attachmentObj?.optString("file_name"),
                                attachmentSizeBytes = attachmentObj?.optLong("size_bytes"),
                                replyToMessageId = item.optString("reply_to_message_id").ifBlank { null },
                                replyToSender = item.optString("reply_to_sender").ifBlank { null },
                                replyPreview = decryptedReplyPreview,
                                reactionsJson = encodeMessageReactions(parseMessageReactionsFromPayload(item)),
                            )
                            if (!isPublicRoom && decryptedContent == GROUP_DECRYPTION_FALLBACK) return@repeat
                            saveMessageToDb(entity)
                            if (messageId.isNotBlank()) processedIds.add(messageId)
                        }
                        processedIds
                    }
                    loadMessagesFromDb()
                    if (ackedIds.isNotEmpty()) {
                        sendGroupAck(ackedIds)
                    }
                } catch (e: Exception) {
                    appLogger.error(TAG, "Error handling pending_group_messages", e)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "new_group_message") { args ->
            if (!isPublicRoom && !spref.canSendEncryptedMessages()) return@registerListener
            viewModelScope.launch {
                try {
                    val payload = parseSocketPayload(args) ?: return@launch
                    val messageId = payload.optString("message_id", "")
                    if (messageId.isBlank() || payload.optInt("group_id", -1) != groupId) return@launch

                    val sender = payload.optString("from", "")

                    val stored = withContext(Dispatchers.Default) {
                        val encryptedMessage = payload.optString("message", "")
                        val type = payload.optString("type", "text")
                        val timestamp = payload.optString("timestamp", "")

                        val resolvedEncryptedKeys = resolveEncryptedKeys(payload)

                        val decryptedContent = decryptGroupMessage(
                            encryptedMessage = encryptedMessage,
                            encryptedKeys = resolvedEncryptedKeys,
                        )

                        val attachmentObj = payload.optJsonObject("attachment")

                        val decryptedReplyPreview = run {
                            val encReply = payload.optString("encrypted_reply_preview").ifBlank { null }
                            if (encReply != null) {
                                decryptGroupMessage(
                                    encryptedMessage = encReply,
                                    encryptedKeys = resolvedEncryptedKeys,
                                )
                            } else {
                                null
                            }
                        }

                        val entity = GroupMessageEntity(
                            messageId = messageId,
                            groupId = groupId,
                            sender = sender,
                            content = decryptedContent,
                            timestamp = timestamp,
                            messageType = type,
                            attachmentType = attachmentObj?.optString("type"),
                            attachmentUrl = attachmentObj?.optString("url"),
                            attachmentMimeType = attachmentObj?.optString("mime_type"),
                            attachmentFileName = attachmentObj?.optString("file_name"),
                            attachmentSizeBytes = attachmentObj?.optLong("size_bytes"),
                            replyToMessageId = payload.optString("reply_to_message_id").ifBlank { null },
                            replyToSender = payload.optString("reply_to_sender").ifBlank { null },
                            replyPreview = decryptedReplyPreview,
                            reactionsJson = encodeMessageReactions(parseMessageReactionsFromPayload(payload)),
                        )
                        if (!isPublicRoom && decryptedContent == GROUP_DECRYPTION_FALLBACK) return@withContext false
                        saveMessageToDb(entity)
                        true
                    }
                    if (!stored) return@launch
                    loadMessagesFromDb()
                    if (sender != currentUsername && activeGroupState.isViewingGroup(groupId)) {
                        messageSoundPlayer.playReceived()
                    }
                    if (sender != currentUsername && messageId.isNotBlank()) {
                        sendGroupAck(listOf(messageId))
                    }
                } catch (e: Exception) {
                    appLogger.error(TAG, "Error handling new_group_message", e)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "group_message_sent") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                val payloadGroupId = payload.optInt("group_id", -1)
                if (payloadGroupId != groupId) return@launch

                val messageId = payload.optString("message_id", "")
                if (messageId.isBlank()) return@launch

                markMessageAsSent(messageId)
                if (activeGroupState.isViewingGroup(groupId)) {
                    messageSoundPlayer.playSent()
                }
                appLogger.debug(
                    TAG,
                    "Group submission confirmed"
                )

                if (_messages.value.none { it.messageId == messageId }) {
                    historyMutex.withLock {
                        fetchGroupHistoryPage(before = null)
                    }
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "group_message_delivered") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                val payloadGroupId = payload.optInt("group_id", -1)
                if (payloadGroupId != groupId) return@launch

                val deliveredTo = payload.optString("delivered_to", "")
                if (deliveredTo == currentUsername) return@launch

                val messageId = payload.optString("message_id", "")
                if (messageId.isBlank()) return@launch
                markMessageAsDelivered(messageId)
            }
        }

        appSocketManager.registerListener(socketOwner, "group_message_seen") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                val payloadGroupId = payload.optInt("group_id", -1)
                if (payloadGroupId != groupId) return@launch

                val seenBy = payload.optString("seen_by", "")
                if (seenBy == currentUsername) return@launch

                val messageId = payload.optString("message_id", "")
                if (messageId.isBlank()) return@launch
                markMessageAsSeen(messageId)
            }
        }

        appSocketManager.registerListener(socketOwner, "group_delivered_messages_status") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch
                val messageIds = payload.optJsonArray("message_ids") ?: return@launch
                for (index in 0 until messageIds.size) {
                    val messageId = messageIds.optString(index, "").trim()
                    if (messageId.isNotBlank()) {
                        markMessageAsDelivered(messageId)
                    }
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "group_seen_messages_status") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch
                val messageIds = payload.optJsonArray("message_ids") ?: return@launch
                for (index in 0 until messageIds.size) {
                    val messageId = messageIds.optString(index, "").trim()
                    if (messageId.isNotBlank()) {
                        markMessageAsSeen(messageId)
                    }
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "group_message_deleted") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                val payloadGroupId = payload.optInt("group_id", -1)
                if (payloadGroupId != groupId) return@launch

                val messageId = payload.optString("message_id", "")
                if (messageId.isBlank()) return@launch
                groupRepository.deleteGroupMessageByMessageId(messageId)
                clearMessageStatus(messageId)
                loadMessagesFromDb()
            }
        }

        appSocketManager.registerListener(socketOwner, "group_message_deleted_for_me") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                val payloadGroupId = payload.optInt("group_id", -1)
                if (payloadGroupId != groupId) return@launch

                val messageId = payload.optString("message_id", "")
                if (messageId.isBlank()) return@launch
                groupRepository.deleteGroupMessageByMessageId(messageId)
                clearMessageStatus(messageId)
                loadMessagesFromDb()
            }
        }

        appSocketManager.registerListener(socketOwner, "group_deleted_messages_status") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch
                val messageIds = payload.optJsonArray("message_ids") ?: return@launch
                for (index in 0 until messageIds.size) {
                    val messageId = messageIds.optString(index, "").trim()
                    if (messageId.isNotBlank()) {
                        groupRepository.deleteGroupMessageByMessageId(messageId)
                        clearMessageStatus(messageId)
                    }
                }
                loadMessagesFromDb()
            }
        }

        appSocketManager.registerListener(socketOwner, "message_reaction_updated") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optString("scope", "") != "group") return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch
                val messageId = payload.optString("message_id", "").trim()
                if (messageId.isBlank()) return@launch
                val reactionsJson = encodeMessageReactions(parseMessageReactionsFromPayload(payload))
                groupRepository.updateGroupMessageReactionsByMessageId(messageId, reactionsJson)
                loadMessagesFromDb()
            }
        }

        appSocketManager.registerListener(socketOwner, "message_error") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args)
                if (!payload?.optString("to", "").isNullOrBlank() ||
                    !payload?.optString("chat_id", "").isNullOrBlank()) return@launch
                val destination = payload?.optInt("group_id", -1) ?: -1
                if (destination > 0 && destination != groupId) return@launch
                val errorMsg = payload?.optString("error", "Unknown error") ?: "Unknown error"
                val errorCode = payload?.optString("code", "").orEmpty()
                if (errorCode in setOf("database_unavailable", "group_keys_changed", "receipts_busy")) return@launch
                val uiError = mapGroupMessageErrorToUiMessage(errorCode, errorMsg)

                if (
                    errorCode == "not_group_member" ||
                    errorMsg.contains("not a member of this group", ignoreCase = true)
                ) {
                    revokeMembershipAndExit("You are no longer a member of this group.")
                } else {
                    _socketError.value = uiError
                }
                appLogger.error(
                    TAG,
                    "Group submission error"
                )
            }
        }

        appSocketManager.registerListener(socketOwner, "group_membership_revoked") { args ->
            viewModelScope.launch {
                val payload = parseSocketPayload(args) ?: return@launch
                if (payload.optInt("group_id", -1) != groupId) return@launch

                val reason = payload.optString("reason", "")
                val message = when (reason) {
                    "group_deleted" -> "This group was deleted."
                    "left" -> "You are no longer in this group."
                    else -> "You were removed from this group."
                }
                revokeMembershipAndExit(message)
            }
        }

        appSocketManager.registerListener(socketOwner, "user_public_key_updated") { args ->
            val payload = parseSocketPayload(args) ?: return@registerListener
            val updatedUsername = payload.optString("username", "")
            if (updatedUsername.isBlank()) return@registerListener

            val shouldRefresh = memberPublicKeys.containsKey(updatedUsername) ||
                payloadGroupIdsContainsCurrentGroup(payload)
            if (!shouldRefresh) return@registerListener

            appLogger.debug(TAG, "Detected updated public key for a member, refreshing group keys")
            refreshMemberPublicKeysSilently()
        }

        appSocketManager.registerListener(socketOwner, "group_member_key_updated") { args ->
            val payload = parseSocketPayload(args) ?: return@registerListener
            val payloadGroupId = payload.optInt("group_id", -1)
            if (payloadGroupId != groupId) return@registerListener

            appLogger.debug(TAG, "Received group_member_key_updated for group $groupId")
            refreshMemberPublicKeysSilently()
        }

        appSocketManager.registerListener(socketOwner, RealtimeSocketEvents.DISCONNECT) {
            appLogger.debug(TAG, "Socket disconnected")
            clearTypingUsers()
            typingHeartbeatJob?.cancel()
            typingHeartbeatJob = null
            isTypingEmitted = false
        }
    }

    fun sendTextMessage(text: String, onSaved: (Boolean) -> Unit = {}) {
        if (currentPartition() != partition || (!isPublicRoom && !spref.canSendEncryptedMessages())) return onSaved(false)
        val trimmed = text.trim()
        if (trimmed.isBlank()) return onSaved(false)

        val clientMessageId = Uuid.random().toString()
        val replyTo = _replyingTo.value
        viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            withContext(kotlinx.coroutines.NonCancellable) {
                var saved = false
                try {
                    val json = if (isPublicRoom && !spref.canSendEncryptedMessages()) {
                        buildJsonObject {
                            put("group_id", groupId)
                            put("message", trimmed)
                            put("type", "text")
                            put("client_message_id", clientMessageId)
                            if (replyTo != null) {
                                put("reply_to_message_id", replyTo.messageId)
                                put("reply_to_sender", replyTo.sender)
                                val preview = replyTo.content.take(100)
                                if (preview.isNotBlank()) {
                                    put("encrypted_reply_preview", preview)
                                }
                            }
                        }
                    } else {
                        try {
                            withContext(Dispatchers.Default) {
                                com.dino.message.corefeature.data.socket.TextSubmission.stage(
                                    messageCrypto, spref, currentUsername, clientMessageId, null, groupId, trimmed,
                                    replyTo?.messageId, replyTo?.sender, replyTo?.content, publicRoom = isPublicRoom,
                                )
                            }
                        } catch (_: Exception) {
                            _socketError.value = "Could not safely save the message. Please retry."
                            return@withContext
                        }
                    }
                    saved = emitGroupMessageWithRetry(
                        payload = json,
                        clientMessageId = clientMessageId,
                    )
                    if (saved) pendingPreviews.track(viewModelScope, submissions, clientMessageId, trimmed)
                    if (saved && _replyingTo.value == replyTo) {
                        stopTypingNow()
                        clearReply()
                    }
                } catch (_: Exception) {
                    _socketError.value = "Could not safely save the message. Please retry."
                } finally {
                    onSaved(saved)
                }
            }
        }
    }

    fun onComposerTextChanged(text: String) {
        val hasText = text.isNotBlank()
        if (!hasText) {
            stopTypingNow()
            return
        }

        if (!isTypingEmitted) {
            emitGroupTyping(isTyping = true)
            isTypingEmitted = true
        }
        startTypingHeartbeatIfNeeded()

        composerTypingStopJob?.cancel()
        composerTypingStopJob = viewModelScope.launch {
            kotlinx.coroutines.delay(2600)
            stopTypingNow()
        }
    }

    fun sendAttachment(media: ReadableMediaFile, mediaType: String) {
        admitAttachment(mediaType) { media }
    }

    private fun admitAttachment(mediaType: String, open: suspend () -> ReadableMediaFile?) {
        val replyTo = _replyingTo.value
        AttachmentAdmission.start {
            val file = try {
                open()
            } catch (_: Exception) {
                _uploadError.value = "Could not finish the recording. Please retry."
                null
            } ?: return@start
            uploadAttachment(file, mediaType, replyTo)
        }
    }

    private suspend fun uploadAttachment(
        uploadFile: ReadableMediaFile,
        mediaType: String,
        replyTo: GroupMessageEntity?,
    ) {
        try {
            if (currentPartition() != partition || (!isPublicRoom && !spref.canSendEncryptedMessages())) return
            stopTypingNow()
            val clientMessageId = Uuid.random().toString()
            val prepared = if (isPublicRoom && !spref.canSendEncryptedMessages()) {
                buildJsonObject {
                    put("group_id", groupId)
                    put("type", mediaType)
                    put("message", "")
                    replyTo?.let {
                        put("reply_to_message_id", it.messageId)
                        put("reply_to_sender", it.sender)
                        put("encrypted_reply_preview", it.content.take(100))
                    }
                }
            } else withContext(Dispatchers.Default) {
                val draft = com.dino.message.corefeature.data.socket.TextSubmission.stage(
                    messageCrypto, spref, currentUsername, clientMessageId, null, groupId, "",
                    replyTo?.messageId, replyTo?.sender, replyTo?.content, attachment = true, publicRoom = isPublicRoom,
                )
                JsonObject(draft + ("type" to JsonPrimitive(mediaType)))
            }
            val stagedMessage = JsonObject(prepared + ("client_message_id" to JsonPrimitive(clientMessageId)))
            var queued = false
            if (currentPartition() != partition) return
            mediaOutbox.submit(
                command = MediaSubmissionCommand.GroupAttachment(groupId, stagedMessage.toString()),
                media = listOf(CreatePostMedia(uploadFile)),
                serializer = MessageAttachment.serializer(),
                operationId = clientMessageId,
                onQueued = {
                    queued = true
                    if (_replyingTo.value == replyTo) clearReply()
                },
            ).collect { res ->
                when (res) {
                    is Resource.Loading -> _isUploading.value = true
                    is Resource.Success -> {
                        if (!queued) {
                            val payload = buildJsonObject {
                                prepared.forEach { (key, value) -> put(key, value) }
                                put("attachment", res.data.toSocketAttachment())
                                put("client_message_id", clientMessageId)
                            }
                            emitGroupMessageWithRetry(payload, clientMessageId)
                            if (_replyingTo.value == replyTo) clearReply()
                        }
                    }
                    is Resource.Error -> {
                        _isUploading.value = false
                        _uploadError.value = res.message.resolveWith(stringResolver)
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

    private suspend fun emitGroupMessageWithRetry(
        payload: JsonObject,
        clientMessageId: String,
    ): Boolean {
        when (
            appSocketManager.queueWithRetry(
                event = "send_group_message",
                payload = payload,
                dedupeKey = "group:$groupId:$clientMessageId",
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
                return false
            }
            RealtimeSocketGateway.EmitWithRetryResult.FAILED -> {
                _socketError.value = "Could not queue the message. Please retry."
                return false
            }
        }
        return true
    }


    fun startRecording() {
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

    fun stopRecordingAndSend() {
        val recorder = voiceRecorder ?: return
        recordingTimerJob?.cancel()
        _isRecording.value = false
        voiceRecorder = null
        admitAttachment("voice") { recorder.stopRecording()?.file }
    }

    fun cancelRecording() {
        val recorder = voiceRecorder ?: return
        recordingTimerJob?.cancel()
        _isRecording.value = false
        recorder.cancelRecording()
        voiceRecorder = null
    }

    fun setReplyingTo(message: GroupMessageEntity) {
        _replyingTo.value = message
    }

    fun clearReply() {
        _replyingTo.value = null
    }

    fun dismissUploadError() {
        _uploadError.value = null
    }

    fun dismissSocketError() {
        _socketError.value = null
    }

    fun consumeExitChatReason() {
        _exitChatReason.value = null
    }

    fun dismissDecryptionError() {
        _decryptionError.value = null
    }

    private suspend fun deleteGroupMessageLocally(message: GroupMessageEntity) {
        groupRepository.deleteGroupMessageByMessageId(message.messageId)
        clearMessageStatus(message.messageId)
        loadMessagesFromDb()
    }

    fun deleteMessageOnlyForMe(message: GroupMessageEntity) = viewModelScope.launch {
        if (currentPartition() != partition) return@launch

        val emitted = appSocketManager.queueWithRetry(
            "delete_group_message_for_me",
            buildJsonObject {
                put("group_id", groupId)
                put("message_id", message.messageId)
            }
        ).accepted
        if (emitted) {
            deleteGroupMessageLocally(message)
        } else {
            _socketError.value = "Unable to sync message deletion while offline."
        }
    }

    fun deleteMessageForEveryone(message: GroupMessageEntity) = viewModelScope.launch {
        if (currentPartition() != partition) return@launch
        val emitted = appSocketManager.queueWithRetry(
            event = "delete_group_message",
            payload = buildJsonObject {
                put("group_id", groupId)
                put("message_id", message.messageId)
            },
        ).accepted
        if (emitted) {
            deleteGroupMessageLocally(message)
        } else {
            _socketError.value = "Unable to delete for everyone right now."
        }
    }

    fun reactToMessage(message: GroupMessageEntity, emoji: String) = viewModelScope.launch {
        if (currentPartition() != partition) return@launch
        val messageId = message.messageId.trim()
        if (messageId.isBlank()) return@launch
        val emitted = appSocketManager.emit(
            "react_to_message",
            buildJsonObject {
                put("message_id", messageId)
                put("emoji", emoji)
            }
        )
        if (!emitted) {
            when (groupRepository.reactToMessage(messageId = messageId, emoji = emoji)) {
                is Resource.Success -> Unit
                is Resource.Error -> {
                    _socketError.value = "Unable to react right now."
                }
                is Resource.Loading -> Unit
            }
        }
    }

    fun navigateUp() {
        stopTypingNow()
        clearTypingUsers()
        navigateUp(viewModelScope)
    }

    private fun revokeMembershipAndExit(message: String) {
        if (_exitChatReason.value != null) return
        _exitChatReason.value = message
        stopTypingNow()
        clearTypingUsers()
        _onlineGroupUsers.value = emptyList()
        activeGroupState.clearActiveGroup()
        disconnectSocket()
    }

    fun openPrivateKeyResetDialog() {
        navigateToDestination(AppRoute.PrivateKeyResetDialog, viewModelScope)
    }

    fun leaveGroup() = viewModelScope.launch {
        if (_isLeavingGroup.value) return@launch
        _isLeavingGroup.value = true
        try {
            when (val result = groupRepository.leaveGroup(groupId)) {
                is Resource.Success -> {
                    groupRepository.clearGroupMessages(groupId)
                    revokeMembershipAndExit("You left the group.")
                }
                is Resource.Error -> {
                    _socketError.value = result.message.resolveWith(stringResolver)
                }
                is Resource.Loading -> Unit
            }
        } finally {
            _isLeavingGroup.value = false
        }
    }

    fun openSharedPost(postId: Long) {
        navigateToDestination(
            AppRoute.SharedPostDetails(postId = postId),
            viewModelScope
        )
    }

    fun openGroupMembersScreen(currentGroupName: String) {
        navigateToDestination(
            AppRoute.GroupMembers(
                groupId = groupId,
                groupName = currentGroupName.ifBlank { groupName },
            ),
            viewModelScope,
        )
    }

    fun openPlaylistBottomSheet() {
        navigateToDestination(AppRoute.PlaylistSheet, viewModelScope)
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

    private fun sendGroupAck(messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        if (!activeGroupState.isViewingGroup(groupId)) {
            appLogger.debug(TAG, "Skipping group ack for inactive group $groupId")
            return
        }
        val payload = buildJsonObject {
            put("group_id", groupId)
            put("message_ids", JsonArray(messageIds.map(::JsonPrimitive)))
        }
        appSocketManager.emit("ack_group_messages", payload)
        appLogger.debug(TAG, "Sent group ack for ${messageIds.size} message(s)")
    }

    fun sendGroupRead(messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        if (!activeGroupState.isViewingGroup(groupId)) {
            appLogger.debug(TAG, "Skipping group read for inactive group $groupId")
            return
        }
        val payload = buildJsonObject {
            put("group_id", groupId)
            put("message_ids", JsonArray(messageIds.map(::JsonPrimitive)))
        }
        appSocketManager.emit("mark_read_group_messages", payload)
        appLogger.debug(TAG, "Sent group read for ${messageIds.size} message(s)")
    }

    private fun refreshGroupOnlineUsersFromApi() = viewModelScope.launch {
        when (val result = groupRepository.getGroupOnlineUsers(groupId)) {
            is Resource.Success -> {
                _onlineGroupUsers.value = normalizeOnlineUsers(result.data)
            }
            is Resource.Error -> {
                appLogger.warning(
                    TAG,
                    "Failed to fetch online group users from API"
                )
            }
            is Resource.Loading -> Unit
        }
    }

    private fun requestGroupOnlineUsersFromSocket() {
        if (!appSocketManager.isConnected()) return
        appSocketManager.emit(
            "get_group_online_users",
            buildJsonObject { put("group_id", groupId) }
        )
    }

    private fun applyOnlineUsersSnapshot(onlineUsersArray: JsonArray?) {
        if (onlineUsersArray == null) return
        val parsedUsers = buildList {
            for (index in 0 until onlineUsersArray.size) {
                val userJson = onlineUsersArray.optJsonObject(index) ?: continue
                parseOnlineUser(userJson)?.let { add(it) }
            }
        }
        _onlineGroupUsers.value = normalizeOnlineUsers(parsedUsers)
    }

    private fun applyOnlinePresenceDelta(payload: JsonObject) {
        val userJson = payload.optJsonObject("user")
        val online = payload.optBoolean("online", false)
        val normalizedUsername = userJson
            ?.optString("username", "")
            ?.trim()
            .orEmpty()
        if (normalizedUsername.isBlank()) return

        val updated = _onlineGroupUsers.value.associateBy { it.username }.toMutableMap()
        if (online) {
            parseOnlineUser(userJson)?.let { parsed ->
                updated[parsed.username] = parsed
            }
        } else {
            updated.remove(normalizedUsername)
        }
        _onlineGroupUsers.value = normalizeOnlineUsers(updated.values)
    }

    private fun parseOnlineUser(userJson: JsonObject?): GroupOnlineUser? {
        if (userJson == null) return null
        val username = userJson.optString("username", "").trim()
        if (username.isBlank()) return null

        val userIdFromPayload = userJson.optString("user_id", "").trim()
        val resolvedUserId = userIdFromPayload.ifBlank {
            memberIdsByUsername[username]?.toString().orEmpty()
        }
        val profileImageFromPayload = userJson.optString("profile_image_url", "").ifBlank { null }
        val resolvedProfileImage = profileImageFromPayload ?: _memberProfileImageUrls.value[username]
        val profileImageShapeFromPayload = userJson.optString("profile_image_shape", "").ifBlank { null }
        val resolvedProfileImageShape =
            profileImageShapeFromPayload ?: _memberProfileImageShapes.value[username]
        val badgeFromPayload = userJson.optString("badge", "").ifBlank { null }
        val resolvedBadge = badgeFromPayload ?: _memberBadges.value[username]

        return GroupOnlineUser(
            userId = resolvedUserId,
            username = username,
            profileImageUrl = resolvedProfileImage,
            profileImageShape = resolvedProfileImageShape,
            badge = resolvedBadge,
        )
    }

    private fun normalizeOnlineUsers(users: Collection<GroupOnlineUser>): List<GroupOnlineUser> {
        val allowedMembers = memberIdsByUsername.keys
        val filteredUsers = users
            .asSequence()
            .filter { it.username.isNotBlank() }
            .filter { allowedMembers.isEmpty() || allowedMembers.contains(it.username) }
            .map { user ->
                val fallbackId = memberIdsByUsername[user.username]?.toString().orEmpty()
                val fallbackProfile = _memberProfileImageUrls.value[user.username]
                val fallbackProfileShape = _memberProfileImageShapes.value[user.username]
                val fallbackBadge = _memberBadges.value[user.username]
                user.copy(
                    userId = user.userId.ifBlank { fallbackId },
                    profileImageUrl = user.profileImageUrl ?: fallbackProfile,
                    profileImageShape = user.profileImageShape ?: fallbackProfileShape,
                    badge = user.badge ?: fallbackBadge,
                )
            }
            .distinctBy { it.username }
            .sortedBy { it.username }
            .toList()

        return filteredUsers
    }

    private fun emitGroupTyping(isTyping: Boolean) {
        if (!appSocketManager.isConnected()) return
        appSocketManager.emit(
            "group_typing",
            buildJsonObject {
                put("group_id", groupId)
                put("is_typing", isTyping)
            }
        )
    }

    private fun stopTypingNow() {
        composerTypingStopJob?.cancel()
        composerTypingStopJob = null
        typingHeartbeatJob?.cancel()
        typingHeartbeatJob = null
        if (!isTypingEmitted) return
        emitGroupTyping(isTyping = false)
        isTypingEmitted = false
    }

    private fun startTypingHeartbeatIfNeeded() {
        if (typingHeartbeatJob?.isActive == true) return
        typingHeartbeatJob = viewModelScope.launch {
            while (isTypingEmitted) {
                kotlinx.coroutines.delay(1700)
                if (!isTypingEmitted) break
                emitGroupTyping(isTyping = true)
            }
        }
    }

    private fun handleIncomingGroupTyping(payload: JsonObject) {
        val isTyping = payload.optBoolean("is_typing", false)
        val userJson = payload.optJsonObject("user")
        val username = userJson
            ?.optString("username", "")
            ?.trim()
            .orEmpty()
        if (username.isBlank() || username == currentUsername) return

        if (isTyping) {
            val typingUser = parseOnlineUser(userJson) ?: return
            typingUsersByUsername[username] = typingUser
            publishTypingUsers()
            typingExpiryJobsByUsername.remove(username)?.cancel()
            typingExpiryJobsByUsername[username] = viewModelScope.launch {
                kotlinx.coroutines.delay(4200)
                removeTypingUser(username)
            }
        } else {
            removeTypingUser(username)
        }
    }

    private fun removeTypingUser(username: String) {
        typingExpiryJobsByUsername.remove(username)?.cancel()
        if (typingUsersByUsername.remove(username) != null) {
            publishTypingUsers()
        }
    }

    private fun publishTypingUsers() {
        _typingGroupUsers.value = typingUsersByUsername.values
            .sortedBy { it.username }
    }

    private fun clearTypingUsers() {
        typingExpiryJobsByUsername.values.forEach { it.cancel() }
        typingExpiryJobsByUsername.clear()
        typingUsersByUsername.clear()
        _typingGroupUsers.value = emptyList()
    }

    private fun disconnectSocket() {
        if (appSocketManager.isConnected()) {
            appSocketManager.emit(
                "leave_group",
                buildJsonObject { put("group_id", groupId) }
            )
        }
        appSocketManager.unregisterOwner(socketOwner)
    }

    private fun startMainThreadWatchdogIfDebug() {
        if (!appConfig.isDebug) return
        lastMainThreadHeartbeatMs = appClock.uptimeMillis()
        mainThreadHeartbeatJob = viewModelScope.launch(Dispatchers.Main.immediate) {
            while (true) {
                lastMainThreadHeartbeatMs = appClock.uptimeMillis()
                delay(500L)
            }
        }
        mainThreadWatchdogJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                delay(1200L)
                val lagMs = appClock.uptimeMillis() - lastMainThreadHeartbeatMs
                if (lagMs > 6000L) {
                    if (!mainThreadStallReported) {
                        mainThreadStallReported = true
                        appLogger.error(
                            TAG,
                            "Main thread stall detected in GroupChatViewModel. lagMs=$lagMs"
                        )
                    }
                } else {
                    mainThreadStallReported = false
                }
            }
        }
    }

    private fun mapGroupMessageErrorToUiMessage(errorCode: String, fallback: String): String {
        return when (errorCode) {
            "group_side_effects_unavailable", "group_send_failed" ->
                "Waiting for group message confirmation. Pending messages retry automatically."
            "invalid_client_message_id" ->
                "Message id was invalid. Please send again."
            "missing_group_id",
            "missing_message_or_attachment",
            "missing_encrypted_keys",
            "missing_group_key_material",
            "unknown_group_key_ref",
            "invalid_attachment_payload",
            "invalid_message_type" -> "Message format was invalid. Please retry."
            "not_group_member" -> "You are no longer a member of this group."
            else -> fallback.ifBlank { "Failed to send group message" }
        }
    }

    private fun parseSocketPayload(args: Array<out Any>): JsonObject? = payloadReader.read(args)

    private fun payloadGroupIdsContainsCurrentGroup(payload: JsonObject): Boolean {
        val groupIds = payload.optJsonArray("group_ids") ?: return false
        for (index in 0 until groupIds.size) {
            if (groupIds.optInt(index, -1) == groupId) return true
        }
        return false
    }

    private fun JsonObject?.toEncryptedKeysMap(): Map<String, String>? {
        if (this == null) return null
        val mapped = mutableMapOf<String, String>()
        val keysIterator = keys.iterator()
        while (keysIterator.hasNext()) {
            val username = keysIterator.next()
            val encryptedKey = optString(username, "")
            if (encryptedKey.isNotBlank()) {
                mapped[username] = encryptedKey
            }
        }
        return mapped.ifEmpty { null }
    }

    override fun clear() {
        stopTypingNow()
        clearTypingUsers()
        mainThreadWatchdogJob?.cancel()
        mainThreadWatchdogJob = null
        mainThreadHeartbeatJob?.cancel()
        mainThreadHeartbeatJob = null
        activeGroupState.clearActiveGroup()
        voiceRecorder?.release()
        disconnectSocket()
        super.clear()
    }
}
