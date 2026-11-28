package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import com.dino.message.corefeature.presentation.navigation.AppRoute
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

internal class ConversationReceipts(
    private val route: AppRoute.Screen,
    private val username: String,
    private val gateway: SharedRealtimeGateway,
) {
    private val groupId = (route as? AppRoute.GroupChat)?.groupId
    private val chatId = (route as? AppRoute.Chat)?.chatId
    private val requested = mutableSetOf<String>()
    private val marked = mutableSetOf<String>()

    val events = if (groupId != null) {
        listOf("group_message_delivered", "group_message_seen", "group_delivered_messages_status", "group_seen_messages_status")
    } else {
        listOf("message_delivered", "message_seen", "delivered_messages_status", "seen_messages_status")
    }

    fun resetConnection() {
        requested.clear()
        marked.clear()
    }

    suspend fun synchronize(rows: List<ConversationHistoryStateHolder.Row>, readable: Boolean) {
        val sent = rows.filter { it.sender == username }.mapNotNull { it.id }.filterNot(requested::contains)
        for (ids in sent.chunked(50)) {
            val prefix = if (groupId == null) "get_" else "get_group_"
            if (transmit("${prefix}delivered_messages", ids) && transmit("${prefix}seen_messages", ids)) {
                requested.addAll(ids)
            }
        }
        if (readable) {
            val incoming = rows.filter { it.sender != username }.mapNotNull { it.id }.filterNot(marked::contains)
            for (ids in incoming.chunked(50)) {
                val ack = if (groupId == null) "ack_messages" else "ack_group_messages"
                val read = if (groupId == null) "mark_read_messages" else "mark_read_group_messages"
                if (transmit(ack, ids) && transmit(read, ids)) marked.addAll(ids)
            }
        }
    }

    private suspend fun transmit(event: String, ids: List<String>): Boolean =
        gateway.send(event, buildJsonObject {
            groupId?.let { put("group_id", it) }
            chatId?.let { put("chat_id", it) }
            put("message_ids", JsonArray(ids.map(::JsonPrimitive)))
        }) == SharedRealtimeGateway.SendResult.SENT

    fun decode(event: String, payload: Any?): Pair<MessageDeliveryStatus, List<String>>? {
        val values = payload as? JsonObject ?: return null
        val matches = if (groupId != null) values.text("group_id")?.toIntOrNull() == groupId
        else chatId != null && values.text("chat_id") == chatId
        if (!matches) return null
        val ids = (values["message_ids"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?: listOfNotNull(values.text("message_id"))
        val status = if ("seen" in event) MessageDeliveryStatus.SEEN else MessageDeliveryStatus.DELIVERED
        return status to ids
    }

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
}
