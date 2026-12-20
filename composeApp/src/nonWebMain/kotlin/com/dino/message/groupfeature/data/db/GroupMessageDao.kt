package com.dino.message.groupfeature.data.db

import androidx.room.*
import com.dino.message.groupfeature.data.local.GroupMessageLocalEntity

@Dao
interface GroupMessageDao : com.dino.message.corefeature.data.db.ProjectionWriter {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRow(message: GroupMessageLocalEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM encrypted_inbox WHERE account=:account AND messageId=:id AND ciphertext='')")
    suspend fun deleted(account: String, id: String): Boolean

    @Transaction
    suspend fun insertMessage(message: GroupMessageLocalEntity) {
        val id = message.messageId
        if (id.isNullOrBlank() || !deleted(message.account, id)) insertRow(message)
    }

    @Query(
        """
        SELECT * FROM group_messages
        WHERE account = :account AND groupId = :groupId
        ORDER BY
            CASE WHEN timestamp IS NULL OR timestamp = '' THEN 1 ELSE 0 END,
            timestamp DESC,
            id DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getMessagesByGroupId(groupId: Int, limit: Int, offset: Int, account: String = ""): List<GroupMessageLocalEntity>

    @Query("SELECT COUNT(*) FROM group_messages WHERE account = :account AND groupId = :groupId")
    suspend fun getMessageCountByGroupId(groupId: Int, account: String = ""): Int

    @Query("DELETE FROM group_messages WHERE account = :account AND groupId = :groupId")
    suspend fun deleteMessagesByGroupId(groupId: Int, account: String = "")

    @Query("DELETE FROM group_messages WHERE account = :account")
    suspend fun deleteAllMessages(account: String = "")

    @Query("DELETE FROM group_messages WHERE account = :account AND messageId = :messageId")
    suspend fun deleteMessageByMessageId(messageId: String, account: String = "")

    @Query("UPDATE group_messages SET isSeen = 1 WHERE account = :account AND messageId = :messageId")
    suspend fun markMessageSeenByMessageId(messageId: String, account: String = "")

    @Query("UPDATE group_messages SET reactionsJson = :reactionsJson WHERE account = :account AND messageId = :messageId")
    suspend fun updateReactionsByMessageId(messageId: String, reactionsJson: String?, account: String = "")

    @Query("SELECT * FROM group_messages WHERE account = :account AND messageId = :messageId LIMIT 1")
    suspend fun getMessageByMessageId(messageId: String, account: String = ""): GroupMessageLocalEntity?

    @Update
    suspend fun updateMessage(message: GroupMessageLocalEntity)

    @Transaction
    suspend fun upsertMessagesByMessageId(messages: List<GroupMessageLocalEntity>) {
        messages.forEach { message ->
            val existing = getMessageByMessageId(message.messageId, message.account)
            if (existing == null) {
                insertMessage(message)
            } else {
                check(existing.groupId == message.groupId) { "Conflicting conversation" }
                updateMessage(
                    message.copy(
                        id = existing.id,
                        content = if (message.content.isBlank()) existing.content else message.content,
                        timestamp = if (message.timestamp.isBlank()) existing.timestamp else message.timestamp,
                        attachmentType = message.attachmentType ?: existing.attachmentType,
                        attachmentUrl = message.attachmentUrl ?: existing.attachmentUrl,
                        attachmentMimeType = message.attachmentMimeType ?: existing.attachmentMimeType,
                        attachmentFileName = message.attachmentFileName ?: existing.attachmentFileName,
                        attachmentSizeBytes = message.attachmentSizeBytes ?: existing.attachmentSizeBytes,
                        isSeen = existing.isSeen || message.isSeen,
                        replyToMessageId = message.replyToMessageId ?: existing.replyToMessageId,
                        replyToSender = message.replyToSender ?: existing.replyToSender,
                        replyPreview = message.replyPreview ?: existing.replyPreview,
                        reactionsJson = message.reactionsJson ?: existing.reactionsJson,
                    )
                )
            }
        }
    }
}
