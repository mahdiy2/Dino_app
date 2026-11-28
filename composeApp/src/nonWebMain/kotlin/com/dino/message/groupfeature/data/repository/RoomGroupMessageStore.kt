package com.dino.message.groupfeature.data.repository

import com.dino.message.groupfeature.data.db.GroupMessageDao
import com.dino.message.groupfeature.data.local.toDomainEntity
import com.dino.message.groupfeature.data.local.toLocalEntity
import com.dino.message.groupfeature.domain.model.GroupMessageEntity
import com.dino.message.groupfeature.domain.repository.GroupMessageStore

class RoomGroupMessageStore(private val groupMessageDao: GroupMessageDao) : GroupMessageStore {

    override suspend fun saveGroupMessage(message: GroupMessageEntity) =
        groupMessageDao.insertMessage(message.toLocalEntity())

    override suspend fun getGroupMessagesFromDb(groupId: Int, limit: Int, offset: Int): List<GroupMessageEntity> =
        groupMessageDao.getMessagesByGroupId(groupId = groupId, limit = limit, offset = offset)
            .map { it.toDomainEntity() }

    override suspend fun getGroupMessageCount(groupId: Int): Int =
        groupMessageDao.getMessageCountByGroupId(groupId)

    override suspend fun upsertGroupMessagesByMessageId(messages: List<GroupMessageEntity>) =
        groupMessageDao.upsertMessagesByMessageId(messages.map { it.toLocalEntity() })

    override suspend fun clearGroupMessages(groupId: Int) =
        groupMessageDao.deleteMessagesByGroupId(groupId)

    override suspend fun deleteGroupMessageByMessageId(messageId: String) =
        groupMessageDao.deleteMessageByMessageId(messageId)

    override suspend fun markGroupMessageSeenByMessageId(messageId: String) =
        groupMessageDao.markMessageSeenByMessageId(messageId)

    override suspend fun updateGroupMessageReactionsByMessageId(messageId: String, reactionsJson: String?) =
        groupMessageDao.updateReactionsByMessageId(messageId, reactionsJson)
}
