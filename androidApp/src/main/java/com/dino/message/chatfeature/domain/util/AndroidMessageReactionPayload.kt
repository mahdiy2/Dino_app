package com.dino.message.chatfeature.domain.util

import com.dino.message.chatfeature.domain.model.MessageReaction
import org.json.JSONArray
import org.json.JSONObject

fun parseMessageReactionsJsonArray(reactionsArray: JSONArray?): List<MessageReaction> {
    if (reactionsArray == null) return emptyList()
    val reactions = mutableListOf<MessageReaction>()
    for (index in 0 until reactionsArray.length()) {
        val item = reactionsArray.optJSONObject(index) ?: continue
        val username = item.optString("username", "").trim()
        val emoji = item.optString("emoji", "").trim()
        if (username.isBlank() || emoji.isBlank()) continue
        reactions.add(
            MessageReaction(
                username = username,
                emoji = emoji,
                updatedAt = item.optString("updated_at", "").ifBlank { null }
            )
        )
    }
    return reactions
}

fun parseMessageReactionsFromPayload(payload: JSONObject): List<MessageReaction> {
    return parseMessageReactionsJsonArray(payload.optJSONArray("reactions"))
}
