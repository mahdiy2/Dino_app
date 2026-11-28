package com.dino.message.groupfeature.domain.repository

import com.dino.message.groupfeature.domain.model.GroupMessageEntity

interface GroupMessageStore {
    suspend fun saveGroupMessage(message: GroupMessageEntity)
    suspend fun getGroupMessagesFromDb(groupId: Int, limit: Int, offset: Int = 0): List<GroupMessageEntity>
    suspend fun getGroupMessageCount(groupId: Int): Int
    suspend fun upsertGroupMessagesByMessageId(messages: List<GroupMessageEntity>)
    suspend fun clearGroupMessages(groupId: Int)
    suspend fun deleteGroupMessageByMessageId(messageId: String)
    suspend fun markGroupMessageSeenByMessageId(messageId: String)
    suspend fun updateGroupMessageReactionsByMessageId(messageId: String, reactionsJson: String?)
}
