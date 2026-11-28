package com.dino.message.chatfeature.data.socket

import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.chatfeature.domain.model.MessageReaction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal fun JsonObject.optString(key: String, default: String = ""): String =
    (get(key) as? JsonPrimitive)?.contentOrNull ?: default

internal fun JsonObject.optInt(key: String, default: Int): Int = (get(key) as? JsonPrimitive)?.intOrNull ?: default
internal fun JsonObject.optLong(key: String, default: Long = 0L): Long = (get(key) as? JsonPrimitive)?.longOrNull ?: default
internal fun JsonObject.optBoolean(key: String, default: Boolean): Boolean =
    optString(key).lowercase().toBooleanStrictOrNull() ?: default

internal fun JsonObject.optJsonObject(key: String): JsonObject? = get(key) as? JsonObject
internal fun JsonObject.optJsonArray(key: String): JsonArray? = get(key) as? JsonArray
internal fun JsonArray.optJsonObject(index: Int): JsonObject? = getOrNull(index) as? JsonObject
internal fun JsonArray.optInt(index: Int, default: Int): Int = (getOrNull(index) as? JsonPrimitive)?.intOrNull ?: default
internal fun JsonArray.optString(index: Int, default: String = ""): String =
    (getOrNull(index) as? JsonPrimitive)?.contentOrNull ?: default

internal fun parseMessageReactionsFromPayload(payload: JsonObject): List<MessageReaction> =
    payload.optJsonArray("reactions").orEmpty().mapNotNull { entry ->
        val reaction = entry as? JsonObject ?: return@mapNotNull null
        val username = reaction.optString("username").trim()
        val emoji = reaction.optString("emoji").trim()
        if (username.isBlank() || emoji.isBlank()) return@mapNotNull null
        MessageReaction(username, emoji, reaction.optString("updated_at").ifBlank { null })
    }

internal fun MessageAttachment.toSocketAttachment(): JsonObject = buildJsonObject {
    put("type", type)
    url?.let { put("url", it) }
    mimeType?.let { put("mime_type", it) }
    fileName?.let { put("file_name", it) }
    sizeBytes?.let { put("size_bytes", it) }
}
