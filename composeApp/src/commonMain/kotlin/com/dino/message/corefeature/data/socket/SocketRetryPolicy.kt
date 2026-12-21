package com.dino.message.corefeature.data.socket

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

public object SocketRetryPolicy {
    const val BOUND_WIRE_EVENT = "send_bound_message"
    private const val PRIVATE_SEND_EVENT = "send_message"
    private const val GROUP_SEND_EVENT = "send_group_message"
    private const val PRIVATE_DELETE_EVENT = "delete_message"
    private const val PRIVATE_DELETE_FOR_ME_EVENT = "delete_message_for_me"
    private const val GROUP_DELETE_EVENT = "delete_group_message"
    private const val GROUP_DELETE_FOR_ME_EVENT = "delete_group_message_for_me"
    private const val UNKNOWN_SCOPE = "unknown"
    private val retryRequiredEvents = setOf(
        PRIVATE_SEND_EVENT,
        BOUND_WIRE_EVENT,
        GROUP_SEND_EVENT,
        PRIVATE_DELETE_EVENT,
        PRIVATE_DELETE_FOR_ME_EVENT,
        GROUP_DELETE_EVENT,
        GROUP_DELETE_FOR_ME_EVENT,
    )

    private fun JsonObject.string(key: String, default: String): String =
        (get(key) as? JsonPrimitive)?.takeUnless { it == kotlinx.serialization.json.JsonNull }?.content ?: default

    fun requiresMessagingKey(event: String, payload: JsonObject): Boolean =
        event == PRIVATE_SEND_EVENT ||
            (event == GROUP_SEND_EVENT && listOf(TextSubmission.DRAFT, "encrypted_keys", "recipient_key_records", "group_key_ref").any(payload::containsKey))

    fun senderMessagingKey(payload: JsonObject): String? =
        payload.string("sender_public_key", "").takeIf { it.isNotBlank() }

    fun canReplayWithKey(payload: JsonObject, publicKey: String?, allowLegacy: Boolean): Boolean {
        if (publicKey.isNullOrBlank()) return false
        val bound = senderMessagingKey(payload)
        return bound == publicKey || (bound == null && allowLegacy)
    }

    fun bindMessagingKey(payload: JsonObject, publicKey: String): JsonObject =
        JsonObject(payload + ("sender_public_key" to JsonPrimitive(publicKey)))

    fun matchesOwner(payload: JsonObject, account: String): Boolean =
        if (TextSubmission.DRAFT in payload || "_local_owner" in payload)
            payload.string("_local_owner", "") == account && account.isNotBlank()
        else true

    fun conversation(event: String, payload: JsonObject?): String? = when (event) {
        PRIVATE_SEND_EVENT -> payload?.string("to", "")?.takeIf { it.isNotBlank() }?.let { "private:$it" }
        PRIVATE_DELETE_EVENT, PRIVATE_DELETE_FOR_ME_EVENT -> payload?.string("chat_id", "")?.takeIf { it.isNotBlank() }?.let { "private:$it" }
        GROUP_SEND_EVENT, GROUP_DELETE_EVENT, GROUP_DELETE_FOR_ME_EVENT -> payload?.string("group_id", "")?.toIntOrNull()?.let { "group:$it" }
        else -> null
    }

    fun rejectionScope(payload: JsonObject): String? = when {
        "operation" in payload -> deletionKey(payload)
        "group_id" in payload -> autoDedupeKey(GROUP_SEND_EVENT, payload)
        "to" in payload -> autoDedupeKey(PRIVATE_SEND_EVENT, payload)
        else -> null
    }

    private fun deletionKey(payload: JsonObject): String? {
        val event = payload.string("operation", "")
        if (!requiresRetry(event) || isSubmission(event) || conversation(event, payload) == null) return null
        return autoDedupeKey(event, payload)
    }

    // A negative verification probe may belong to a retryable bound operation.
    // Only the queue knows its wire attempt and can place it on hold. Keep
    // pending UI correlation until the queue settles an ambiguous response.
    fun definitivePrivateFailure(payload: JsonObject): Boolean {
        if ("operation" in payload || "group_id" in payload) return false
        val reason = rejection(payload)?.second ?: return false
        return reason != "recipient_unverified" && reason != "stale_recipient_key"
    }

