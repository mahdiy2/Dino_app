package com.dino.message.chatfeature.domain.repository

import com.dino.message.chatfeature.domain.model.MessageEntity

interface ChatMessageStore {
    suspend fun saveMessage(message: MessageEntity)
    suspend fun getMessages(chatId: String, limit: Int, offset: Int = 0): List<MessageEntity>
    suspend fun getMessageCount(chatId: String): Int
    suspend fun upsertMessagesByMessageId(messages: List<MessageEntity>)
    suspend fun clearMessages(chatId: String)
    suspend fun deleteMessageByLocalId(localId: Int)
    suspend fun deleteMessageByMessageId(messageId: String)
    suspend fun markMessageSeenByMessageId(messageId: String)
    suspend fun updateMessageReactionsByMessageId(messageId: String, reactionsJson: String?)
}
