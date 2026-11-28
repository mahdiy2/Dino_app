package com.dino.message.chatfeature.data.repository

import com.dino.message.chatfeature.data.db.MessageDao
import com.dino.message.chatfeature.data.local.toDomainEntity
import com.dino.message.chatfeature.data.local.toLocalEntity
import com.dino.message.chatfeature.domain.model.MessageEntity
import com.dino.message.chatfeature.domain.repository.ChatMessageStore

class RoomChatMessageStore(private val dao: MessageDao) : ChatMessageStore {

    override suspend fun saveMessage(message: MessageEntity) = dao.insertMessage(message.toLocalEntity())
    override suspend fun getMessages(chatId: String, limit: Int, offset: Int) =
        dao.getMessagesByChatId(chatId = chatId, limit = limit, offset = offset)
            .map { it.toDomainEntity() }
    override suspend fun getMessageCount(chatId: String) = dao.getMessageCountByChatId(chatId)
    override suspend fun upsertMessagesByMessageId(messages: List<MessageEntity>) =
        dao.upsertMessagesByMessageId(messages.map { it.toLocalEntity() })
    override suspend fun clearMessages(chatId: String) = dao.deleteMessagesByChatId(chatId)
    override suspend fun deleteMessageByLocalId(localId: Int) = dao.deleteMessageByLocalId(localId)
    override suspend fun deleteMessageByMessageId(messageId: String) = dao.deleteMessageByMessageId(messageId)
    override suspend fun markMessageSeenByMessageId(messageId: String) = dao.markMessageSeenByMessageId(messageId)
    override suspend fun updateMessageReactionsByMessageId(messageId: String, reactionsJson: String?) =
        dao.updateReactionsByMessageId(messageId, reactionsJson)
}
