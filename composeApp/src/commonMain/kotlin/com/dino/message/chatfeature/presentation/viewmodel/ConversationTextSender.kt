package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.chatfeature.data.remote.ChatApiService
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.groupfeature.domain.repository.GroupDirectory
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

internal class ConversationTextSender(
    private val chats: ChatApiService,
    private val groups: GroupDirectory,
    private val crypto: MessageCrypto,
    private val gateway: SharedRealtimeGateway,
) {
    @OptIn(ExperimentalUuidApi::class)
    suspend fun send(route: AppRoute.Screen, body: String, ownPublicKey: String): SharedRealtimeGateway.SendResult {
        val clientId = Uuid.random().toString()
        return when (route) {
            is AppRoute.Chat -> {
                val recipient = chats.getReceiverPublicKey(route.chatId) as? Resource.Success
                    ?: error("Could not load the recipient's messaging key.")
                val encrypted = crypto.encryptMessage(body, crypto.decodePublicKey(recipient.data.public_key))
                val senderCopy = crypto.encryptMessage(body, crypto.decodePublicKey(ownPublicKey))
                gateway.send("send_message", buildJsonObject {
                    put("to", route.chatId)
                    put("type", "text")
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
                gateway.send("send_group_message", buildJsonObject {
                    put("group_id", route.groupId)
                    put("type", "text")
                    put("client_message_id", clientId)
                    put("message", encrypted?.encryptedMessage ?: body)
                    if (encrypted != null) {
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
}
