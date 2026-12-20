package com.dino.message.corefeature.domain.session

import com.dino.message.corefeature.data.crypto.KmpBase64Codec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Only select a local namespace for credentials obtained by the login/refresh flow.
// Signature, revocation and authorization remain the server's responsibility.
internal fun messagingPartition(
    username: String, access: String, legacyLogin: String, tokenType: String = "access",
): String? {
    if (username.isBlank()) return null
    val token = access.trim().removePrefix("Bearer ").removePrefix("bearer ")
    if ('.' in token) {
        val parts = token.split('.')
        if (parts.size != 3 || parts.any { it.isBlank() }) return null
        val claims = runCatching {
            Json.parseToJsonElement(KmpBase64Codec().decodeUrlSafe(parts[1], true).decodeToString()) as JsonObject
        }.getOrNull() ?: return null
        fun string(name: String) = (claims[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (string("sub") != username || ("type" in claims && string("type") != tokenType)) return null
        if ("messaging_account" in claims) {
            val id = string("messaging_account") ?: return null
            if (id.length != 64 || id.any { it !in "0123456789abcdef" }) return null
            return "acct:$id:$username"
        }
    }
    // A legacy server cannot prove continuity across independent logins.
    return legacyLogin.takeIf { it.isNotBlank() }?.let { "login:$it:$username" }
}

internal fun wireUsername(partition: String): String =
    if (partition.startsWith("acct:") || partition.startsWith("login:"))
        partition.substringAfter(':').substringAfter(':') else partition

// Only called with the authenticated refresh response and the exact credential
// used for it. Never link an independent sign-in by username or public key.
internal fun verifiedUpgrade(
    username: String, previous: String, refresh: String, access: String,
): String? {
    if (!previous.startsWith("login:") || wireUsername(previous) != username) return null
    val loginId = previous.substringAfter(':').substringBefore(':')
    if (loginId.isBlank() || messagingPartition(username, refresh, loginId, "refresh") != previous) return null
    val next = messagingPartition(username, access, loginId)?.takeIf { it.startsWith("acct:") } ?: return null
    fun claim(token: String, field: String): String? = runCatching {
        val payload = token.trim().split('.')[1]
        val data = Json.parseToJsonElement(KmpBase64Codec().decodeUrlSafe(payload, true).decodeToString()) as JsonObject
        (data[field] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }.getOrNull()
    val jti = claim(refresh, "jti")?.takeIf { it.isNotBlank() } ?: return null
    if (claim(refresh, "type") != "refresh" || claim(access, "type") != "access") return null
    return next.takeIf { claim(access, "messaging_upgrade_from") == jti }
}
