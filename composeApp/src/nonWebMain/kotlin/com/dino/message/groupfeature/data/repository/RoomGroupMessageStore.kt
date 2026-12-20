package com.dino.message.groupfeature.data.repository

import com.dino.message.groupfeature.data.db.GroupMessageDao
import com.dino.message.groupfeature.data.local.toDomainEntity
import com.dino.message.groupfeature.data.local.toLocalEntity
import com.dino.message.groupfeature.domain.model.GroupMessageEntity
import com.dino.message.groupfeature.domain.repository.GroupMessageStore

class RoomGroupMessageStore(private val groupMessageDao: GroupMessageDao, private val account: String = "",
    private val current: () -> Boolean = { true },
) : GroupMessageStore {

    override suspend fun saveGroupMessage(message: GroupMessageEntity) =
        groupMessageDao.writeProjection(current) { groupMessageDao.insertMessage(message.toLocalEntity().copy(id = 0, account = account)) }

    override suspend fun getGroupMessagesFromDb(groupId: Int, limit: Int, offset: Int): List<GroupMessageEntity> =
        groupMessageDao.getMessagesByGroupId(groupId = groupId, limit = limit, offset = offset, account = account)
            .map { it.toDomainEntity() }

    override suspend fun getGroupMessageCount(groupId: Int): Int =
        groupMessageDao.getMessageCountByGroupId(groupId, account = account)

    override suspend fun upsertGroupMessagesByMessageId(messages: List<GroupMessageEntity>) =
        groupMessageDao.writeProjection(current) { groupMessageDao.upsertMessagesByMessageId(messages.map { it.toLocalEntity().copy(id = 0, account = account) }) }

    override suspend fun clearGroupMessages(groupId: Int) =
        groupMessageDao.writeProjection(current) { groupMessageDao.deleteMessagesByGroupId(groupId, account = account) }

    override suspend fun deleteGroupMessageByMessageId(messageId: String) =
        groupMessageDao.writeProjection(current) { groupMessageDao.deleteMessageByMessageId(messageId, account = account) }

    override suspend fun markGroupMessageSeenByMessageId(messageId: String) =
        groupMessageDao.writeProjection(current) { groupMessageDao.markMessageSeenByMessageId(messageId, account = account) }

    override suspend fun updateGroupMessageReactionsByMessageId(messageId: String, reactionsJson: String?) =
        groupMessageDao.writeProjection(current) { groupMessageDao.updateReactionsByMessageId(messageId, reactionsJson, account = account) }
}
