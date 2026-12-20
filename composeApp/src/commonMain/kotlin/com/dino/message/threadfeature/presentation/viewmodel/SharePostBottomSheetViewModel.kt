@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class, kotlin.time.ExperimentalTime::class)

package com.dino.message.threadfeature.presentation.viewmodel

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.crypto.RsaPublicKey
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway.SendResult
import com.dino.message.corefeature.presentation.util.encodePostShareMessage
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.chatfeature.domain.model.ReceiverPublicKey
import com.dino.message.groupfeature.domain.model.GroupMessageEntity
import com.dino.message.groupfeature.domain.usecase.GetGroupDetailUseCase
import com.dino.message.groupfeature.domain.usecase.ListGroupsUseCase
import com.dino.message.mainpage.domain.usecase.GetDetailedContactsUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.uuid.Uuid

private const val CONTACTS_PAGE_SIZE = 50

data class ShareTargetContact(
    val username: String,
    val displayName: String,
    val badge: String? = null,
    val profileImageUrl: String?,
    val profileImageShape: String? = null,
)

data class ShareTargetGroup(
    val id: Int,
    val name: String,
    val memberCount: Int,
    val isPublicRoom: Boolean = false,
)

private enum class ShareDispatchStatus {
    SENT,
    QUEUED,
    FAILED,
}

private data class ShareDispatchResult(
    val status: ShareDispatchStatus,
    val error: String? = null,
)

