package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.chatfeature.data.remote.ChatApiService
import com.dino.message.chatfeature.data.remote.dto.MessageAttachment
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import com.dino.message.corefeature.data.upload.MediaReplayRequest
import kotlinx.coroutines.withContext
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.groupfeature.data.remote.GroupApiService
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class ConversationSender(
    private val chats: ChatApiService,
    private val groups: GroupApiService,
    private val crypto: MessageCrypto,
    private val gateway: SharedRealtimeGateway,
    private val attachmentReplay: ((String) -> MediaReplayRequest)? = null,
) {
    suspend fun send(
        route: AppRoute.Screen,
        clientId: String,
        body: String,
        ownPublicKey: String,
        file: ReadableMediaFile?,
    ): SharedRealtimeGateway.SendResult {
        return when (route) {
            is AppRoute.Chat -> {
                val recipient = chats.getReceiverPublicKey(route.chatId) as? Resource.Success
                    ?: error("Could not load the recipient's messaging key.")
                val encrypted = crypto.encryptMessage(body, crypto.decodePublicKey(recipient.data.public_key))
                val senderCopy = crypto.encryptMessage(body, crypto.decodePublicKey(ownPublicKey))
                val attachment = file?.let { upload(clientId) { chats.uploadAttachment(it) } }
                gateway.send("send_message", buildJsonObject {
                    put("to", route.chatId)
                    if (ownPublicKey.isNotBlank()) put("sender_public_key", ownPublicKey)
                    put("type", if (attachment == null) "text" else if (body.isBlank()) attachment.type else "mixed")
                    if (attachment != null) put("attachment", attachment.toSocketPayload())
                    put("client_message_id", clientId)
                    put("message", encrypted.encryptedMessage)
                    put("encrypted_key", encrypted.encryptedKey)
                    put("sender_encrypted_message", senderCopy.encryptedMessage)
                    put("sender_encrypted_key", senderCopy.encryptedKey)
                })
            }
            is AppRoute.GroupChat -> {
                val result = groups.getGroupDetail(route.groupId) as? Resource.Success
                    ?: error("Could not load group details.")
                val group = result.data
                val encrypted = if (group.isPublicRoom) null else {
                    val members = group.members?.takeIf { it.isNotEmpty() }
                        ?: error("Could not load group members.")
                    val keys = members.associate { member ->
                        member.username to crypto.decodePublicKey(
                            member.publicKey ?: error("A group member is missing a messaging key."),
                        )
                    }
                    crypto.encryptGroupMessage(body, keys)
                }
                val attachment = file?.let { upload(clientId) { groups.uploadGroupAttachment(route.groupId, it) } }
                gateway.send("send_group_message", buildJsonObject {
                    put("group_id", route.groupId)
                    put("type", if (attachment == null) "text" else if (body.isBlank()) attachment.type else "mixed")
                    if (attachment != null) put("attachment", attachment.toSocketPayload())
                    put("client_message_id", clientId)
                    put("message", encrypted?.encryptedMessage ?: body)
                    if (encrypted != null) {
                        if (ownPublicKey.isNotBlank()) put("sender_public_key", ownPublicKey)
                        put("recipient_key_records", buildJsonArray {
                            for ((username, key) in encrypted.encryptedKeys) {
                                add(buildJsonObject {
                                    put("recipient", username)
                                    put("encrypted_key", key)
                                })
                            }
                        })
                    }
                })
            }
            else -> error("Unsupported conversation.")
        }
    }

    private suspend fun upload(id: String, operation: suspend () -> Resource<MessageAttachment>): MessageAttachment {
        val replay = attachmentReplay?.invoke(id)
        val result = if (replay == null) operation() else withContext(replay) { operation() }
        return (result as? Resource.Success)?.data ?: error("Could not upload the attachment.")
    }

    private fun MessageAttachment.toSocketPayload(): JsonObject = buildJsonObject {
        put("type", type)
        url?.let { put("url", it) }
        mimeType?.let { put("mime_type", it) }
        fileName?.let { put("file_name", it) }
        sizeBytes?.let { put("size_bytes", it) }
    }
}
