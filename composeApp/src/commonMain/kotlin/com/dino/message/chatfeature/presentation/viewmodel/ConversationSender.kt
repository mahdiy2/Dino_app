package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.chatfeature.data.remote.ChatApiService
import com.dino.message.chatfeature.data.remote.dto.MessageAttachment
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import com.dino.message.corefeature.data.socket.TextSubmission
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.data.upload.MediaReplayRequest
import kotlinx.coroutines.withContext
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.groupfeature.data.remote.GroupApiService
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class ConversationSender(
    private val chats: ChatApiService,
    private val groups: GroupApiService,
    private val crypto: MessageCrypto,
    private val gateway: SharedRealtimeGateway,
    private val session: AuthSessionStore,
    private val attachmentReplay: ((String) -> MediaReplayRequest)? = null,
) {
    suspend fun send(
        route: AppRoute.Screen,
        clientId: String,
        body: String,
        ownPublicKey: String,
        file: ReadableMediaFile?,
        recipientBinding: String?,
    ): SharedRealtimeGateway.SendResult {
        val login = session.loginIdentity()
        val account = checkNotNull(session.messagingAccount())
        fun checkOwner() = check(login === session.loginIdentity() && account == session.messagingAccount() &&
            ownPublicKey == session.getPublicKey() && session.canSendEncryptedMessages())
        checkOwner()
        return when (route) {
            is AppRoute.Chat -> {
                val binding = checkNotNull(TextSubmission.validBinding(recipientBinding))
                // Text is sealed locally. Recheck before uploading a file, and let
                // TextPreparer and SQL acceptance verify every final destination.
                if (file != null) {
                    val recipient = chats.getReceiverPublicKey(route.chatId) as? Resource.Success
                        ?: error("Could not load the recipient's messaging key.")
                    check(recipient.data.recipient_binding == binding)
                }
                checkOwner()
                val draft = TextSubmission.stage(
                    crypto, session, checkNotNull(session.getUsername()), clientId, route.chatId, null,
                    body, null, null, null, attachment = file != null, recipientBinding = binding,
                )
                checkOwner()
                val attachment = file?.let { upload(clientId) { chats.uploadAttachment(it) } }
                checkOwner()
                gateway.send("send_message", if (attachment == null) draft else buildJsonObject {
                    draft.forEach { (key, value) -> put(key, value) }
                    put("type", if (body.isBlank()) attachment.type else "mixed")
                    put("attachment", attachment.toSocketPayload())
                })
            }
            is AppRoute.GroupChat -> {
                // Seal room type and body before any directory request. TextPreparer
                // checks the complete current audience again before the wire send.
                val draft = TextSubmission.stage(
                    crypto, session, checkNotNull(session.getUsername()), clientId, null, route.groupId,
                    body, null, null, null, attachment = file != null, publicRoom = route.isPublicRoom,
                )
                checkOwner()
                val attachment = file?.let {
                    val result = groups.getGroupDetail(route.groupId) as? Resource.Success
                        ?: error("Could not load group details.")
                    check(result.data.id == route.groupId && result.data.isPublicRoom == route.isPublicRoom)
                    checkOwner()
                    upload(clientId) { groups.uploadGroupAttachment(route.groupId, it) }
                }
                checkOwner()
                gateway.send("send_group_message", if (attachment == null) draft else buildJsonObject {
                    draft.forEach { (key, value) -> put(key, value) }
                    put("type", if (body.isBlank()) attachment.type else "mixed")
                    put("attachment", attachment.toSocketPayload())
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
