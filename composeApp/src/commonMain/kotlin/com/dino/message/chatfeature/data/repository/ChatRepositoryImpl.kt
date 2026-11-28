package com.dino.message.chatfeature.data.repository

import com.dino.message.chatfeature.data.remote.ChatApiService
import com.dino.message.chatfeature.data.remote.dto.toDomain
import com.dino.message.chatfeature.domain.model.Inbox
import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.chatfeature.domain.model.PrivateHistoryPage
import com.dino.message.chatfeature.domain.model.ReceiverPublicKey
import com.dino.message.chatfeature.domain.model.SendMessage
import com.dino.message.chatfeature.domain.model.UnreadSummary
import com.dino.message.chatfeature.domain.repository.ChatMessageStore
import com.dino.message.chatfeature.domain.repository.ChatRepository
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.upload.ReadableMediaFile

class ChatRepositoryImpl(
    private val chatApiService: ChatApiService,
    store: ChatMessageStore
) : ChatRepository, ChatMessageStore by store {

    override suspend fun getInbox(): Resource<List<Inbox>?> =
        chatApiService.getInbox()

    override suspend fun getPrivateHistory(
        chatId: String,
        limit: Int,
        before: String?,
    ): Resource<PrivateHistoryPage> = chatApiService.getPrivateHistory(
        chatId = chatId,
        limit = limit,
        before = before,
    )

    override suspend fun getReceiverPublicKey(username: String): Resource<ReceiverPublicKey> =
        chatApiService.getReceiverPublicKey(username)

     override suspend fun sendMessage(
         to: String,
         message: String,
         encryptedKey: String
     ): Resource<SendMessage> = chatApiService.sendMessage(to, message, encryptedKey)

    override suspend fun uploadAttachment(file: ReadableMediaFile): Resource<MessageAttachment> =
        when (val result = chatApiService.uploadAttachment(file)) {
            is Resource.Success -> Resource.Success(result.data.toDomain())
            is Resource.Error -> Resource.Error(result.message)
            is Resource.Loading -> Resource.Loading()
        }

    override suspend fun reactToMessage(messageId: String, emoji: String?) =
        chatApiService.reactToMessage(messageId, emoji)

    override suspend fun getUnread(): Resource<UnreadSummary> =
        when (val result = chatApiService.getUnread()) {
            is Resource.Success -> Resource.Success(result.data.toDomain())
            is Resource.Error -> Resource.Error(result.message)
            is Resource.Loading -> Resource.Loading()
        }
}
