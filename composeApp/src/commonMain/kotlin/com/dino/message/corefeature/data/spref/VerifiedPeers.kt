package com.dino.message.corefeature.data.spref

import com.dino.message.corefeature.data.socket.TextSubmission

/** Last authorized destination, never a source of encryption keys or permission to send.
 * Only a server-issued local account partition survives independent logins. */
class VerifiedPeers(private val storage: SecureKeyValueStore) {
    private fun key(account: String, peer: String) = "verified-peer-v1:${account.length}:$account:$peer"

    fun read(account: String, peer: String): String? {
        if (!account.startsWith("acct:") || peer.isBlank()) return null
        return runCatching { TextSubmission.validBinding(storage.getString(key(account, peer))) }.getOrNull()
    }

    fun record(account: String, peer: String, binding: String?) {
        if (!account.startsWith("acct:") || peer.isBlank()) return
        // An empty value revokes stale evidence. Storage failure must never rebind an existing draft.
        runCatching { storage.putStringsDurably(mapOf(key(account, peer) to TextSubmission.validBinding(binding).orEmpty())) }
    }
}