class SharePostBottomSheetViewModel constructor(
    private val stringResolver: StringResolver,
    uiEventBus: UiEventBus,
    private val getDetailedContactsUseCase: GetDetailedContactsUseCase,
    private val listGroupsUseCase: ListGroupsUseCase,
    private val loadRecipientKey: suspend (String) -> Resource<ReceiverPublicKey>,
    private val getGroupDetailUseCase: GetGroupDetailUseCase,
    private val saveGroupMessage: suspend (GroupMessageEntity) -> Unit,
    private val sPrefManager: AuthSessionStore,
    private val ownPublicKey: suspend () -> String?,
    private val connectSocket: () -> Unit,
    private val send: suspend (event: String, payload: JsonObject, dedupeKey: String) -> SendResult,
    private val messageCrypto: MessageCrypto,
    private val useDurableDrafts: Boolean = true,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    private val login = sPrefManager.loginIdentity()
    private val _contacts = mutableStateListOf<ShareTargetContact>()
    val contacts: List<ShareTargetContact> = _contacts

    private val _groups = mutableStateListOf<ShareTargetGroup>()
    val groups: List<ShareTargetGroup> = _groups

    private val selectedContacts = mutableStateMapOf<String, Boolean>()
    private val selectedGroups = mutableStateMapOf<Int, Boolean>()

    private val _isRecipientsLoading = MutableStateFlow(false)
    val isRecipientsLoading: StateFlow<Boolean> = _isRecipientsLoading.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val selectedCount: Int
        get() = selectedContacts.values.count { it } + selectedGroups.values.count { it }

    init {
        loadRecipients()
        connectSocket()
    }

    fun isContactSelected(username: String): Boolean = selectedContacts[username] == true

    fun isGroupSelected(groupId: Int): Boolean = selectedGroups[groupId] == true

    fun toggleContact(username: String) {
        selectedContacts[username] = !isContactSelected(username)
        _error.value = null
    }

    fun toggleGroup(groupId: Int) {
        selectedGroups[groupId] = !isGroupSelected(groupId)
        _error.value = null
    }

    fun sendPostToSelectedRecipients(postId: Long, authorUsername: String, postText: String) {
        if (_isSending.value) return

        val targetsContacts = selectedContacts.filterValues { it }.keys.toList()
        val targetGroups = selectedGroups.filterValues { it }.keys.toList()
        if (targetsContacts.isEmpty() && targetGroups.isEmpty()) {
            _error.value = str(AppStringKey.ShareErrorSelectTarget)
            return
        }

        if (login !== sPrefManager.loginIdentity()) return
        val account = sPrefManager.getUsername().orEmpty()
        _isSending.value = true
        viewModelScope.launch {
            _error.value = null

            connectSocket()

            val message = buildSharedPostMessage(postId, authorUsername, postText)
            var sentCount = 0
            var queuedCount = 0
            val failedTargets = mutableListOf<String>()

            targetsContacts.forEach { username ->
                val result = if (useDurableDrafts) stageShare(account, message, username, null)
                    else sendPrivateSharedMessage(
                    username = username,
                    message = message,
                )
                when (result.status) {
                    ShareDispatchStatus.SENT -> {
                        sentCount++
                        selectedContacts.remove(username)
                    }
                    ShareDispatchStatus.QUEUED -> {
                        queuedCount++
                        selectedContacts.remove(username)
                    }
                    ShareDispatchStatus.FAILED -> failedTargets.add(
                        str(
                            AppStringKey.ShareFailedTargetFormat,
                            "@$username",
                            result.error ?: str(AppStringKey.UnknownErrorOccurred)
                        )
                    )
                }
            }

            targetGroups.forEach { groupId ->
                val group = groups.firstOrNull { it.id == groupId }
                val result = if (useDurableDrafts) stageShare(account, message, null, groupId)
                    else sendGroupSharedMessage(
                    groupId = groupId,
                    message = message,
                )
                when (result.status) {
                    ShareDispatchStatus.SENT -> {
                        sentCount++
                        selectedGroups.remove(groupId)
                    }
                    ShareDispatchStatus.QUEUED -> {
                        queuedCount++
                        selectedGroups.remove(groupId)
                    }
                    ShareDispatchStatus.FAILED -> failedTargets.add(
                        str(
                            AppStringKey.ShareFailedTargetFormat,
                            group?.name ?: str(AppStringKey.ShareGroupFallback, groupId),
                            result.error ?: str(AppStringKey.UnknownErrorOccurred)
                        )
                    )
                }
            }

            _isSending.value = false
            when {
                failedTargets.isEmpty() && queuedCount == 0 && sentCount > 0 -> {
                    navigateUp(viewModelScope)
                }
                failedTargets.isEmpty() && queuedCount > 0 -> {
                    _error.value = str(AppStringKey.ShareStatusQueued, queuedCount)
                }
                sentCount > 0 || queuedCount > 0 -> {
                    _error.value = str(
                        AppStringKey.ShareStatusPartial,
                        sentCount,
                        queuedCount,
                        failedTargets.joinToString(", ")
                    )
                }
                else -> {
                    _error.value = str(AppStringKey.ShareStatusFailed, failedTargets.joinToString(", "))
                }
            }
        }
    }

    private fun loadRecipients() = viewModelScope.launch {
        _isRecipientsLoading.value = true
        _error.value = null

        loadAllContacts()
        loadGroups()

        _isRecipientsLoading.value = false
    }

    private suspend fun loadAllContacts() {
        val allContacts = mutableListOf<ShareTargetContact>()
        var page = 1
        var hasMore = true

        while (hasMore) {
            var pageFailed = false
            getDetailedContactsUseCase.execute(page = page, limit = CONTACTS_PAGE_SIZE).collect { res ->
                when (res) {
                    is Resource.Loading -> Unit
                    is Resource.Success -> {
                        allContacts += res.data.contacts.map { contact ->
                            ShareTargetContact(
                                username = contact.username,
                                displayName = contact.name?.takeIf { it.isNotBlank() }
                                    ?: contact.username,
                                badge = contact.badge,
                                profileImageUrl = contact.profileImageUrl,
                                profileImageShape = contact.profileImageShape,
                            )
                        }
                        hasMore = res.data.hasMore
                        page += 1
                    }
                    is Resource.Error -> {
                        pageFailed = true
                        hasMore = false
                        _error.value = res.message.resolveWith(stringResolver)
                    }
                }
            }
            if (pageFailed) break
        }

        _contacts.clear()
        _contacts.addAll(allContacts.distinctBy { it.username })
    }

    private suspend fun loadGroups() {
        listGroupsUseCase.execute().collect { res ->
            when (res) {
                is Resource.Loading -> Unit
                is Resource.Success -> {
                    _groups.clear()
                    _groups.addAll(
                        res.data.map { group ->
                            ShareTargetGroup(
                                id = group.id,
                                name = group.name,
                                memberCount = group.memberCount,
                                isPublicRoom = group.isPublicRoom,
                            )
                        }
                    )
                }
                is Resource.Error -> {
                    if (_error.value == null) {
                        _error.value = res.message.resolveWith(stringResolver)
                    }
                }
            }
        }
    }

    private suspend fun stageShare(
        account: String, message: String, recipient: String?, groupId: Int?,
    ): ShareDispatchResult {
        val id = Uuid.random().toString()
        val publicRoom = groupId != null && groups.any { it.id == groupId && it.isPublicRoom }
        return try {
            val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.dino.message.corefeature.data.socket.TextSubmission.stage(
                    messageCrypto, sPrefManager, account, id, recipient, groupId, message,
                    null, null, null, publicRoom = publicRoom, messageType = "post",
                )
            }
            check(login === sPrefManager.loginIdentity())
            val result = if (recipient != null) send("send_message", payload, "private:$recipient:$id")
                else send("send_group_message", payload, "group:$groupId:$id")
            when (result) {
                SendResult.SENT -> ShareDispatchResult(ShareDispatchStatus.SENT)
                SendResult.QUEUED, SendResult.ALREADY_QUEUED -> ShareDispatchResult(ShareDispatchStatus.QUEUED)
                SendResult.QUEUE_FULL -> ShareDispatchResult(ShareDispatchStatus.FAILED, str(AppStringKey.ShareErrorQueueFull))
                else -> ShareDispatchResult(ShareDispatchStatus.FAILED, str(AppStringKey.UnknownErrorOccurred))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ShareDispatchResult(ShareDispatchStatus.FAILED, str(AppStringKey.LoginKeyRecoveryFailed))
        }
    }

    private suspend fun sendPrivateSharedMessage(
        username: String,
        message: String,
    ): ShareDispatchResult {
        if (!sPrefManager.canSendEncryptedMessages()) {
            return ShareDispatchResult(ShareDispatchStatus.FAILED, str(AppStringKey.LoginKeyRecoveryFailed))
        }
        val senderKey = ownPublicKey()
        val receiverPublicKey = fetchReceiverPublicKey(username)
            ?: return ShareDispatchResult(
                status = ShareDispatchStatus.FAILED,
                error = str(AppStringKey.ShareErrorFetchKey),
            )
        return try {
            val clientMessageId = Uuid.random().toString()
            val encryptedPayload = messageCrypto.encryptMessage(
                message = message,
                receiverPublicKey = messageCrypto.decodePublicKey(receiverPublicKey)
            )
            val senderEncrypted = runCatching {
                val selfPublicKey = senderKey.orEmpty()
                if (selfPublicKey.isBlank()) {
                    null
                } else {
                    val selfPayload = messageCrypto.encryptMessage(
                        message = message,
                        receiverPublicKey = messageCrypto.decodePublicKey(selfPublicKey)
                    )
                    selfPayload.encryptedMessage to selfPayload.encryptedKey
                }
            }.getOrNull()
            val payload = buildJsonObject {
                put("to", username)
                senderKey?.takeIf { it.isNotBlank() }?.let { put("sender_public_key", it) }
                put("message", encryptedPayload.encryptedMessage)
                put("encrypted_key", encryptedPayload.encryptedKey)
                if (senderEncrypted != null) {
                    put("sender_encrypted_message", senderEncrypted.first)
                    put("sender_encrypted_key", senderEncrypted.second)
                }
                put("type", "post")
                put("client_message_id", clientMessageId)
            }
            val dispatchResult = send(
                "send_message",
                payload,
                "share-private:$username:$clientMessageId",
            )
            when (dispatchResult) {
                SendResult.SENT ->
                    ShareDispatchResult(status = ShareDispatchStatus.SENT)
                SendResult.QUEUED,
                SendResult.ALREADY_QUEUED -> {
                    ShareDispatchResult(status = ShareDispatchStatus.QUEUED)
                }
                SendResult.DISCONNECTED, SendResult.STORAGE_FAILED ->
                    ShareDispatchResult(ShareDispatchStatus.FAILED, str(AppStringKey.UnknownErrorOccurred))
                SendResult.QUEUE_FULL -> {
                    ShareDispatchResult(
                        status = ShareDispatchStatus.FAILED,
                        error = str(AppStringKey.ShareErrorQueueFull),
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val detail = e.message?.takeIf { it.isNotBlank() } ?: str(AppStringKey.ShareErrorInvalidPublicKey)
            ShareDispatchResult(
                status = ShareDispatchStatus.FAILED,
                error = str(AppStringKey.ShareErrorEncryptionFailed, detail),
            )
        }
    }

    private suspend fun sendGroupSharedMessage(
        groupId: Int,
        message: String,
    ): ShareDispatchResult {
        if (!sPrefManager.canSendEncryptedMessages()) {
            return ShareDispatchResult(ShareDispatchStatus.FAILED, str(AppStringKey.LoginKeyRecoveryFailed))
        }
        val senderKey = ownPublicKey()
        val memberKeys = fetchGroupMemberKeys(groupId)
        if (memberKeys.isEmpty()) {
            return ShareDispatchResult(
                status = ShareDispatchStatus.FAILED,
                error = str(AppStringKey.ShareErrorGroupNoKeys),
            )
        }

        return try {
            val clientMessageId = Uuid.random().toString()
            val encryptedResult = messageCrypto.encryptGroupMessage(message, memberKeys)
            val payload = buildJsonObject {
                put("group_id", groupId)
                senderKey?.takeIf { it.isNotBlank() }?.let { put("sender_public_key", it) }
                put("message", encryptedResult.encryptedMessage)
                put("group_key_ref", Uuid.random().toString())
                put("recipient_key_records", buildRecipientKeyRecordsJson(encryptedResult.encryptedKeys))
                put("type", "post")
                put("client_message_id", clientMessageId)
            }
            val dispatchResult = send(
                "send_group_message",
                payload,
                "share-group:$groupId:$clientMessageId",
            )
            when (dispatchResult) {
                SendResult.SENT -> {
                    runCatching {
                        saveLocalGroupShare(groupId = groupId, encodedMessage = message)
                    }
                    ShareDispatchResult(status = ShareDispatchStatus.SENT)
                }
                SendResult.QUEUED,
                SendResult.ALREADY_QUEUED -> {
                    ShareDispatchResult(status = ShareDispatchStatus.QUEUED)
                }
                SendResult.DISCONNECTED, SendResult.STORAGE_FAILED ->
                    ShareDispatchResult(ShareDispatchStatus.FAILED, str(AppStringKey.UnknownErrorOccurred))
                SendResult.QUEUE_FULL -> {
                    ShareDispatchResult(
                        status = ShareDispatchStatus.FAILED,
                        error = str(AppStringKey.ShareErrorQueueFull),
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val detail = e.message?.takeIf { it.isNotBlank() } ?: str(AppStringKey.ShareErrorInvalidGroupKeyData)
            ShareDispatchResult(
                status = ShareDispatchStatus.FAILED,
                error = str(AppStringKey.ShareErrorGroupEncryptionFailed, detail),
            )
        }
    }

    private fun buildRecipientKeyRecordsJson(keys: Map<String, String>) = buildJsonArray {
        for ((recipient, key) in keys.entries.sortedBy { it.key }) {
            add(buildJsonObject {
                put("recipient", recipient)
                put("encrypted_key", key)
            })
        }
    }

    private suspend fun fetchReceiverPublicKey(username: String): String? =
        when (val result = loadRecipientKey(username)) {
            is Resource.Loading -> null
            is Resource.Success -> result.data.public_key.takeIf { it.isNotBlank() }
            is Resource.Error -> {
                _error.value = result.message.resolveWith(stringResolver)
                null
            }
        }

    private suspend fun fetchGroupMemberKeys(groupId: Int): Map<String, RsaPublicKey> {
        var keys: Map<String, RsaPublicKey> = emptyMap()
        getGroupDetailUseCase.execute(groupId).collect { res ->
            when (res) {
                is Resource.Loading -> Unit
                is Resource.Success -> {
                    keys = res.data.members.orEmpty()
                        .mapNotNull { member ->
                            val publicKeyText = member.publicKey?.takeIf { it.isNotBlank() }
                                ?: return@mapNotNull null
                            try {
                                member.username to messageCrypto.decodePublicKey(publicKeyText)
                            } catch (_: Exception) {
                                null
                            }
                        }
                        .toMap()
                }
                is Resource.Error -> {
                    _error.value = res.message.resolveWith(stringResolver)
                }
            }
        }
        return keys
    }

    private fun buildSharedPostMessage(
        postId: Long,
        authorUsername: String,
        postText: String,
    ): String {
        return encodePostShareMessage(
            postId = postId,
            authorUsername = authorUsername,
            postText = postText
        )
    }

    private suspend fun saveLocalGroupShare(groupId: Int, encodedMessage: String) {
        val currentUsername = sPrefManager.getUsername().orEmpty().ifBlank { "self" }
        saveGroupMessage(
            GroupMessageEntity(
                messageId = "local-share-${Uuid.random()}",
                groupId = groupId,
                sender = currentUsername,
                content = encodedMessage,
                timestamp = Clock.System.now().toString(),
                messageType = "post",
            )
        )
    }

    private fun str(key: AppStringKey, vararg args: Any): String {
        return stringResolver.resolve(key, *args)
    }

}
