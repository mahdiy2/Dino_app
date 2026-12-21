package com.dino.message.chatfeature.data.db

import androidx.room.*
import com.dino.message.chatfeature.data.local.MessageLocalEntity

private const val SENT_MESSAGE_PLACEHOLDER = "Sent message"

@Dao
interface MessageDao : com.dino.message.corefeature.data.db.ProjectionWriter {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRow(message: MessageLocalEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM encrypted_inbox WHERE account=:account AND messageId=:id AND ciphertext='')")
    suspend fun deleted(account: String, id: String): Boolean

    @Transaction
    suspend fun insertMessage(message: MessageLocalEntity) {
        val id = message.messageId
        if (id.isNullOrBlank() || !deleted(message.account, id)) insertRow(message)
    }

    @Query(
        """
        SELECT * FROM messages
        WHERE account = :account AND chatId = :chatId
        ORDER BY
            CASE WHEN timestamp IS NULL OR timestamp = '' THEN 1 ELSE 0 END,
            timestamp DESC,
            id DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getMessagesByChatId(chatId: String, limit: Int, offset: Int, account: String = ""): List<MessageLocalEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE account = :account AND chatId = :chatId")
    suspend fun getMessageCountByChatId(chatId: String, account: String = ""): Int

    @Query("DELETE FROM messages WHERE account = :account AND chatId = :chatId")
    suspend fun deleteMessagesByChatId(chatId: String, account: String = "")

    @Query("DELETE FROM messages WHERE account = :account AND id = :localId")
    suspend fun deleteMessageByLocalId(localId: Int, account: String = "")

    @Query("DELETE FROM messages WHERE account = :account AND messageId = :messageId")
    suspend fun deleteMessageByMessageId(messageId: String, account: String = "")

    @Query("UPDATE messages SET isSeen = 1 WHERE account = :account AND messageId = :messageId")
    suspend fun markMessageSeenByMessageId(messageId: String, account: String = "")

    @Query("UPDATE messages SET reactionsJson = :reactionsJson WHERE account = :account AND messageId = :messageId")
    suspend fun updateReactionsByMessageId(messageId: String, reactionsJson: String?, account: String = "")

    @Query("SELECT * FROM messages WHERE account = :account ORDER BY timestamp DESC")
    suspend fun getAllMessages(account: String = ""): List<MessageLocalEntity>

    @Query("DELETE FROM messages WHERE account = :account")
    suspend fun deleteAllMessages(account: String = "")

    @Query("SELECT * FROM messages WHERE account = :account AND messageId = :messageId LIMIT 1")
    suspend fun getMessageByMessageId(messageId: String, account: String = ""): MessageLocalEntity?

    @Update
    suspend fun updateMessage(message: MessageLocalEntity)

    @Transaction
    suspend fun upsertMessagesByMessageId(messages: List<MessageLocalEntity>) {
        messages.forEach { message ->
            val messageId = message.messageId
            if (messageId.isNullOrBlank()) {
                insertMessage(message)
                return@forEach
            }

            val existing = getMessageByMessageId(messageId, message.account)
            if (existing == null) {
                insertMessage(message)
            } else {
                check(existing.chatId == message.chatId) { "Conflicting conversation" }
                check(existing.peerBinding == null || message.peerBinding == null || existing.peerBinding == message.peerBinding) {
                    "Conflicting peer identity"
                }
                updateMessage(
                    message.copy(
                        peerBinding = message.peerBinding ?: existing.peerBinding,
                        id = existing.id,
                        content = if (
                            message.content.isBlank() ||
                            (message.content == SENT_MESSAGE_PLACEHOLDER && existing.content.isNotBlank())
                        ) {
                            existing.content
                        } else {
                            message.content
                        },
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