    fun rejection(payload: JsonObject): Pair<String, String>? {
        if ("operation" in payload) {
            val code = payload.string("code", "")
            if (code !in setOf("delete_not_found", "delete_forbidden", "not_group_member") ||
                deletionKey(payload) == null) return null
            return payload.string("message_id", "") to code
        }
        val id = payload.string("client_message_id", "").takeIf { it.isNotBlank() } ?: return null
        val code = payload.string("code", "")
        return when (code) {
            "recipient_changed", "recipient_unverified", "blocked", "stale_sender_key", "stale_recipient_key", "invalid_content", "invalid_message_type",
            "missing_group_id", "not_group_member", "missing_message_or_attachment",
            "invalid_attachment_payload", "missing_group_key_material" -> id to code
            else -> null
        }
    }

    // A pre-binding queue record can prove a previous acceptance, but cannot prove
    // who owns the destination now. Keep the original encrypted record until ACK.
    fun privateWire(event: String, payload: JsonObject): JsonObject {
        if (event != PRIVATE_SEND_EVENT) return payload
        if (TextSubmission.validBinding(payload.string("recipient_binding", "")) != null &&
            payload.string("recipient_public_key", "").isNotBlank() && "reconcile_only" !in payload) return payload
        return JsonObject(payload.filterKeys { it == "to" || it == "client_message_id" || it == "sender_public_key" } +
            ("reconcile_only" to JsonPrimitive(true)))
    }

    // Queue identity remains send_message. Only the transport event is versioned.
    fun wireEvent(event: String, payload: Any?): String =
        if (event == PRIVATE_SEND_EVENT && payload is JsonObject &&
            ("recipient_binding" in payload || "reconcile_only" in payload)) BOUND_WIRE_EVENT else event

    fun isSubmission(event: String) = event == PRIVATE_SEND_EVENT || event == GROUP_SEND_EVENT

    private val confirmations = mapOf(
        "message_sent" to PRIVATE_SEND_EVENT,
        "group_message_sent" to GROUP_SEND_EVENT,
        "message_delete_confirmed" to PRIVATE_DELETE_EVENT,
        "message_delete_for_me_confirmed" to PRIVATE_DELETE_FOR_ME_EVENT,
        "group_message_delete_confirmed" to GROUP_DELETE_EVENT,
        "group_message_delete_for_me_confirmed" to GROUP_DELETE_FOR_ME_EVENT,
    )
    val confirmationEvents get() = confirmations.keys

    fun acceptanceKey(event: String, payload: JsonObject?): String? {
        val request = confirmations[event] ?: return null
        if (payload == null || payload.string("message_id", "").isBlank() ||
            conversation(request, payload) == null) return null
        return autoDedupeKey(request, payload)
    }

    fun requiresRetry(event: String): Boolean {
        return retryRequiredEvents.contains(event)
    }

    fun autoDedupeKey(event: String, payload: JsonObject?): String? {
        if (!requiresRetry(event)) return null
        val jsonPayload = payload ?: return null
        val clientMessageId = jsonPayload.string("client_message_id", "").trim()
        if (isSubmission(event) && clientMessageId.isBlank()) return null
        if (!isSubmission(event) && jsonPayload.string("message_id", "").isBlank()) return null

        return when (event) {
            PRIVATE_SEND_EVENT -> {
                val recipient = jsonPayload.string("to", "").trim().ifBlank { UNKNOWN_SCOPE }
                "private:$recipient:$clientMessageId"
            }
            GROUP_SEND_EVENT -> {
                val groupId = jsonPayload.string("group_id", "").toDoubleOrNull()?.toInt() ?: -1
                val scope = if (groupId > 0) groupId.toString() else UNKNOWN_SCOPE
                "group:$scope:$clientMessageId"
            }
            PRIVATE_DELETE_EVENT,
            PRIVATE_DELETE_FOR_ME_EVENT -> {
                val counterpart = jsonPayload.string("chat_id", "").trim().ifBlank { UNKNOWN_SCOPE }
                val messageId = jsonPayload.string("message_id", "").trim().ifBlank { UNKNOWN_SCOPE }
                "private-delete:$event:$counterpart:$messageId"
            }
            GROUP_DELETE_EVENT,
            GROUP_DELETE_FOR_ME_EVENT -> {
                val groupId = jsonPayload.string("group_id", "").toDoubleOrNull()?.toInt() ?: -1
                val scope = if (groupId > 0) groupId.toString() else UNKNOWN_SCOPE
                val messageId = jsonPayload.string("message_id", "").trim().ifBlank { UNKNOWN_SCOPE }
                "group-delete:$event:$scope:$messageId"
            }
            else -> null
        }
    }
}
