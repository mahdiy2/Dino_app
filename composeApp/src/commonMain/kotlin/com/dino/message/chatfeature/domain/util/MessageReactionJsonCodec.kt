package com.dino.message.chatfeature.domain.util

import com.dino.message.chatfeature.domain.model.MessageReaction
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val reactionJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

fun encodeMessageReactions(reactions: List<MessageReaction>): String? {
    if (reactions.isEmpty()) return null
    return runCatching {
        reactionJson.encodeToString(ListSerializer(MessageReaction.serializer()), reactions)
    }.getOrNull()
}

fun decodeMessageReactions(reactionsJson: String?): List<MessageReaction> {
    if (reactionsJson.isNullOrBlank()) return emptyList()
    return runCatching {
        reactionJson.decodeFromString(
            ListSerializer(MessageReaction.serializer()),
            reactionsJson
        )
    }.getOrDefault(emptyList())
}
