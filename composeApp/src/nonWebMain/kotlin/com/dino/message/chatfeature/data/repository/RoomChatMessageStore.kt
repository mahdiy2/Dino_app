package com.dino.message.chatfeature.data.repository

import com.dino.message.chatfeature.data.db.MessageDao
import com.dino.message.chatfeature.data.local.toDomainEntity
import com.dino.message.chatfeature.data.local.toLocalEntity
import com.dino.message.chatfeature.domain.model.MessageEntity
import com.dino.message.chatfeature.domain.repository.ChatMessageStore

class RoomChatMessageStore(private val dao: MessageDao, private val account: String = "",
    private val current: () -> Boolean = { true },
) : ChatMessageStore {

    override suspend fun saveMessage(message: MessageEntity) = dao.writeProjection(current) { dao.insertMessage(message.toLocalEntity().copy(id = 0, account = account)) }
    override suspend fun getMessages(chatId: String, limit: Int, offset: Int) =
        dao.getMessagesByChatId(chatId = chatId, limit = limit, offset = offset, account = account)
            .map { it.toDomainEntity() }
    override suspend fun getMessageCount(chatId: String) = dao.getMessageCountByChatId(chatId, account = account)
    override suspend fun upsertMessagesByMessageId(messages: List<MessageEntity>) =
        dao.writeProjection(current) { dao.upsertMessagesByMessageId(messages.map { it.toLocalEntity().copy(id = 0, account = account) }) }
    override suspend fun clearMessages(chatId: String) = dao.writeProjection(current) { dao.deleteMessagesByChatId(chatId, account = account) }
    override suspend fun deleteMessageByLocalId(localId: Int) = dao.writeProjection(current) { dao.deleteMessageByLocalId(localId, account = account) }
    override suspend fun deleteMessageByMessageId(messageId: String) = dao.writeProjection(current) { dao.deleteMessageByMessageId(messageId, account = account) }
    override suspend fun markMessageSeenByMessageId(messageId: String) = dao.writeProjection(current) { dao.markMessageSeenByMessageId(messageId, account = account) }
    override suspend fun updateMessageReactionsByMessageId(messageId: String, reactionsJson: String?) =
        dao.writeProjection(current) { dao.updateReactionsByMessageId(messageId, reactionsJson, account = account) }
}
