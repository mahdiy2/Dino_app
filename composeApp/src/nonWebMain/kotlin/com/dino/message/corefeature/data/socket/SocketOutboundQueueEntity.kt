package com.dino.message.corefeature.data.socket

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "socket_outbound_queue",
    indices = [
        Index(name = "index_socket_outbound_queue_nextAttemptAtMs", value = ["nextAttemptAtMs"]),
        Index(name = "index_socket_outbound_queue_dedupeKey", value = ["dedupeKey"], unique = true),
    ],
)
data class SocketOutboundQueueEntity(
    @PrimaryKey val queueId: String,
    val event: String,
    val ownerUsername: String,
    val payloadType: String,
    val payloadBody: String?,
    val dedupeKey: String?,
    val attempts: Int,
    val nextAttemptAtMs: Long,
    val createdAtMs: Long,
)


@Entity(tableName = "encrypted_inbox", primaryKeys = ["account", "messageId"],
    indices = [Index(value = ["account", "pending", "messageId"]),
        Index(value = ["account", "conversation", "projected", "messageId"])])
data class EncryptedInboxEntity(
    val account: String,
    val messageId: String,
    val conversation: String,
    val ciphertext: String,
    val pending: Int = 1,
    @androidx.room.ColumnInfo(defaultValue = "0") val projected: Boolean = false,
)

@Entity(tableName = "message_sync_cursor", primaryKeys = ["account"])
data class MessageSyncCursor(val account: String, val cursor: String)

@Entity(tableName = "message_submissions", primaryKeys = ["queueId"],
    indices = [Index(value = ["account", "conversation", "serverId", "created"])])
data class SubmissionEntity(
    val queueId: String, val clientId: String, val account: String, val conversation: String,
    val created: Long, val serverId: String? = null, val failure: String? = null,
)

@Entity(tableName = "story_reply_operations", indices = [Index(value = ["account", "story"])])
data class StoryReplyOperation(
    @PrimaryKey val operationId: String, val account: String, val story: Long,
    val publicKey: String, val ciphertext: String, val wrappedKey: String,
    @androidx.room.ColumnInfo(defaultValue = "0") val paused: Boolean = false,
)
